package io.github.huyatv.firetv
import android.content.Intent
import android.widget.EditText
import android.widget.TextView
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
