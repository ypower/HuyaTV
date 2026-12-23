package io.github.huyatv.firetv

import android.content.Intent
import android.os.SystemClock
import androidx.media3.common.Player
import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.playback.PlaybackEngine
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28])
class PlayerStartupRecoveryTest {
    @Test fun paidRoomBackgroundRefreshStopsWithAccessMessageBeforeOfflineFallback()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        var requests=0
        set(activity,"repository",io.github.huyatv.firetv.data.HuyaRepository({url ->
            requests++; assertTrue("Access classification must only request room profile",url.contains("profileRoom"))
            paidProfile
        }) {throw AssertionError("Paid rooms must not request playback credentials")})
        PlayerActivity::class.java.getDeclaredMethod("renewLiveUrl").apply {isAccessible=true}.invoke(activity)
        (field(activity,"future") as java.util.concurrent.Future<*>).get(10,java.util.concurrent.TimeUnit.SECONDS)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1,requests)
        assertEquals(Player.STATE_IDLE,(field(activity,"engine") as PlaybackEngine).player.playbackState)
        val status=activity.findViewById<android.widget.TextView>(R.id.playback_status).text.toString()
        assertTrue(status,status.contains("观赛卡"))
        assertFalse(status,status.contains("直播已结束"))
        assertTrue(field(activity,"terminalRoom") as Boolean)
        state(activity,Player.STATE_READY); state(activity,Player.STATE_ENDED); tick(activity)
        assertEquals(1,requests)
        assertFalse(field(activity,"recoveryPending") as Boolean)
        assertEquals(status,activity.findViewById<android.widget.TextView>(R.id.playback_status).text.toString())
    }
    @Test fun automaticSwitchStopsPaidRoomBeforeOpeningAlternate()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        var requests=0
        set(activity,"repository",io.github.huyatv.firetv.data.HuyaRepository({url ->
            requests++; assertTrue(url.contains("profileRoom")); paidProfile
        }) {throw AssertionError("Paid rooms must not request playback credentials")})
        val alternate=(field(activity,"info") as RoomInfo).streams.last()
        PlayerActivity::class.java.getDeclaredMethod("startCheckedSource",StreamVariant::class.java,Long::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,alternate,0L)
        (field(activity,"future") as java.util.concurrent.Future<*>).get(10,java.util.concurrent.TimeUnit.SECONDS)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1,requests)
        assertEquals("a",(field(activity,"current") as StreamVariant).id)
        assertNull((field(activity,"engine") as PlaybackEngine).player.currentMediaItem)
        assertTrue(field(activity,"terminalRoom") as Boolean)
        assertTrue(activity.findViewById<android.widget.TextView>(R.id.playback_status).text.toString().contains("观赛卡"))
    }
    private val paidProfile="""{"status":200,"data":{"liveStatus":"OFF","realLiveStatus":"ON","isRoomPay":true,"profileInfo":{"nick":"test","uid":"42"},"liveData":{"isRoomPay":1,"roomPay":{"isRoomPay":1}}}}"""
    @Test fun backgroundRefreshStopsConfirmedOfflineRoom()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        set(activity,"input","1")
        set(activity,"repository",io.github.huyatv.firetv.data.HuyaRepository({"""{"status":200,"data":{"liveStatus":"OFF","profileInfo":{"nick":"test","uid":"42"},"liveData":{}}}"""}))
        PlayerActivity::class.java.getDeclaredMethod("renewLiveUrl").apply {isAccessible=true}.invoke(activity)
        (field(activity,"future") as java.util.concurrent.Future<*>).get(10,java.util.concurrent.TimeUnit.SECONDS)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(Player.STATE_IDLE,(field(activity,"engine") as PlaybackEngine).player.playbackState)
        assertTrue(activity.findViewById<android.widget.TextView>(R.id.playback_status).text.toString(),activity.findViewById<android.widget.TextView>(R.id.playback_status).text.toString().contains("直播已结束"))
        state(activity,Player.STATE_READY); state(activity,Player.STATE_ENDED); tick(activity)
        assertFalse(field(activity,"recoveryPending") as Boolean)
    }
    @Test fun cachedRecoveryChecksProfileAndStopsOfflineBeforeOpening()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        var requests=0
        set(activity,"repository",io.github.huyatv.firetv.data.HuyaRepository({url ->
            requests++; assertTrue(url.contains("profileRoom"))
            """{"status":200,"data":{"liveStatus":"OFF","profileInfo":{"nick":"test","uid":"42"},"liveData":{}}}"""
        }))
        state(activity,Player.STATE_ENDED)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        (field(activity,"future") as java.util.concurrent.Future<*>).get(10,java.util.concurrent.TimeUnit.SECONDS)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1,requests)
        assertNull((field(activity,"engine") as PlaybackEngine).player.currentMediaItem)
        assertTrue(field(activity,"terminalRoom") as Boolean)
        state(activity,Player.STATE_READY); state(activity,Player.STATE_ENDED); tick(activity)
        assertFalse(field(activity,"recoveryPending") as Boolean)
    }
    @Test fun unavailableProfileNetworkKeepsCachedRecoveryBounded()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        set(activity,"repository",io.github.huyatv.firetv.data.HuyaRepository({throw java.io.IOException("network")}))
        state(activity,Player.STATE_ENDED)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        (field(activity,"future") as java.util.concurrent.Future<*>).get(10,java.util.concurrent.TimeUnit.SECONDS)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals("1:a",(field(activity,"engine") as PlaybackEngine).player.currentMediaItem!!.mediaId)
        assertFalse(field(activity,"terminalRoom") as Boolean)
        assertEquals(1,(field(activity,"coordinator") as PlaybackCoordinator).recoveryAttempts)
    }
    @Test fun automaticSwitchChecksOfflineProfileBeforeOpeningAlternate()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        var requests=0
        set(activity,"repository",io.github.huyatv.firetv.data.HuyaRepository({url ->
            requests++; assertTrue(url.contains("profileRoom"))
            """{"status":200,"data":{"liveStatus":"OFF","profileInfo":{"nick":"test","uid":"42"},"liveData":{}}}"""
        }))
        val alternate=(field(activity,"info") as RoomInfo).streams.last()
        PlayerActivity::class.java.getDeclaredMethod("startCheckedSource",StreamVariant::class.java,Long::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,alternate,0L)
        (field(activity,"future") as java.util.concurrent.Future<*>).get(10,java.util.concurrent.TimeUnit.SECONDS)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(1,requests)
        assertEquals("a",(field(activity,"current") as StreamVariant).id)
        assertNull((field(activity,"engine") as PlaybackEngine).player.currentMediaItem)
        assertTrue(field(activity,"terminalRoom") as Boolean)
    }
    @Test fun liveWaitsForFirstOutputAtThirteenSeconds()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        tick(activity)
        assertFalse("Initial live keyframe wait must not restart the source",field(activity,"recoveryPending") as Boolean)
    }
    @Test fun liveInitialWaitIsBoundedAtTwentySeconds()=withPlayer(ContentKind.LIVE,20_000) { activity ->
        tick(activity)
        assertTrue(field(activity,"recoveryPending") as Boolean)
    }
    @Test fun recordedBufferRecoveryKeepsExistingThreshold() {
        for(kind in listOf(ContentKind.VOD,ContentKind.LOOP)) withPlayer(kind,13_000) { activity ->
            tick(activity)
            assertTrue(field(activity,"recoveryPending") as Boolean)
        }
    }
    @Test fun explicitFailureIsNeverHiddenByStartupGrace()=withPlayer(ContentKind.LIVE,1_000) { activity ->
        PlayerActivity::class.java.getDeclaredMethod("recover",String::class.java,Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType,Boolean::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,"播放错误",false,false,false,false)
        assertTrue(field(activity,"recoveryPending") as Boolean)
    }
    @Test fun readyThenBufferingIsARealStallEvenWithinStartupWindow()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        val state=PlayerActivity::class.java.getDeclaredMethod("onPlayerState",Int::class.javaPrimitiveType).apply {isAccessible=true}
        state.invoke(activity,Player.STATE_READY)
        state.invoke(activity,Player.STATE_BUFFERING)
        val coordinator=field(activity,"coordinator") as PlaybackCoordinator
        coordinator.phaseChanged(PlaybackPhase.READY,0)
        coordinator.phaseChanged(PlaybackPhase.BUFFERING,SystemClock.elapsedRealtime()-13_000)
        tick(activity)
        assertTrue(field(activity,"recoveryPending") as Boolean)
    }
    @Test fun firstLiveEofReconnectsCachedCurrentSourceWithoutMetadata()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        state(activity,Player.STATE_ENDED)
        assertFalse("A cached reconnect has not failed this source",failed(activity).contains("a"))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
        (field(activity,"future") as java.util.concurrent.Future<*>).get(10,java.util.concurrent.TimeUnit.SECONDS)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse("Cached retry must not start room metadata loading",field(activity,"loading") as Boolean)
        val engine=field(activity,"engine") as PlaybackEngine
        assertEquals("1:a",engine.player.currentMediaItem!!.mediaId)
        assertEquals("https://example.invalid/live.flv",engine.player.currentMediaItem!!.localConfiguration!!.uri.toString())
        assertTrue(engine.player.playWhenReady)
        state(activity,Player.STATE_ENDED)
        assertTrue("A second immediate EOF must escalate to metadata",failed(activity).contains("a"))
        assertTrue((activity.findViewById<android.widget.TextView>(R.id.playback_transient_status).text.toString()).contains("刷新播放地址"))
    }
    @Test fun expiredLiveLeaseBypassesCachedReconnect()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        val source=field(activity,"current") as StreamVariant
        set(activity,"current",source.copy(url=source.url+"?wsTime=1"))
        state(activity,Player.STATE_ENDED)
        assertTrue(failed(activity).contains("a"))
        assertTrue(activity.findViewById<android.widget.TextView>(R.id.playback_transient_status).text.toString().contains("刷新播放地址"))
    }
    @Test fun pausedLiveEofDoesNotScheduleReconnect()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        (field(activity,"coordinator") as PlaybackCoordinator).playIntentChanged(false,SystemClock.elapsedRealtime())
        (field(activity,"engine") as PlaybackEngine).player.playWhenReady=false
        state(activity,Player.STATE_ENDED)
        assertFalse(field(activity,"recoveryPending") as Boolean)
    }
    @Test fun healthyLiveEofResetsRetryBudgetWithoutClearingFailedLines()=withPlayer(ContentKind.LIVE,35_000) { activity ->
        val coordinator=field(activity,"coordinator") as PlaybackCoordinator
        repeat(7) { coordinator.beginRecovery() }
        failed(activity).add("broken-line")
        set(activity,"readySince",SystemClock.elapsedRealtime()-31_000)
        state(activity,Player.STATE_ENDED)
        assertEquals(1,coordinator.recoveryAttempts)
        assertTrue(failed(activity).contains("broken-line"))
    }
    @Test fun pausedLiveAndLoopEofResumeFromPhysicalPlayKeyRefreshesMetadata() {
        for(kind in listOf(ContentKind.LIVE,ContentKind.LOOP)) withPlayer(kind,13_000) { activity ->
            val engine=field(activity,"engine") as PlaybackEngine
            engine.player.playWhenReady=false
            state(activity,Player.STATE_ENDED)
            assertFalse(field(activity,"loading") as Boolean)
            assertFalse(field(activity,"recoveryPending") as Boolean)
            assertFalse(engine.player.playWhenReady)
            activity.onKeyDown(android.view.KeyEvent.KEYCODE_MEDIA_PLAY,android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_MEDIA_PLAY))
            assertTrue("Explicit play must refresh the ended room",field(activity,"loading") as Boolean)
            assertTrue((field(activity,"coordinator") as PlaybackCoordinator).playWhenReady)
            assertEquals("a",(field(activity,"current") as StreamVariant).id)
        }
    }
    @Test fun pausedLiveAndLoopEofResumeFromControllerCallbackRefreshesMetadataOnce() {
        for(kind in listOf(ContentKind.LIVE,ContentKind.LOOP)) withPlayer(kind,13_000) { activity ->
            val engine=field(activity,"engine") as PlaybackEngine
            engine.player.playWhenReady=false
            state(activity,Player.STATE_ENDED)
            assertFalse(engine.player.playWhenReady)
            engine.player.playWhenReady=true
            assertTrue("Player controller play intent must resume the ended room",field(activity,"loading") as Boolean)
            val generation=field(activity,"generation")
            playIntent(activity,true)
            assertEquals("Repeated play notifications must not start duplicate room requests",generation,field(activity,"generation"))
        }
    }
    @Test fun openingNewSourceClearsPausedEndpointEndMarker()=withPlayer(ContentKind.LIVE,13_000) { activity ->
        val engine=field(activity,"engine") as PlaybackEngine
        engine.player.playWhenReady=false
        state(activity,Player.STATE_ENDED)
        val source=field(activity,"current") as StreamVariant
        PlayerActivity::class.java.getDeclaredMethod("startSource",StreamVariant::class.java,Long::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,source,0L)
        engine.player.playWhenReady=true
        assertFalse("Playing a newly opened source must not refresh old EOF metadata",field(activity,"loading") as Boolean)
    }
    @Test fun recordedEofDoesNotAcquireLiveResumeRefreshBehavior()=withPlayer(ContentKind.VOD,13_000) { activity ->
        val engine=field(activity,"engine") as PlaybackEngine
        engine.player.playWhenReady=false
        state(activity,Player.STATE_ENDED)
        engine.player.playWhenReady=true
        assertFalse(field(activity,"loading") as Boolean)
    }
    private fun playIntent(activity:PlayerActivity,wantsPlay:Boolean)=PlayerActivity::class.java.getDeclaredMethod("setPlayIntent",Boolean::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,wantsPlay)
    @Suppress("UNCHECKED_CAST")
    private fun failed(activity:PlayerActivity)=field(activity,"failed") as MutableSet<String>
    private fun state(activity:PlayerActivity,value:Int)=PlayerActivity::class.java.getDeclaredMethod("onPlayerState",Int::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,value)
    private fun withPlayer(kind:ContentKind,elapsed:Long,body:(PlayerActivity)->Unit) {
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(60))
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(RuntimeEnvironment.getApplication(),PlayerActivity::class.java).putExtra("room","1")).create()
        val activity=controller.get()
        val engine=PlaybackEngine(activity,{},{},{ wantsPlay->playIntent(activity,wantsPlay) },{})
        set(activity,"input","1")
        set(activity,"repository",io.github.huyatv.firetv.data.HuyaRepository({"""{"status":200,"data":{"liveStatus":"ON","profileInfo":{"nick":"test","uid":"42"},"liveData":{}}}"""}))
        val source=StreamVariant("a","https://example.invalid/live.flv","source",1000,protocol="flv")
        set(activity,"foreground",true);set(activity,"validated",true);set(activity,"loading",false);set(activity,"engine",engine)
        set(activity,"info",RoomInfo("1","test","test","1",kind,streams=listOf(source,source.copy(id="b",bitrate=500))))
        set(activity,"current",source);set(activity,"lastSwitch",SystemClock.elapsedRealtime()-elapsed)
        (field(activity,"coordinator") as PlaybackCoordinator).sourceOpened(SystemClock.elapsedRealtime()-elapsed)
        engine.player.playWhenReady=true
        try { body(activity) } finally { set(activity,"foreground",false);engine.release();set(activity,"engine",null);controller.destroy() }
    }
    private fun tick(activity:PlayerActivity)=(field(activity,"tick") as Runnable).run()
    private fun field(activity:PlayerActivity,name:String)=PlayerActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.get(activity)
    private fun set(activity:PlayerActivity,name:String,value:Any?)=PlayerActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.set(activity,value)
}
