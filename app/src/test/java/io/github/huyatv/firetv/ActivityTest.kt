package io.github.huyatv.firetv
import android.content.Intent
import android.widget.EditText
import android.widget.TextView
import android.view.View
import android.view.KeyEvent
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[25,28])
class ActivityTest {
    @Test fun retryingAfterFatalErrorRestartsChromeIdleTimer() {
        val intent=Intent(RuntimeEnvironment.getApplication(),PlayerActivity::class.java).putExtra("room","29385237")
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,intent).create()
        val activity=controller.get()
        val show=PlayerActivity::class.java.getDeclaredMethod("showMessage",String::class.java,Boolean::class.javaPrimitiveType).apply {isAccessible=true}
        show.invoke(activity,"播放失败",true)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        assertEquals(View.VISIBLE,activity.findViewById<View>(R.id.player_chrome).visibility)
        PlayerActivity::class.java.getDeclaredMethod("beginLoading",String::class.java).apply {isAccessible=true}.invoke(activity,"正在重新连接…")
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        assertEquals("A retry must restore auto-clear after leaving a fatal state",View.GONE,activity.findViewById<View>(R.id.player_chrome).visibility)
        controller.destroy()
    }
    @Test fun ordinaryPlayerChromeHidesAfterFiveIdleSecondsEvenBeforeMediaIsReady() {
        val intent=Intent(RuntimeEnvironment.getApplication(),PlayerActivity::class.java).putExtra("room","29385237")
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,intent).create()
        val activity=controller.get()
        val toolbar=activity.window.decorView.let { root ->
            fun find(view:View):View? {
                if(view is android.widget.LinearLayout && view.childCount>0 && (view.getChildAt(0) as? TextView)?.text=="返回") return view
                if(view is android.view.ViewGroup) for(i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
                return null
            }
            find(root)!!
        }
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        assertEquals("Idle playback must clear both the custom toolbar and Media3 chrome",View.GONE,toolbar.visibility)
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_UP))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(View.VISIBLE,toolbar.visibility)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(4))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_RIGHT))
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(4))
        assertEquals("Interaction inside a focused child must reset the idle timer",View.VISIBLE,toolbar.visibility)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(View.GONE,toolbar.visibility)
        controller.destroy()
    }
    @Test fun invalidRoomInputStaysOnHomeWithActionableError() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity=controller.get()
        val input=activity.findViewById<EditText>(R.id.room_input)
        assertNotNull("Home must provide remote-friendly room entry",input)
        input.setText("https://example.com/29385237")
        activity.findViewById<android.view.View>(R.id.open_room).performClick()
        assertTrue(activity.findViewById<TextView>(R.id.home_status).text.isNotBlank())
        assertNull(shadowOf(activity).nextStartedActivity)
        controller.pause().stop().destroy()
    }
    @Test fun validRoomLaunchesPlayerWithValidatedId() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity=controller.get()
        val input=activity.findViewById<EditText>(R.id.room_input)
        assertNotNull(input)
        input.setText("https://www.huya.com/29385237")
        activity.findViewById<android.view.View>(R.id.open_room).performClick()
        val intent=shadowOf(activity).nextStartedActivity
        assertNotNull(intent); assertEquals("29385237",intent.getStringExtra("room"))
        assertEquals(PlayerActivity::class.java.name,intent.component!!.className)
        controller.pause().stop().destroy()
    }
    @Test fun missingPlayerInputShowsErrorInsteadOfStartingUnrelatedRoom() {
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,Intent(RuntimeEnvironment.getApplication(),PlayerActivity::class.java)).setup()
        val status=controller.get().findViewById<TextView>(R.id.playback_status)
        assertNotNull(status); assertTrue(status.text.isNotBlank())
        controller.pause().stop().destroy()
    }
}
