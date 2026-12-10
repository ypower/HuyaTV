package io.github.huyatv.firetv.data

import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object HuyaHttp {
    fun playbackUserAgent(source:io.github.huyatv.firetv.core.StreamVariant):String =
        if(io.github.huyatv.firetv.core.PlaybackLeasePolicy.isNativeFlv(source)) io.github.huyatv.firetv.core.HuyaPlaybackTokenCodec.NATIVE_MEDIA_USER_AGENT else USER_AGENT
    const val USER_AGENT="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    val apiClient:OkHttpClient=OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS).callTimeout(25,TimeUnit.SECONDS).retryOnConnectionFailure(true).build()
    // Live FLV connections are long-lived: they must not inherit the API's call deadline.
    val mediaClient:OkHttpClient=apiClient.newBuilder().callTimeout(0,TimeUnit.MILLISECONDS).readTimeout(20,TimeUnit.SECONDS).build()
}
class HuyaSession:Closeable {
    private val active=ConcurrentHashMap.newKeySet<Call>()
    @Volatile private var closed=false
    fun get(url:String):String {
        check(!closed) { "页面已关闭" }
        val call=HuyaHttp.apiClient.newCall(Request.Builder().url(url).header("User-Agent",HuyaHttp.USER_AGENT).header("Referer","https://www.huya.com/").build())
        active.add(call)
        try {
            if(closed || Thread.currentThread().isInterrupted) { call.cancel(); throw IOException("请求已取消") }
            return call.execute().use { response ->
                if(!response.isSuccessful) throw IOException("虎牙服务返回 HTTP ${response.code}")
                val body=response.body ?: throw IOException("虎牙服务返回空内容")
                body.byteStream().use { input ->
                    val output=ByteArrayOutputStream(); val buffer=ByteArray(8192); var total=0
                    while(true) { val count=input.read(buffer); if(count<0) break; total+=count; if(total>8*1024*1024) throw IOException("网页数据过大，请重试"); output.write(buffer,0,count) }
                    output.toString("UTF-8")
                }
            }
        } finally { active.remove(call) }
    }
    fun cancelRequests() { active.forEach { it.cancel() } }
    override fun close() { closed=true; cancelRequests() }
}
