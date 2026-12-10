package io.github.huyatv.firetv.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import okhttp3.Call
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.lang.ref.WeakReference
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class CoverImages:Closeable {
    private val pool=Executors.newFixedThreadPool(2)
    private val main=Handler(Looper.getMainLooper())
    private val calls=ConcurrentHashMap.newKeySet<Call>()
    private val cache=object:LruCache<String,Bitmap>(6*1024) { override fun sizeOf(key:String,value:Bitmap)=value.byteCount/1024 }
    @Volatile private var closed=false
    fun load(view:ImageView,url:String) {
        view.tag=url
        if(closed || url.isBlank()) return
        cache.get(url)?.let { view.scaleType=ImageView.ScaleType.CENTER_CROP;view.setImageBitmap(it);return }
        val host=runCatching { URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        if(!url.startsWith("https://") || !(host=="msstatic.com" || host.endsWith(".msstatic.com") || host=="huya.com" || host.endsWith(".huya.com"))) return
        val target=WeakReference(view)
        pool.submit {
            if(closed || target.get()?.tag!=url) return@submit
            val call=HuyaHttp.apiClient.newCall(Request.Builder().url(url).header("Referer","https://www.huya.com/").build())
            calls.add(call)
            try {
                if(closed) { call.cancel(); return@submit }
                val bitmap=call.execute().use { response ->
                    if(!response.isSuccessful) return@use null
                    val body=response.body ?: return@use null
                    if(body.contentLength()>4*1024*1024) return@use null
                    val bytes=body.byteStream().use { input ->
                        val out=ByteArrayOutputStream();val block=ByteArray(8192);var total=0
                        while(true) {val n=input.read(block);if(n<0)break;total+=n;if(total>4*1024*1024)return@use null;out.write(block,0,n)}
                        out.toByteArray()
                    } ?: return@use null
                    val options=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                    BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
                    options.inSampleSize=1
                    while(options.outWidth/options.inSampleSize>960 || options.outHeight/options.inSampleSize>540) options.inSampleSize*=2
                    options.inJustDecodeBounds=false
                    BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
                } ?: return@submit
                if(!closed) { cache.put(url,bitmap);main.post {val current=target.get();if(!closed && current?.tag==url) {current.scaleType=ImageView.ScaleType.CENTER_CROP;current.setImageBitmap(bitmap)}} }
            } catch(_:Exception) { /* Keep the local mark when covers are unavailable. */ }
            finally { calls.remove(call) }
        }
    }
    override fun close() { closed=true;calls.forEach { it.cancel() };pool.shutdownNow();main.removeCallbacksAndMessages(null);cache.evictAll() }
}
