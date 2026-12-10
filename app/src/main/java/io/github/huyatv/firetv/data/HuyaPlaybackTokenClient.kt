package io.github.huyatv.firetv.data

import io.github.huyatv.firetv.core.HuyaPlaybackTokenCodec
import io.github.huyatv.firetv.core.HuyaPlaybackTokenLease
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class HuyaPlaybackTokenClient(private val transport:(ByteArray)->ByteArray=::post,private val clock:()->Long=System::currentTimeMillis) {
    fun fetch(streamName:String):HuyaPlaybackTokenLease=HuyaPlaybackTokenCodec.decode(transport(HuyaPlaybackTokenCodec.encode(streamName)),clock())
    companion object {
        // Borrow the shared pool, but never its cookies or unbounded API timeout/retries.
        private val client by lazy {HuyaHttp.apiClient.newBuilder().connectTimeout(6,TimeUnit.SECONDS).readTimeout(6,TimeUnit.SECONDS).writeTimeout(6,TimeUnit.SECONDS).callTimeout(6,TimeUnit.SECONDS).retryOnConnectionFailure(false).followRedirects(false).cookieJar(okhttp3.CookieJar.NO_COOKIES).build()}
        private fun post(bytes:ByteArray):ByteArray {
            val request=Request.Builder().url("https://wup.huya.com")
                .header("User-Agent",HuyaPlaybackTokenCodec.NATIVE_MEDIA_USER_AGENT)
                .header("Origin","https://www.huya.com").header("Referer","https://www.huya.com/")
                .post(bytes.toRequestBody("application/x-wup".toMediaType())).build()
            return client.newCall(request).execute().use {response ->
                if(!response.isSuccessful) throw IOException("虎牙播放令牌 HTTP ${response.code}")
                val body=response.body ?: throw IOException("虎牙播放令牌响应为空")
                if(body.contentLength()>HuyaPlaybackTokenCodec.MAX_RESPONSE_BYTES) throw IOException("虎牙播放令牌响应过大")
                body.byteStream().use {input ->
                    val output=ByteArrayOutputStream();val buffer=ByteArray(8192)
                    while(true) {
                        val count=input.read(buffer);if(count<0)break
                        if(output.size()+count>HuyaPlaybackTokenCodec.MAX_RESPONSE_BYTES) throw IOException("虎牙播放令牌响应过大")
                        output.write(buffer,0,count)
                    }
                    output.toByteArray()
                }
            }
        }
    }
}
