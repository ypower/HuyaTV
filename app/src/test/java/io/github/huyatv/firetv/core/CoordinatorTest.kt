package io.github.huyatv.firetv.core
import org.junit.Assert.*
import org.junit.Test

class CoordinatorTest {
    private fun running()=PlaybackCoordinator().apply { sourceOpened(0); phaseChanged(PlaybackPhase.READY,2000) }
    private fun stall(c:PlaybackCoordinator,start:Long,duration:Long=3000) { c.phaseChanged(PlaybackPhase.BUFFERING,start); c.phaseChanged(PlaybackPhase.READY,start+duration) }
    @Test fun repeatedThreeSecondStallsTriggerRecoveryBeforeTwelveSecondTimeout() {
        val c=running(); stall(c,10_000); stall(c,20_000)
        assertFalse(c.frequentStalls(23_000,0)); stall(c,30_000)
        assertTrue(c.frequentStalls(33_000,0)); assertFalse(c.frequentStalls(33_000,30_000))
        assertFalse(c.frequentStalls(100_000,0))
    }
    @Test fun startupSeekAndPauseAreExcludedFromStallHistory() {
        val c=running(); stall(c,3000,1000)
        c.intentionalSeek(10_000); stall(c,11_000)
        c.playIntentChanged(false,20_000); stall(c,21_000)
        c.playIntentChanged(true,30_000); stall(c,31_000)
        assertFalse(c.frequentStalls(40_000,0))
    }
    @Test fun sourceReplacementResetsClockEvenWhenBufferingStateDoesNotChange() {
        val c=PlaybackCoordinator(); c.sourceOpened(1000); c.phaseChanged(PlaybackPhase.BUFFERING,1000)
        c.sourceOpened(14_000)
        assertEquals(14_000L,c.bufferingSince)
        c.phaseChanged(PlaybackPhase.READY,16_000); assertNull(c.bufferingSince)
    }
    @Test fun eachAuthFailureStreakGetsOneRefreshThenMustTryAnotherEndpoint() {
        val c=running(); assertTrue(c.allowAuthRefresh("AL-hls/path"))
        c.sourceOpened(20_000); assertFalse(c.allowAuthRefresh("AL-hls/path"))
        assertTrue(c.allowAuthRefresh("TX-hls/path"))
        c.resetRecovery(); assertTrue(c.allowAuthRefresh("AL-hls/path"))
    }
    @Test fun delayedRecoveryUsesLatestPauseAndSeekIntent() {
        val c=running(); val source=StreamVariant("b","https://cdn.huya.com/v.m3u8","720P")
        val execute={ c.target(source,ContentKind.VOD,90_000) }
        c.playIntentChanged(false,5000)
        assertFalse(execute().playWhenReady); assertEquals(90_000L,execute().positionMs)
        c.playIntentChanged(true,6000); assertTrue(execute().playWhenReady)
        assertEquals(0L,c.target(source,ContentKind.LIVE,90_000).positionMs)
    }
    @Test fun liveAndLoopEofRefreshRoomAndRecoveryEventuallyStops() {
        val c=running()
        assertEquals(EndAction.REFRESH_ROOM,c.afterEnd(ContentKind.LIVE))
        assertEquals(EndAction.REFRESH_ROOM,c.afterEnd(ContentKind.LOOP))
        assertEquals(EndAction.FINISHED,c.afterEnd(ContentKind.VOD))
        repeat(8) { assertTrue(c.beginRecovery()) }; assertFalse(c.beginRecovery())
    }
}
