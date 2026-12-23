package io.github.huyatv.desktop

import org.junit.Assert.*
import org.junit.Test

class DesktopSeekMuteTest {
    @Test fun newGestureDoesNotCaptureStaleTemporaryMuteAfterRestore() {
        var native=false;var written=false
        val guard=DesktopSeekMute({native},{written=it})
        guard.begin();native=true;guard.release(0);guard.tick(250,true)
        assertFalse(written)
        guard.begin();guard.release(300);guard.tick(550,true)
        assertFalse(written)
    }
    @Test fun immediateSeekAfterMuteToggleUsesUserIntentDespiteStaleNativeRead() {
        var written=false
        val guard=DesktopSeekMute({false},{written=it})
        guard.toggle();guard.begin();guard.release(0);guard.tick(250,true)
        assertTrue(written)
    }
    @Test fun holdsMuteUntilReleaseGraceAndSeekAcknowledgement() {
        var muted=false
        val guard=DesktopSeekMute({muted},{muted=it})
        guard.begin();assertTrue(muted)
        guard.tick(1000,true);assertTrue(muted)
        guard.release(1000);guard.tick(1249,true);assertTrue(muted)
        guard.tick(1250,false);assertTrue(muted)
        guard.tick(1300,true);assertFalse(muted)
    }
    @Test fun cancellationAndTimeoutRestoreUserIntentWithoutChangingVolume() {
        var muted=true
        val guard=DesktopSeekMute({muted},{muted=it})
        guard.begin();guard.release(0);guard.tick(5000,false);assertTrue(muted)
        guard.toggle();guard.begin();guard.toggle();guard.cancel();assertTrue(muted)
        guard.toggle();guard.begin();guard.release(0);guard.begin();guard.release(100)
        guard.tick(350,true);assertFalse(muted)
        guard.begin();guard.cancel();assertFalse(muted)
        guard.begin();guard.release(1000);guard.tick(6000,false);assertFalse(muted)
    }
}
