package io.github.huyatv.firetv

import android.content.Intent
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="w960dp-h540dp-land-mdpi")
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
class PlayerMessagesTest {
    @Test fun seekingMutesAndRestoresOriginalVolumeAfterReadyOrCancel() {
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent().putExtra("video","bad")).create()
        val activity=controller.get()
        val engine=io.github.huyatv.firetv.playback.PlaybackEngine(activity,{},{},{},{})
        try {
            val room=io.github.huyatv.firetv.core.RoomInfo("1","test","test","1",io.github.huyatv.firetv.core.ContentKind.VOD,videoId="video")
            engine.open(room,io.github.huyatv.firetv.core.StreamVariant("low","https://example.invalid/v.m3u8","low",1000),42000,false)
            for((name,value) in listOf("engine" to engine,"info" to room,"foreground" to true,"fatalMessage" to false,"chromeVisible" to false)) PlayerActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.set(activity,value)
            engine.player.seekTo(900000L)
            engine.player.volume=0.37f
            activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(2200))
            assertEquals(950000L,engine.player.currentPosition)
            assertEquals(0f,engine.player.volume,0.001f)
            activity.onWindowFocusChanged(false)
            assertEquals(0.37f,engine.player.volume,0.001f)
            for(volume in listOf(0.37f,0f)) {
                engine.player.volume=volume
                activity.dispatchKeyEvent(android.view.KeyEvent(0,0,android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,0))
                assertEquals(0f,engine.player.volume,0.001f)
                activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
                PlayerActivity::class.java.getDeclaredMethod("onPlayerState",Int::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,androidx.media3.common.Player.STATE_READY)
                assertEquals(volume,engine.player.volume,0.001f)
                activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_MEDIA_REWIND))
                assertEquals(0f,engine.player.volume,0.001f)
                activity.onWindowFocusChanged(false)
                assertEquals(volume,engine.player.volume,0.001f)
            }
        } finally {engine.release();controller.destroy()}
    }
    @Test fun hiddenVideoLeftSeeksFiveSecondsAndPreservesPause() {
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent().putExtra("video","bad")).create()
        val activity=controller.get()
        val engine=io.github.huyatv.firetv.playback.PlaybackEngine(activity,{},{},{},{})
        try {
            val room=io.github.huyatv.firetv.core.RoomInfo("1","test","test","1",io.github.huyatv.firetv.core.ContentKind.VOD,videoId="video")
            engine.open(room,io.github.huyatv.firetv.core.StreamVariant("low","https://example.invalid/v.m3u8","low",1000),42000,false)
            for((name,value) in listOf("engine" to engine,"info" to room,"foreground" to true,"fatalMessage" to false,"chromeVisible" to false)) {
                PlayerActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.set(activity,value)
            }
            activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_DPAD_LEFT))
            assertEquals(37000L,engine.player.currentPosition)
            activity.dispatchKeyEvent(android.view.KeyEvent(0,0,android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_DPAD_LEFT,1))
            assertEquals(37000L,engine.player.currentPosition)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(450))
            assertEquals(32000L,engine.player.currentPosition)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(250))
            assertEquals(27000L,engine.player.currentPosition)
            activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_DPAD_LEFT))
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
            assertEquals(27000L,engine.player.currentPosition)
            assertFalse(engine.player.playWhenReady)
            // Normal playback can advance during the feedback grace period.
            engine.player.seekTo(28000L)
            activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
            assertEquals(33000L,engine.player.currentPosition)
            val feedback=PlayerActivity::class.java.getDeclaredField("seekFeedback").apply {isAccessible=true}.get(activity) as TextView
            assertTrue(feedback.text.toString().contains("00:33"))
            activity.onWindowFocusChanged(false)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1000))
            assertEquals(33000L,engine.player.currentPosition)
            assertEquals(android.view.View.GONE,feedback.visibility)
            activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_MEDIA_REWIND))
            assertEquals(28000L,engine.player.currentPosition)
            // The Media3 controller reports pause through this setter callback.
            PlayerActivity::class.java.getDeclaredMethod("setPlayIntent",Boolean::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,false)
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1000))
            assertEquals(28000L,engine.player.currentPosition)
            assertEquals(android.view.View.GONE,feedback.visibility)
        } finally { engine.release(); controller.destroy() }
    }
    @Test fun selectingNewSourceAfterFatalBeginsFreshPlaybackAttempt() {
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent().putExtra("video","bad")).create()
        val activity=controller.get()
        val engine=io.github.huyatv.firetv.playback.PlaybackEngine(activity,{},{},{},{})
        try {
            val room=io.github.huyatv.firetv.core.RoomInfo("1","test","test","1",io.github.huyatv.firetv.core.ContentKind.VOD,videoId="video")
            val source=io.github.huyatv.firetv.core.StreamVariant("low","https://example.invalid/v.m3u8","low",1000)
            for((name,value) in listOf("engine" to engine,"info" to room,"foreground" to true)) PlayerActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.set(activity,value)
            PlayerActivity::class.java.getDeclaredMethod("setPlayIntent",Boolean::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,false)
            PlayerActivity::class.java.getDeclaredMethod("showError",String::class.java).apply {isAccessible=true}.invoke(activity,"原线路播放失败")
            PlayerActivity::class.java.getDeclaredMethod("switchSource",io.github.huyatv.firetv.core.StreamVariant::class.java).apply {isAccessible=true}.invoke(activity,source)
            assertFalse("Selecting a source must begin a fresh attempt",PlayerActivity::class.java.getDeclaredField("fatalMessage").apply {isAccessible=true}.getBoolean(activity))
            val message=activity.findViewById<TextView>(R.id.playback_status)
            assertEquals(android.view.View.GONE,(message.parent.parent as android.view.View).visibility)
            assertFalse(engine.player.playWhenReady)
        } finally {engine.release();controller.destroy()}
    }
    @Test fun hiddenLiveArrowWakesControlsWithoutSeeking() {
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent().putExtra("room","bad")).create()
        val activity=controller.get()
        val room=io.github.huyatv.firetv.core.RoomInfo("1","test","test","1",io.github.huyatv.firetv.core.ContentKind.LIVE)
        for((name,value) in listOf("info" to room,"fatalMessage" to false,"chromeVisible" to false)) {
            PlayerActivity::class.java.getDeclaredField(name).apply {isAccessible=true}.set(activity,value)
        }
        activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(PlayerActivity::class.java.getDeclaredField("chromeVisible").apply {isAccessible=true}.getBoolean(activity))
        val feedback=PlayerActivity::class.java.getDeclaredField("seekFeedback").apply {isAccessible=true}.get(activity) as TextView
        assertEquals(android.view.View.GONE,feedback.visibility)
        controller.destroy()
    }
    @Test fun bufferingIsCompactAndDoesNotReplaceFatalOrWakeChrome() {
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent().putExtra("video","bad")).create()
        val activity=controller.get()
        fun field(name:String)=PlayerActivity::class.java.getDeclaredField(name).apply {isAccessible=true}
        val show=PlayerActivity::class.java.getDeclaredMethod("showMessage",String::class.java,Boolean::class.javaPrimitiveType).apply {isAccessible=true}
        field("fatalMessage").setBoolean(activity,false)
        PlayerActivity::class.java.getDeclaredMethod("hideChrome").apply {isAccessible=true}.invoke(activity)
        show.invoke(activity,"正在缓冲…",false)
        val root=activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
        val panel=field("messagePanel").get(activity) as android.view.View
        assertEquals(android.view.View.GONE,panel.visibility)
        val indicator=field("transientIndicator").get(activity) as android.view.View
        for((width,height) in listOf(640 to 360,1920 to 1080)) {
            repeat(2) { root.measure(android.view.View.MeasureSpec.makeMeasureSpec(width,1073741824),android.view.View.MeasureSpec.makeMeasureSpec(height,1073741824)); root.layout(0,0,width,height) }
            assertTrue(indicator.width<=320)
            assertTrue(indicator.height<=64)
            assertFalse(indicator.isFocusable)
            val bitmap=android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap))
            val file=java.io.File(System.getProperty("user.dir"),"build/verification/android-player-buffer-${width}.png")
            file.parentFile.mkdirs(); file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        }
        assertFalse(field("chromeVisible").getBoolean(activity))
        assertEquals(android.view.View.GONE,activity.findViewById<android.view.View>(R.id.player_chrome).visibility)
        field("foreground").setBoolean(activity,true)
        field("loading").setBoolean(activity,false)
        PlayerActivity::class.java.getDeclaredMethod("onPlayerState",Int::class.javaPrimitiveType).apply {isAccessible=true}.invoke(activity,androidx.media3.common.Player.STATE_READY)
        assertEquals(android.view.View.GONE,indicator.visibility)
        show.invoke(activity,"fatal",true)
        show.invoke(activity,"stale buffering",false)
        assertTrue(field("fatalMessage").getBoolean(activity))
        assertEquals(android.view.View.VISIBLE,panel.visibility)
        assertEquals("fatal",activity.findViewById<TextView>(R.id.playback_status).text.toString())
        controller.destroy()
    }
    @Test fun longFailureWrapsWithinSmallViewport() {
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent().putExtra("video","bad" )).create()
        val activity=controller.get()
        val method=PlayerActivity::class.java.getDeclaredMethod("showError",String::class.java).apply { isAccessible=true }
        method.invoke(activity,"付费节目说明与重试提示。".repeat(200))
        val root=activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
        for((width,height) in listOf(640 to 360,1920 to 1080)) {
        root.measure(android.view.View.MeasureSpec.makeMeasureSpec(width,1073741824),android.view.View.MeasureSpec.makeMeasureSpec(height,1073741824))
        root.layout(0,0,width,height)
        root.measure(android.view.View.MeasureSpec.makeMeasureSpec(width,1073741824),android.view.View.MeasureSpec.makeMeasureSpec(height,1073741824))
        root.layout(0,0,width,height)
        val message=activity.findViewById<TextView>(R.id.playback_status)
        assertTrue("message must wrap inside viewport",message.width<width)
        assertTrue("long messages must wrap: width=${message.width} height=${message.height} lines=${message.lineCount}",message.lineCount>1)
        assertTrue("panel must fit viewport",(message.parent.parent as android.view.View).height<=height)
        val bitmap=android.graphics.Bitmap.createBitmap(width,height,android.graphics.Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bitmap))
        val file=java.io.File(System.getProperty("user.dir"),"build/verification/android-player-long-message-${width}.png")
        file.parentFile.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
        val panel=message.parent.parent as android.view.ViewGroup
        val retry=panel.getChildAt(panel.childCount-1)
        assertEquals(android.view.View.VISIBLE,retry.visibility)
        assertTrue("retry stays inside panel",retry.bottom<=panel.height)
        }
        controller.destroy()
    }
}
