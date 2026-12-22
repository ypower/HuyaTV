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
    @Test fun hiddenVideoLeftSeeksFiveSecondsAndPreservesPause() {
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent().putExtra("video","bad")).create()
        val activity=controller.get()
        val engine=io.github.huyatv.firetv.playback.PlaybackEngine(activity,{},{},{},{})
        try {
            val room=io.github.huyatv.firetv.core.RoomInfo("1","test","test","1",io.github.huyatv.firetv.core.ContentKind.VOD,videoId="video")
            engine.open(room,io.github.huyatv.firetv.core.StreamVariant("low","https://example.invalid/v.m3u8","low",1000),42000,false)
            for((name,value) in listOf("engine" to engine,"info" to room,"fatalMessage" to false,"chromeVisible" to false)) {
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
