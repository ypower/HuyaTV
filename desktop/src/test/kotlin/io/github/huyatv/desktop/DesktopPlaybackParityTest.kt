package io.github.huyatv.desktop

import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.DanmakuFeed
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class DesktopPlaybackParityTest {
    @Test fun replayHistorySurvivesRestartAndClearsNearEndWithoutGrowingUnbounded() {
        val file=Files.createTempDirectory("huya-history").resolve("history.json")
        val history=DesktopPlaybackHistory(file)
        history.save("123",65_000,600_000)
        assertEquals(65_000,DesktopPlaybackHistory(file).position("123"))
        history.save("123",580_001,600_000)
        assertEquals(0,DesktopPlaybackHistory(file).position("123"))
        for(id in 100..160) history.save("$id",50_000,600_000)
        assertEquals(0,history.position("100"))
        assertEquals(50_000,history.position("160"))
        history.save("invalid",50_000,600_000)
        assertEquals(0,history.position("invalid"))
    }
    @Test fun danmakuStartsOffPersistsOnlySettingsAndRejectsStaleFeedsAfterBackground() {
        val directory=Files.createTempDirectory("huya-danmaku")
        val view=RecordingBullets()
        var deliveries:((DanmakuMessage)->Unit)?=null
        var connects=0;var closes=0
        val factory:(String,(DanmakuMessage)->Unit,(String)->Unit)->DanmakuFeed={_,received,_->
            connects++;deliveries=received;object:DanmakuFeed { override fun close() {closes++} }
        }
        val panel=DesktopDanmakuController(directory,view,factory)
        panel.resume("29385237");panel.setPlaying(true)
        assertFalse(panel.enabled);assertEquals(0,connects)
        panel.configure(DanmakuDensity.RICH,DanmakuArea.BOTTOM)
        panel.setEnabled(true)
        assertEquals(1,connects)
        val stale=deliveries!!
        panel.setPlaying(false)
        assertEquals(0,closes)
        stale(DanmakuMessage("late","old"))
        assertTrue(view.offered.isEmpty())
        panel.setPlaying(true)
        assertEquals(1,connects)
        panel.pause()
        assertEquals(1,closes)
        panel.resume("29385237")
        assertEquals(2,connects)
        stale(DanmakuMessage("late after background","old2"))
        assertTrue(view.offered.isEmpty())
        panel.close()
        val reloaded=DesktopDanmakuController(directory,RecordingBullets(),factory)
        assertFalse(reloaded.enabled)
        assertEquals(DanmakuDensity.RICH,reloaded.density)
        assertEquals(DanmakuArea.BOTTOM,reloaded.area)
        reloaded.close()
    }
    @Test fun historicalVideoCannotConnectToCurrentLiveChatAndFeedFailureDoesNotEscape() {
        val view=RecordingBullets()
        var connects=0
        val panel=DesktopDanmakuController(Files.createTempDirectory("huya-vod-bullets"),view,{_,_,_->connects++;error("socket failed")})
        panel.resume(null);panel.setPlaying(true);panel.setEnabled(true)
        assertFalse(panel.enabled);assertEquals(0,connects)
        assertTrue(panel.status.contains("历史"))
        panel.resume("29385237");panel.setEnabled(true)
        assertEquals(1,connects)
        assertTrue(panel.status.contains("暂时"))
        panel.close()
    }
    private class RecordingBullets:DesktopBulletView {
        val offered=mutableListOf<DanmakuMessage>()
        override fun configure(density:DanmakuDensity,area:DanmakuArea) {}
        override fun setRunning(running:Boolean) {}
        override fun offer(message:DanmakuMessage) { offered+=message }
        override fun clear() {}
    }
}
