package io.github.huyatv.desktop

import org.junit.Assert.*
import org.junit.Test

class DesktopSeekAcknowledgementTest {
    @Test fun optimisticNativeTimeCannotAcknowledgeASeekBeforeItsClockRollsBack() {
        val seek=DesktopSeekAcknowledgement();seek.request(16_165,0)
        assertEquals(16_165L,seek.poll(0,0,true,true,false))
        assertNull(seek.poll(500,16_165,true,true,false))
        assertEquals(16_165L,seek.target)
        assertEquals(16_165L,seek.poll(1500,10_771,true,true,false))
        assertNull(seek.poll(2000,16_165,true,true,false))
        assertNull(seek.poll(4600,16_165,true,true,false))
        assertNull(seek.target);assertFalse(seek.timedOut);assertEquals(2,seek.attempts)
    }
    @Test fun startupWaitsForSeekabilityAndReadyStateWithoutLosingTheRequestedHistory() {
        val seek=DesktopSeekAcknowledgement();seek.request(50_000,0)
        assertNull(seek.poll(500,0,false,true,true))
        assertNull(seek.poll(1000,0,true,false,true))
        assertEquals(50_000L,seek.target);assertEquals(0,seek.attempts)
        assertEquals(50_000L,seek.poll(1500,0,true,true,true))
        assertNull(seek.poll(2000,50_000,true,true,true))
        assertNull(seek.poll(4600,52_600,true,true,true))
        assertNull(seek.target)
    }
    @Test fun requestsAreBoundedWhenNativePlaybackNeverAcknowledgesTheTarget() {
        val seek=DesktopSeekAcknowledgement();seek.request(50_000,0)
        assertEquals(50_000L,seek.poll(0,0,true,true,false))
        assertEquals(50_000L,seek.poll(2000,0,true,true,false))
        assertEquals(50_000L,seek.poll(4000,0,true,true,false))
        assertNull(seek.poll(6000,0,true,true,false));assertEquals(3,seek.attempts)
        assertNull(seek.poll(15_001,0,true,true,false))
        assertNull(seek.target);assertTrue(seek.timedOut)
    }
    @Test fun aNewSeekReplacesTheOldTargetIncludingASeekToZero() {
        val seek=DesktopSeekAcknowledgement();seek.request(50_000,0);seek.poll(0,0,true,true,false)
        seek.request(0,1000)
        assertEquals(0L,seek.target);assertEquals(0,seek.attempts)
        assertEquals(0L,seek.poll(1000,50_000,true,true,false))
    }
}
