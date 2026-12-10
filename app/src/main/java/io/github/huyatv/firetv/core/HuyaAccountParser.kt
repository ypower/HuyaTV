package io.github.huyatv.firetv.core

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.github.huyatv.firetv.data.HuyaAccount
import io.github.huyatv.firetv.data.HuyaFollow
import io.github.huyatv.firetv.data.HuyaQrPoll
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The public web SDK's response formats; a QR stage never proves a logged-in session. */
object HuyaAccountParser {
    fun qrId(text: String): String = response(text).getAsJsonObject("data")?.text("qrId")
        ?.takeIf { it.isNotBlank() } ?: throw IOException("虎牙没有返回二维码，请重试")

    fun qrPoll(text: String): HuyaQrPoll {
        val data = response(text).getAsJsonObject("data") ?: throw IOException("虎牙扫码状态缺失")
        val stage = data.text("stage").toIntOrNull() ?: throw IOException("虎牙扫码状态无效")
        val message = when(stage) {
            0, 4 -> "请使用虎牙 APP 扫码"
            1 -> "已扫码，请在虎牙 APP 确认登录"
            2, 3 -> "已确认，正在验证登录状态"
            5 -> "二维码已过期，请刷新"
            6 -> "二维码已失效，请刷新"
            7 -> "已取消登录，请刷新二维码"
            8 -> "扫码账号异常，请在虎牙 APP 检查账号"
            else -> "虎牙返回未知扫码状态（$stage），请重试"
        }
        return HuyaQrPoll(stage, message)
    }

    fun callbackUrl(text: String): String? {
        val data = response(text).getAsJsonObject("data") ?: return null
        if (data.text("stage") !in listOf("2", "3")) return null
        val sign = data.text("sign"); val time = data.text("loginTime")
        if (sign.isBlank() || time.isBlank()) return null
        return "https://l.huya.com/udb_web/udbport2.php?m=HuyaLogin&do=huyaCallback&loginTime=${escape(time)}&sign=${escape(sign)}"
    }

    fun account(text: String): HuyaAccount? {
        val root = json(text)
        val flag = root.text("isLogined")
        val uid = root.text("uid")
        if (flag !in listOf("true", "1") || uid.toLongOrNull()?.let { it > 0 } != true) return null
        return HuyaAccount(uid, root.text("userNick").ifBlank { "虎牙用户" }, root.text("userLogo"))
    }

    private fun response(text: String): JsonObject {
        val root = json(text)
        val code = root.text("returnCode")
        if (code != "0") {
            if (code in listOf("10030", "70001", "10039", "60043")) {
                throw IOException("虎牙要求额外验证（$code），请先在虎牙官方网页或 APP 完成验证")
            }
            throw IOException("虎牙登录服务返回错误（${code.ifBlank { "未知" }}），请重试")
        }
        return root
    }

    private fun json(text: String): JsonObject = try {
        val first = text.indexOf('{'); val last = text.lastIndexOf('}')
        if (first < 0 || last < first) throw IOException("虎牙返回了无效账号数据")
        JsonParser.parseString(text.substring(first, last + 1)).asJsonObject
    } catch (error: IOException) { throw error } catch (_: Exception) { throw IOException("虎牙返回了无效账号数据") }

    private fun JsonObject.text(name: String): String = get(name)?.takeUnless { it.isJsonNull }?.let { runCatching { it.asString }.getOrDefault("") } ?: ""
    private fun escape(value: String) = URLEncoder.encode(value, "UTF-8")
}

data class HuyaFollowingPage(val items: List<HuyaFollow>, val total: Int, val pageSize: Int, val pageIndex: Int)

/** Minimal JCE/WUP v3 codec for the official website's profile and own-account following methods. */
object HuyaWupCodec {
    fun encodeSubscription(uid:Long,guid:String,cookies:String,presenterUid:Long,following:Boolean,requestId:Int=1):ByteArray {
        val user=Writer().apply {number(0,uid);string(1,guid);string(2,"");string(3,"webh5&1.0.0&huya");string(4,cookies);number(5,0);string(6,"");string(7,"")}.bytes()
        val request=Writer().apply {structure(0,Writer().apply {structure(0,user);number(1,presenterUid);number(2,if(following)1 else 2);string(3,"web");emptyMap(4)}.bytes())}.bytes()
        val params=Writer().apply {byteMap(0,mapOf("tReq" to request))}.bytes()
        val packet=Writer().apply {number(1,3);number(2,0);number(3,0);number(4,requestId.toLong());string(5,"huyauserui");string(6,if(following)"addSubscribe"else"delSubscribe");binary(7,params);number(8,15000);emptyMap(9);emptyMap(10)}.bytes()
        return ByteBuffer.allocate(packet.size+4).putInt(packet.size+4).put(packet).array()
    }
    fun decodeSubscription(bytes:ByteArray):Int {
        if(bytes.size<4 || ByteBuffer.wrap(bytes).int!=bytes.size)throw IOException("虎牙收藏更改响应长度无效")
        val envelope=Reader(bytes.copyOfRange(4,bytes.size)).fields()
        val params=Reader(envelope[7] as? ByteArray ?: throw IOException("虎牙收藏更改响应为空")).fields()[0] as? Map<*,*> ?: throw IOException("虎牙收藏更改格式无效")
        val status=params[""] as? ByteArray ?: throw IOException("虎牙收藏更改缺少状态")
        val code=Reader(status).fields()[0] as? Long ?: throw IOException("虎牙收藏更改状态无效")
        if(code!=0L)throw IOException("虎牙收藏更改未完成（$code）")
        val response=Reader(params["tRsp"] as? ByteArray ?: throw IOException("虎牙收藏更改缺少结果")).fields()[0] as? Map<*,*> ?: throw IOException("虎牙收藏更改结果无效")
        val relation=response[0] as? Long ?: throw IOException("虎牙未确认关注状态")
        if(relation !in 0..Int.MAX_VALUE.toLong())throw IOException("虎牙返回无效关注状态")
        return relation.toInt()
    }
    fun encodeProfile(viewerUid:Long,targetUid:Long,guid:String,cookies:String,requestId:Int=1):ByteArray {
        val user=Writer().apply {number(0,viewerUid);string(1,guid);string(2,"");string(3,"webh5&1.0.0&huya");string(4,cookies);number(5,0);string(6,"");string(7,"")}.bytes()
        val request=Writer().apply {structure(0,Writer().apply {structure(0,user);number(1,targetUid)}.bytes())}.bytes()
        val params=Writer().apply {byteMap(0,mapOf("tReq" to request))}.bytes()
        val packet=Writer().apply {number(1,3);number(2,0);number(3,0);number(4,requestId.toLong());string(5,"huyauserui");string(6,"getUserProfile");binary(7,params);number(8,15000);emptyMap(9);emptyMap(10)}.bytes()
        return ByteBuffer.allocate(packet.size+4).putInt(packet.size+4).put(packet).array()
    }
    fun decodeProfile(bytes:ByteArray):HuyaAccount {
        if(bytes.size<4 || ByteBuffer.wrap(bytes).int!=bytes.size)throw IOException("虎牙资料响应长度无效")
        val envelope=Reader(bytes.copyOfRange(4,bytes.size)).fields()
        val params=Reader(envelope[7] as? ByteArray ?: throw IOException("虎牙资料为空")).fields()[0] as? Map<*,*> ?: throw IOException("虎牙资料格式无效")
        (params[""] as? ByteArray)?.let {if(Reader(it).fields()[0]!=0L)throw IOException("虎牙资料暂不可用")}
        val response=Reader(params["tRsp"] as? ByteArray ?: throw IOException("虎牙资料缺失")).fields()[0] as? Map<*,*> ?: throw IOException("虎牙资料格式无效")
        val profile=response[0] as? Map<*,*> ?: throw IOException("虎牙资料缺失")
        val user=profile[0] as? Map<*,*> ?: throw IOException("虎牙昵称缺失")
        val uid=(user[0] as? Long)?.takeIf {it>0}?.toString() ?: throw IOException("虎牙账号无效")
        val nick=(user[1] as? String)?.takeIf {it.isNotBlank()} ?: throw IOException("虎牙昵称尚未提供")
        return HuyaAccount(uid,nick,(user[2] as? String).orEmpty())
    }
    fun encodeFollowing(uid: Long, guid: String, cookies: String, page: Int, requestId: Int = 1): ByteArray {
        val user = Writer().apply {
            number(0, uid); string(1, guid); string(2, ""); string(3, "webh5&1.0.0&huya")
            string(4, cookies); number(5, 0); string(6, ""); string(7, "")
        }.bytes()
        val request = Writer().apply { structure(0, Writer().apply { structure(0, user); number(1, page.toLong()) }.bytes()) }.bytes()
        val params = Writer().apply { byteMap(0, mapOf("tReq" to request)) }.bytes()
        val packet = Writer().apply {
            number(1, 3); number(2, 0); number(3, 0); number(4, requestId.toLong())
            string(5, "huyauserui"); string(6, "getUserSubscribeToInfoList"); binary(7, params)
            number(8, 15000); emptyMap(9); emptyMap(10)
        }.bytes()
        return ByteBuffer.allocate(packet.size + 4).putInt(packet.size + 4).put(packet).array()
    }

    fun baseInfo(uid: Long, guid: String, cookies: String): ByteArray = Writer().apply {
        number(0, uid); string(1, guid); string(2, "webh5&1.0.0&huya"); string(3, "web")
        string(4, ""); string(5, ""); number(6, 0); string(7, ""); string(8, cookies)
        string(9, ""); emptyMap(10)
    }.bytes()

    fun decodeFollowing(bytes: ByteArray): HuyaFollowingPage {
        if (bytes.size < 4 || ByteBuffer.wrap(bytes).int != bytes.size) throw IOException("虎牙关注响应长度无效")
        val envelope = Reader(bytes.copyOfRange(4, bytes.size)).fields()
        val buffer = envelope[7] as? ByteArray ?: throw IOException("虎牙关注响应缺少数据")
        val params = Reader(buffer).fields()[0] as? Map<*, *> ?: throw IOException("虎牙关注响应格式无效")
        (params[""] as? ByteArray)?.let { status ->
            val code = Reader(status).fields()[0] as? Long ?: throw IOException("虎牙关注状态无效")
            if (code != 0L) throw IOException("虎牙关注同步失败（$code），请重新登录后重试")
        }
        val result = params["tRsp"] as? ByteArray ?: throw IOException("虎牙没有返回关注列表，请重新登录后重试")
        val fields = Reader(result).fields()[0] as? Map<*, *> ?: throw IOException("虎牙关注列表格式无效")
        val rawItems = fields[1] as? List<*> ?: throw IOException("虎牙关注列表缺失")
        val items = rawItems.map { raw ->
            val item = raw as? Map<*, *> ?: throw IOException("虎牙关注项目格式无效")
            val room = (item[5] as? Long)?.takeIf { it > 0 }?.toString() ?: (item[3] as? String).orEmpty()
            HuyaFollow(room, (item[2] as? String).orEmpty(), (item[12] as? String).orEmpty(),
                (item[13] as? String).orEmpty().ifBlank { (item[4] as? String).orEmpty() },
                item[9] == 1L, (item[0] as? Long)?.toString().orEmpty())
        }.filter { it.roomId.isNotBlank() }
        fun integer(tag: Int) = (fields[tag] as? Long)?.toInt() ?: 0
        return HuyaFollowingPage(items, integer(2), integer(3), integer(4))
    }

    internal class Writer {
        private val output = ByteArrayOutputStream()
        private val stream = DataOutputStream(output)
        private fun head(tag: Int, type: Int) { if (tag < 15) stream.writeByte((tag shl 4) or type) else { stream.writeByte(0xf0 or type); stream.writeByte(tag) } }
        fun number(tag: Int, value: Long) {
            when {
                value == 0L -> head(tag, 12)
                value in Byte.MIN_VALUE..Byte.MAX_VALUE -> { head(tag, 0); stream.writeByte(value.toInt()) }
                value in Short.MIN_VALUE..Short.MAX_VALUE -> { head(tag, 1); stream.writeShort(value.toInt()) }
                value in Int.MIN_VALUE..Int.MAX_VALUE -> { head(tag, 2); stream.writeInt(value.toInt()) }
                else -> { head(tag, 3); stream.writeLong(value) }
            }
        }
        fun string(tag: Int, value: String) { val bytes = value.toByteArray(Charsets.UTF_8); if (bytes.size <= 255) { head(tag, 6); stream.writeByte(bytes.size) } else { head(tag, 7); stream.writeInt(bytes.size) }; stream.write(bytes) }
        fun binary(tag: Int, bytes: ByteArray) { head(tag, 13); head(0, 0); number(0, bytes.size.toLong()); stream.write(bytes) }
        fun structure(tag: Int, bytes: ByteArray) { head(tag, 10); stream.write(bytes); head(0, 11) }
        fun byteMap(tag: Int, values: Map<String, ByteArray>) { head(tag, 8); number(0, values.size.toLong()); values.forEach { (key, value) -> string(0, key); binary(1, value) } }
        fun emptyMap(tag: Int) { head(tag, 8); number(0, 0) }
        fun strings(tag:Int,values:List<String>) {head(tag,9);number(0,values.size.toLong());values.forEach {string(0,it)}}
        fun bytes() = output.toByteArray()
    }

    internal class Reader(bytes: ByteArray) {
        private val input = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        fun fields(depth: Int = 0): Map<Int, Any> {
            if (depth > 24) throw IOException("虎牙关注数据层级过深")
            val fields = linkedMapOf<Int, Any>()
            try {
                while (input.hasRemaining()) {
                    val (tag, type) = head()
                    if (type == 11) break
                    fields[tag] = value(type, depth)
                }
            } catch (error: IOException) { throw error } catch (_: RuntimeException) { throw IOException("虎牙关注数据不完整") }
            return fields
        }
        private fun head(): Pair<Int, Int> { val first = input.get().toInt() and 255; return (if (first ushr 4 == 15) input.get().toInt() and 255 else first ushr 4) to (first and 15) }
        private fun length(): Int { val (_, type) = head(); val size = value(type, 0) as? Long ?: throw IOException("虎牙关注数据长度无效"); if (size !in 0..8_388_608L) throw IOException("虎牙关注数据过大"); return size.toInt() }
        private fun raw(size: Int): ByteArray { if (size < 0 || size > input.remaining()) throw IOException("虎牙关注数据长度无效"); return ByteArray(size).also { input.get(it) } }
        private fun value(type: Int, depth: Int): Any {
            if (depth > 24) throw IOException("虎牙关注数据层级过深")
            return when (type) {
                0 -> input.get().toLong()
                1 -> input.short.toLong()
                2 -> input.int.toLong()
                3 -> input.long
                4 -> input.float
                5 -> input.double
                6 -> String(raw(input.get().toInt() and 255), Charsets.UTF_8)
                7 -> String(raw(input.int), Charsets.UTF_8)
                8 -> { val size = length(); if (size > 100_000) throw IOException("虎牙关注数据项目过多"); val map = linkedMapOf<Any, Any>(); repeat(size) { val key = value(head().second, depth + 1); map[key] = value(head().second, depth + 1) }; map }
                9 -> { val size = length(); if (size > 100_000) throw IOException("虎牙关注数据项目过多"); List(size) { value(head().second, depth + 1) } }
                10 -> fields(depth + 1)
                12 -> 0L
                13 -> { if (head().second != 0) throw IOException("虎牙关注二进制格式无效"); raw(length()) }
                else -> throw IOException("虎牙关注数据类型无效（$type）")
            }
        }
    }
}
