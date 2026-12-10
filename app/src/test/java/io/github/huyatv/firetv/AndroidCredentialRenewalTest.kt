package io.github.huyatv.firetv

import android.content.Intent
import android.os.Looper
import android.os.SystemClock
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.HuyaRepository
import io.github.huyatv.firetv.playback.PlaybackEngine
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class AndroidCredentialRenewalTest {
    @Test fun nativePrefetchUpdatesFutureCredentialsWithoutReplacingTheActiveMediaItem()=withPlayer(false) { activity,engine,calls ->
        val oldItem=engine.player.currentMediaItem
        renew(activity)
        val current=field(activity,"current") as StreamVariant
        assertTrue(PlaybackLeasePolicy.isNativeFlv(current))
        assertEquals(2,calls())
        assertTrue(current.url.contains("fs=lease-2"))
        assertSame(oldItem,engine.player.currentMediaItem)
        assertFalse(field(activity,"loading") as Boolean)
        assertFalse(engine.player.playWhenReady)
    }
    @Test fun unavailableNativePrefetchKeepsActiveNativeSourceAndRetriesAfterFifteenSeconds()=withPlayer(true) { activity,engine,calls ->
        val old=field(activity,"current")
        val oldItem=engine.player.currentMediaItem
        renew(activity)
        assertSame("A web fallback must not displace a healthy native stream",old,field(activity,"current"))
        assertSame(oldItem,engine.player.currentMediaItem)
        assertFalse(field(activity,"loading") as Boolean)
        tick(activity)
        assertEquals(2,calls())
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(15_001))
        tick(activity)
        awaitRefresh(activity)
        assertEquals("Retry must use the explicit credential deadline, not raw wsTime",3,calls())
        assertSame(old,field(activity,"current"))
    }
    @Test fun openingNativeThenWebMediaChangesTheOutgoingUserAgent() {
        val received=java.util.concurrent.LinkedBlockingQueue<String>()
        val server=java.net.ServerSocket(0,2,java.net.InetAddress.getByName("127.0.0.1"))
        val listener=Thread {
            repeat(2) {
                server.accept().use { socket ->
                    val input=socket.getInputStream().bufferedReader()
                    var ua=""
                    while(true) {
                        val line=input.readLine() ?: break
                        if(line.isEmpty()) break
                        if(line.startsWith("User-Agent:",ignoreCase=true)) ua=line.substringAfter(':').trim()
                    }
                    received.add(ua)
                    socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1\r\nConnection: close\r\n\r\nx".toByteArray())
                }
            }
        }.apply {isDaemon=true;start()}
        val engine=PlaybackEngine(RuntimeEnvironment.getApplication(),{},{},{},{})
        try {
            val room=RoomInfo("1","test","test","1",ContentKind.LIVE)
            val source=StreamVariant("native","https://example.invalid/room.flv?ctype=huya_pc_exe&t=100","720P",protocol="flv")
            for(variant in listOf(source,source.copy(url="https://example.invalid/room.flv?ctype=huya_live"))) {
                engine.open(room,variant,0,false)
                val factory=PlaybackEngine::class.java.getDeclaredField("sourceFactory").apply {isAccessible=true}.get(engine) as OkHttpDataSource.Factory
                val data=factory.createDataSource()
                try { data.open(DataSpec(android.net.Uri.parse("http://127.0.0.1:${server.localPort}/"))) } finally {data.close()}
                val ua=received.poll(5,TimeUnit.SECONDS)
                if(variant==source) assertEquals(HuyaPlaybackTokenCodec.NATIVE_MEDIA_USER_AGENT,ua)
                else assertTrue(ua.orEmpty().startsWith("Mozilla/"))
            }
        } finally {engine.release();server.close();listener.join(1_000)}
    }
    private fun withPlayer(failRenewal:Boolean,body:(PlayerActivity,PlaybackEngine,()->Int)->Unit) {
        val profile="""{"status":200,"data":{"liveStatus":"ON","profileInfo":{"nick":"test","uid":"42"},"liveData":{"uid":"42","introduction":"test","bitRate":2000}}}"""
        val html="""var c={stream:{"data":[{"gameStreamInfoList":[{"sCdnType":"AL","sStreamName":"room","lPresenterUid":123,"sFlvUrl":"https://example.invalid/src","sFlvAntiCode":"wsSecret=web&wsTime=ffffffff"}]}],"vMultiStreamInfo":[{"sDisplayName":"720P","iBitRate":2000}]}};"""
        var calls=0
        val repository=HuyaRepository({url->if("cache.php" in url) profile else html}) {
            calls++
            if(failRenewal && calls>1) throw java.io.IOException("test native service unavailable")
            val now=System.currentTimeMillis()
            HuyaPlaybackTokenLease("fm=cHJlZml4XyQwXyQxXyQyXyQz&wsTime=ffffffff&fs=lease-$calls",now+299_000,if(calls==1) now-1 else now+270_000)
        }
        val room=repository.loadPlaybackRoom("123")
        val source=room.streams.single()
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(RuntimeEnvironment.getApplication(),PlayerActivity::class.java)).create()
        val activity=controller.get()
        val engine=PlaybackEngine(activity,{},{},{},{})
        engine.open(room,source,0,false)
        set(activity,"repository",repository);set(activity,"info",room);set(activity,"current",source);set(activity,"engine",engine)
        set(activity,"foreground",true);set(activity,"validated",true);set(activity,"input","123");set(activity,"loading",false)
        try {body(activity,engine,{calls})} finally {set(activity,"foreground",false);engine.release();set(activity,"engine",null);controller.destroy()}
    }
    private fun renew(activity:PlayerActivity) {PlayerActivity::class.java.getDeclaredMethod("renewLiveUrl").apply {isAccessible=true}.invoke(activity);awaitRefresh(activity)}
    private fun awaitRefresh(activity:PlayerActivity) {(field(activity,"future") as Future<*>).get(5,TimeUnit.SECONDS);shadowOf(Looper.getMainLooper()).idle()}
    private fun tick(activity:PlayerActivity)=(field(activity,"tick") as Runnable).run()
    private fun field(activity:PlayerActivity,name:String)=PlayerActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.get(activity)
    private fun set(activity:PlayerActivity,name:String,value:Any?)=PlayerActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.set(activity,value)
}
