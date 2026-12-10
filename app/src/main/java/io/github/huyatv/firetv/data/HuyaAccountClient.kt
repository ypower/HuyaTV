package io.github.huyatv.firetv.data

import com.google.gson.Gson
import com.google.gson.JsonParser
import io.github.huyatv.firetv.core.HuyaAccountParser
import io.github.huyatv.firetv.core.HuyaWupCodec
import io.github.huyatv.firetv.core.HuyaParser
import io.github.huyatv.firetv.core.Inputs
import okhttp3.Call
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.toByteString
import java.io.Closeable
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class HuyaAccount(val uid: String, val nickname: String, val avatar: String = "")
data class HuyaQrChallenge(val id: String, val imageBytes: ByteArray)
data class HuyaQrPoll(val stage: Int, val message: String, val account: HuyaAccount? = null)
data class HuyaFollow(val roomId: String, val nickname: String, val title: String, val cover: String, val live: Boolean, val uid: String)

interface AccountService:Closeable {
    fun createQrLogin():HuyaQrChallenge
    fun pollQrLogin(qrId:String):HuyaQrPoll
    fun checkAccount():HuyaAccount?
    fun fetchFollowing():List<HuyaFollow>
    fun setFollowing(roomId:String,following:Boolean,expectedAccountUid:String):String = throw IOException("当前账号服务不支持修改关注")
    fun logout()
    fun cancelRequests()
}

/** Own-account web login. The caller encrypts the opaque cookie state before persisting it. */
class HuyaAccountClient(
    savedCookies: String = "",
    persistCookies: (String) -> Unit = {},
    baseClient: OkHttpClient = HuyaHttp.apiClient
) : AccountService {
    private val jar = AccountCookieJar(savedCookies, persistCookies)
    private val client = baseClient.newBuilder().cookieJar(jar).build()
    private val active = ConcurrentHashMap.newKeySet<Call>()
    private val sequence = AtomicInteger(1)
    private val guid = UUID.randomUUID().toString().replace("-", "")
    private val exchange = UUID.randomUUID().toString().replace("-", "")
    @Volatile private var closed = false
    @Volatile private var profileCache:Pair<Long,HuyaAccount>?=null

    override fun createQrLogin(): HuyaQrChallenge {
        val id = HuyaAccountParser.qrId(command("getQrId", "70001", emptyMap()))
        // Fetching the actual image installs web_qrlogin_confirm_id. Polling without it yields stage 6.
        val image = execute(Request.Builder().url("https://udblgn.huya.com/qrLgn/getQrImg?k=$id").get().build())
        val signature = image.take(4).map { it.toInt() and 255 }
        if (signature != listOf(137, 80, 78, 71) && signature.take(3) != listOf(71, 73, 70) && signature.take(2) != listOf(255, 216)) {
            throw IOException("虎牙没有返回有效二维码图片，请重试")
        }
        return HuyaQrChallenge(id, image)
    }

    override fun pollQrLogin(qrId: String): HuyaQrPoll {
        val response = command("tryQrLogin", "70003", mapOf("qrId" to qrId, "remember" to "1"))
        val state = HuyaAccountParser.qrPoll(response)
        if (state.stage !in listOf(2, 3)) return state
        HuyaAccountParser.callbackUrl(response)?.let { execute(Request.Builder().url(it).get().build()) }
        val account = checkAccount()
        return state.copy(message = if (account != null) "登录成功" else "虎牙已确认扫码，正在建立登录会话", account = account)
    }

    override fun checkAccount(): HuyaAccount? {
        val identity=HuyaAccountParser.account(String(execute(Request.Builder()
        .url("https://l.huya.com/udb_web/udbport2.php?m=HuyaLogin&do=checkLogin&callback=hyTvAccount")
        .get().build()), Charsets.UTF_8)) ?: return null
        profileCache?.takeIf {it.second.uid==identity.uid && System.currentTimeMillis()-it.first<300_000}?.let {return it.second}
        return try {
            val profile=loadProfile(identity.uid,identity.uid)
            check(profile.uid==identity.uid) {"虎牙账号资料不匹配"}
            profileCache=System.currentTimeMillis() to profile
            profile
        } catch(_:IOException) {identity}
    }
    fun loadProfile(targetUid:String,viewerUid:String="0"):HuyaAccount {
        require(targetUid.matches(Regex("[0-9]{1,18}")) && viewerUid.matches(Regex("[0-9]{1,18}"))) {"虎牙账号格式无效"}
        val cookie=jar.header("https://www.huya.com/".toHttpUrl())
        val packet=HuyaWupCodec.encodeProfile(viewerUid.toLong(),targetUid.toLong(),guid,cookie,sequence.getAndIncrement())
        val info=HuyaWupCodec.baseInfo(viewerUid.toLong(),guid,cookie).toByteString().base64()
        val url="https://cdnws.api.huya.com/".toHttpUrl().newBuilder().addQueryParameter("baseinfo",info).build()
        return HuyaWupCodec.decodeProfile(execute(Request.Builder().url(url).post(packet.toRequestBody("application/octet-stream".toMediaType())).build()))
    }

    override fun fetchFollowing(): List<HuyaFollow> {
        val account = checkAccount() ?: throw IOException("请先登录虎牙账号，再同步关注")
        val uid = account.uid.toLong()
        val cookie = jar.header("https://www.huya.com/".toHttpUrl())
        val sessionGuid = jar.named("guid") ?: guid
        val baseInfo = HuyaWupCodec.baseInfo(uid, sessionGuid, cookie).toByteString().base64()
        val url = "https://cdnws.api.huya.com/".toHttpUrl().newBuilder().addQueryParameter("baseinfo", baseInfo).build()
        val follows = linkedMapOf<String, HuyaFollow>()
        for (page in 0 until 200) {
            val packet = HuyaWupCodec.encodeFollowing(uid, sessionGuid, cookie, page, sequence.getAndIncrement())
            val result = HuyaWupCodec.decodeFollowing(execute(Request.Builder().url(url)
                .post(packet.toRequestBody("application/octet-stream".toMediaType())).build()))
            result.items.forEach { follows[it.roomId] = it }
            if (result.items.isEmpty() || follows.size >= result.total) return follows.values.toList()
        }
        throw IOException("虎牙关注列表页数过多，请稍后重试")
    }

    override fun setFollowing(roomId:String,following:Boolean,expectedAccountUid:String):String {
        val id=Inputs.room(roomId)
        val account=checkAccount() ?: throw IOException("请先登录虎牙账号")
        if(account.uid!=expectedAccountUid)throw IOException("账号已切换，请重新同步收藏")
        val profileUrl="https://mp.huya.com/cache.php".toHttpUrl().newBuilder().addQueryParameter("m","Live").addQueryParameter("do","profileRoom").addQueryParameter("roomid",id).build()
        val data=HuyaParser.profileData(String(execute(Request.Builder().url(profileUrl).get().build()),Charsets.UTF_8))
        val profile=data.get("profileInfo")?.takeIf {it.isJsonObject}?.asJsonObject
        val live=data.get("liveData")?.takeIf {it.isJsonObject}?.asJsonObject
        val target=HuyaParser.text(profile,"uid").ifBlank {HuyaParser.text(live,"uid")}.toLongOrNull()?.takeIf {it>0} ?: throw IOException("无法取得该主播的关注信息")
        val canonical=HuyaParser.text(profile,"profileRoom").ifBlank {HuyaParser.text(live,"profileRoom")}.ifBlank {id}
        val cookie=jar.header("https://www.huya.com/".toHttpUrl())
        val sessionGuid=jar.named("guid") ?: guid
        val packet=HuyaWupCodec.encodeSubscription(account.uid.toLong(),sessionGuid,cookie,target,following,sequence.getAndIncrement())
        val baseInfo=HuyaWupCodec.baseInfo(account.uid.toLong(),sessionGuid,cookie).toByteString().base64()
        val url="https://cdnws.api.huya.com/".toHttpUrl().newBuilder().addQueryParameter("baseinfo",baseInfo).build()
        HuyaWupCodec.decodeSubscription(execute(Request.Builder().url(url).header("Origin","https://www.huya.com").post(packet.toRequestBody("application/octet-stream".toMediaType())).build()))
        return Inputs.room(canonical)
    }
    override fun logout() {
        profileCache=null
        try { execute(Request.Builder().url("https://udblgn.huya.com/web/v2/logout").get().build()) } catch (_: IOException) { }
        finally { jar.clear() }
    }

    private fun command(method: String, uri: String, params: Map<String, String>): String {
        val requestId = UUID.randomUUID().toString().replace("-", "")
        val context = "WB-$guid--"
        val body = Gson().toJson(linkedMapOf("uri" to uri, "version" to "2.4", "context" to context,
            "appId" to "5002", "smid" to "", "lcid" to "2052", "byPass" to "3", "sdid" to exchange,
            "requestId" to requestId, "data" to (params + mapOf("behavior" to "", "page" to "https://www.huya.com/"))))
        return String(execute(Request.Builder().url("https://udblgn.huya.com/qrLgn/$method")
            .header("lcid", "2052").header("uri", uri).header("reqid", requestId).header("context", context)
            .header("Origin", "https://udblgn.huya.com")
            .header("Referer", "https://udblgn.huya.com/web/middle/2.4/$exchange/https")
            .post(body.toRequestBody("application/json;charset=UTF-8".toMediaType())).build()), Charsets.UTF_8)
    }

    private fun execute(request: Request): ByteArray {
        if (closed) throw IOException("账号页面已关闭")
        val builder = request.newBuilder().header("User-Agent", HuyaHttp.USER_AGENT)
        if (request.header("Referer") == null) builder.header("Referer", "https://www.huya.com/myfollow")
        val call = client.newCall(builder.build())
        active.add(call)
        try {
            if (closed || Thread.currentThread().isInterrupted) { call.cancel(); throw IOException("账号请求已取消") }
            return call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("虎牙账号服务返回 HTTP ${response.code}")
                val body = response.body ?: throw IOException("虎牙账号服务返回空内容")
                if (body.contentLength() > 8 * 1024 * 1024) throw IOException("虎牙账号数据过大")
                body.byteStream().use { input ->
                    val out = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                    while (true) { val count = input.read(buffer); if (count < 0) break; if (out.size() + count > 8 * 1024 * 1024) throw IOException("虎牙账号数据过大"); out.write(buffer, 0, count) }
                    out.toByteArray()
                }
            }
        } finally { active.remove(call) }
    }

    override fun cancelRequests() { active.forEach { it.cancel() } }
    override fun close() { closed = true; cancelRequests() }

    private class AccountCookieJar(saved: String, private val persist: (String) -> Unit) : CookieJar {
        private val cookies = mutableListOf<Cookie>()
        init {
            if (saved.isNotBlank()) runCatching {
                JsonParser.parseString(saved).asJsonArray.forEach { item ->
                    val data = item.asJsonObject
                    Cookie.parse(data["url"].asString.toHttpUrl(), data["value"].asString)?.let { cookie ->
                        if (isHuya(cookie.domain) && cookie.expiresAt > System.currentTimeMillis()) cookies.add(cookie)
                    }
                }
            }
        }
        @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> = cookies.filter { it.expiresAt > System.currentTimeMillis() && it.matches(url) }
        @Synchronized override fun saveFromResponse(url: HttpUrl, incoming: List<Cookie>) {
            if (!isHuya(url.host)) return
            incoming.filter { isHuya(it.domain) }.forEach { fresh ->
                cookies.removeAll { it.name == fresh.name && it.domain == fresh.domain && it.path == fresh.path }
                if (fresh.expiresAt > System.currentTimeMillis()) cookies.add(fresh)
            }
            persist(Gson().toJson(cookies.map { mapOf("url" to "https://${it.domain}${it.path}", "value" to it.toString()) }))
        }
        @Synchronized fun header(url: HttpUrl) = loadForRequest(url).joinToString(";") { "${it.name}=${it.value}" }
        @Synchronized fun named(name: String) = cookies.lastOrNull { it.name == name && it.expiresAt > System.currentTimeMillis() }?.value
        @Synchronized fun clear() { cookies.clear(); persist("") }
        private fun isHuya(domain: String) = domain == "huya.com" || domain.endsWith(".huya.com")
    }
}
