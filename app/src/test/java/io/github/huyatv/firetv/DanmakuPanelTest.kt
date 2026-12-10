package io.github.huyatv.firetv

import android.app.Activity
import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[28])
class DanmakuPanelTest {
    @Test fun aNewPlayerNeverConnectsUntilExplicitlyEnabledAndClosesOnPause() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup();val ctx=controller.get()
        var opened=0;var closed=0
        val panel=DanmakuPanel(ctx,DanmakuOverlay(ctx),{}) {_,_,_->opened++;object:DanmakuFeed {override fun close() {closed++}}}
        panel.resume("13579");assertFalse(panel.enabled);assertEquals(0,opened)
        panel.setEnabled(true);assertEquals(1,opened)
        panel.pause();assertEquals(1,closed)
        panel.resume("13579");assertEquals(2,opened)
        panel.setEnabled(false);assertEquals(2,closed);panel.close()
        controller.pause().stop().destroy()
    }
    @Test fun densityAndAreaPersistWhileANewPlayerStillStartsOff() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup();val ctx=controller.get()
        val panel=DanmakuPanel(ctx,DanmakuOverlay(ctx),{}) {_,_,_->error("Must stay offline")}
        panel.configure(DanmakuDensity.RICH,DanmakuArea.BOTTOM);panel.close()
        val reopened=DanmakuPanel(ctx,DanmakuOverlay(ctx),{}) {_,_,_->error("Must stay offline")}
        assertEquals(DanmakuDensity.RICH,reopened.density);assertEquals(DanmakuArea.BOTTOM,reopened.area)
        assertFalse(reopened.enabled);reopened.close();controller.pause().stop().destroy()
    }
    @Test fun anArchivedVideoDoesNotConnectToTheLiveRoomChat() {
        val controller=Robolectric.buildActivity(Activity::class.java).setup();val ctx=controller.get()
        val panel=DanmakuPanel(ctx,DanmakuOverlay(ctx),{}) {_,_,_->error("Do not mix current live chat with old video")}
        panel.resume(null);panel.setEnabled(true)
        assertFalse(panel.enabled);assertTrue(panel.status.contains("历史"));panel.close();controller.pause().stop().destroy()
    }
}
