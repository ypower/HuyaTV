package io.github.huyatv.desktop

import io.github.huyatv.firetv.core.*
import org.junit.Assert.*
import org.junit.Test

class DesktopAdaptiveProbesTest {
    @Test fun probingAHigherGearKeepsTheCurrentFlvTransport() {
        val current=low.copy(id="low-flv",protocol="flv")
        val higher=next.copy(id="next-flv",protocol="flv")
        assertEquals(higher,DesktopAdaptiveProbes().candidate(listOf(low,current,next,higher),current,true,true,61_000,1000,1000))
    }
    private val low=StreamVariant("low","a","超清",2_000_000,"AL","hls",720,true,"q1")
    private val next=StreamVariant("next","b","蓝光",4_000_000,"AL","hls",1080,true,"q2")
    private val high=StreamVariant("high","c","4K",12_000_000,"AL","hls",2160,true,"q3")
    private val streams=listOf(high,next,low)
    @Test fun stablePlaybackProbesExactlyTheNextKnownGearAfterSixtySecondsWithoutResolutionCap() {
        val policy=DesktopAdaptiveProbes()
        assertNull(policy.candidate(streams,low,true,true,60_999,1000,1000))
        assertEquals(next,policy.candidate(streams,low,true,true,61_000,1000,1000))
        assertEquals(high,policy.candidate(streams,next,true,true,61_000,1000,1000))
        assertNull(policy.candidate(streams,low,false,true,61_000,1000,1000))
        assertNull(policy.candidate(streams,low,true,false,61_000,1000,1000))
        assertNull(policy.candidate(streams,low,true,true,61_000,1000,0))
        assertNull(policy.candidate(streams,low,true,true,61_000,1000,1000,setOf(next.id)))
        assertNull(policy.candidate(streams.map {it.copy(knownBitrate=false)},low,true,true,61_000,1000,1000))
    }
    @Test fun aRealStallAfterProbeReadyRestoresOriginalGearAndStartsTwoMinuteCooldown() {
        val policy=DesktopAdaptiveProbes()
        policy.begin(low)
        assertNull(policy.rollback(2000,1000)) // Initial source preparation is not a post-ready stall.
        policy.ready()
        assertNull(policy.rollback(1749,1000))
        assertEquals(low,policy.rollback(1750,1000))
        assertNull(policy.origin)
        assertNull(policy.candidate(streams,low,true,true,121_749,1000,1000))
        assertEquals(next,policy.candidate(streams,low,true,true,121_750,1000,1000))
        policy.begin(low);policy.ready();policy.reset()
        assertNull(policy.rollback(200_000,1000))
    }
    @Test fun segmentCacheEventsDoNotBecomeStallsWhileMediaTimeAdvancesAndPauseOrSeekResetsProgress() {
        val progress=DesktopPlaybackProgress();progress.reset(0)
        assertFalse(progress.buffering(500,500,true,20f))
        assertFalse(progress.buffering(1000,1000,true,0f))
        assertFalse(progress.buffering(2400,1000,true,0f))
        assertTrue(progress.buffering(2500,1000,true,0f))
        assertFalse(progress.buffering(2600,1500,true,10f))
        assertFalse(progress.buffering(5000,1500,false,0f))
        assertFalse(progress.buffering(6000,1500,true,0f))
        assertFalse(progress.buffering(6100,500,true,0f))
    }
}
