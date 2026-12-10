package io.github.huyatv.firetv.core
import org.junit.Assert.*
import org.junit.Test

class RecoveryTest {
    @Test fun recycledSourceIdCannotUndoAutomaticRecoveryDownshift() {
        val recycled=a.copy(id=low.id)
        val refreshedLow=low.copy(id="new-low")
        assertEquals(refreshedLow,RecoveryPolicy.refreshed(listOf(recycled,refreshedLow),low,true,100_000_000))
    }
    @Test fun removedLowRungUsesSmallestAvailableUpgradeDuringRecovery() {
        val middle=a.copy(id="middle",bitrate=1_000_000,height=540)
        assertEquals(middle,RecoveryPolicy.refreshed(listOf(a,middle),low,true,100_000_000))
    }
    @Test fun recycledSourceIdCannotChangeManualQuality() {
        assertNull(RecoveryPolicy.refreshed(listOf(a.copy(id=low.id)),low,false,100_000_000))
    }
    @Test fun sameLiveEofKeepsDownshiftButChangedProgrammeCanResetAutomaticQuality() {
        val c=PlaybackCoordinator()
        val liveChanged=c.contentChanged(ContentKind.LIVE,"",ContentKind.LIVE,"")
        assertFalse(liveChanged)
        assertEquals(low,RecoveryPolicy.refreshed(listOf(a,low),low,true,100_000_000,liveChanged))
        val programmeChanged=c.contentChanged(ContentKind.LOOP,"old",ContentKind.LOOP,"new")
        assertTrue(programmeChanged)
        assertEquals(a,RecoveryPolicy.refreshed(listOf(a,low),low,true,100_000_000,programmeChanged))
        assertEquals(low,RecoveryPolicy.refreshed(listOf(a,low),low,false,100_000_000,programmeChanged))
        assertTrue(c.contentChanged(ContentKind.LOOP,"",ContentKind.LIVE,""))
        assertTrue(c.contentChanged(ContentKind.VOD,"old",ContentKind.VOD,"new"))
        assertFalse(c.contentChanged(ContentKind.LOOP,"same",ContentKind.LOOP,"same"))
    }
    private val a=StreamVariant("a","https://a/v.m3u8","720P",2_000_000,"A","hls",720)
    private val b=a.copy(id="b",cdn="B",url="https://b/v.m3u8")
    private val low=a.copy(id="low",label="360P",bitrate=600_000,height=360)
    @Test fun manualQualityStillAllowsSameQualityCdnRecovery() {
        val target=RecoveryPolicy.next(listOf(a,b,low),a,setOf("a"),false,ContentKind.VOD,45_000,false)!!
        assertEquals(b,target.stream); assertEquals(45_000L,target.positionMs); assertFalse(target.playWhenReady)
    }
    @Test fun automaticRecoveryCanDowngradeWhenCurrentQualityIsExhausted() {
        assertEquals(low,RecoveryPolicy.next(listOf(a,b,low),a,setOf("a","b"),true,ContentKind.LOOP,90_000,true)!!.stream)
        assertNull(RecoveryPolicy.next(listOf(a,b,low),a,setOf("a","b"),false,ContentKind.LOOP,90_000,true))
    }
    @Test fun liveRecoveryDoesNotCarryVodSeekPosition() {
        assertEquals(0L,RecoveryPolicy.next(listOf(a,b),a,setOf("a"),true,ContentKind.LIVE,999_000,true)!!.positionMs)
    }
    @Test fun exhaustedEndpointsRequestRefreshInsteadOfRepeatingFailedSource() {
        assertNull(RecoveryPolicy.next(listOf(a,b),a,setOf("a","b"),true,ContentKind.LIVE,0,true))
    }
    @Test fun tokenRefreshRetainsThePreviouslyWorkingCdn() {
        assertEquals(b,RecoveryPolicy.refreshed(listOf(a,b,low),b,true,100_000_000))
    }
    @Test fun missingManualQualityDoesNotSilentlySelectAnotherResolution() {
        assertNull(RecoveryPolicy.refreshed(listOf(low),a,false,100_000_000))
        assertEquals(low,RecoveryPolicy.refreshed(listOf(low),a,true,100_000_000))
    }
    @Test fun newLiveProgrammeCanStartAboveTheOldLoopBitrateInAutomaticMode() {
        val newLive=a.copy(id="new-live",bitrate=1_200_000)
        assertEquals(newLive,RecoveryPolicy.refreshed(listOf(newLive),low,true,0,true))
        assertNull(RecoveryPolicy.refreshed(listOf(newLive),low,false,0,true))
    }
    @Test fun repeatedStallsDowngradeEvenWithOptimisticBandwidthAndSwapCdnAtMinimumQuality() {
        assertEquals(low,RecoveryPolicy.next(listOf(a,b,low),a,setOf("a"),true,ContentKind.LIVE,0,true,true)!!.stream)
        val alternate=low.copy(id="low-b",cdn="B")
        assertEquals(alternate,RecoveryPolicy.next(listOf(low,alternate),low,setOf("low"),true,ContentKind.LIVE,0,true,true)!!.stream)
    }
}
