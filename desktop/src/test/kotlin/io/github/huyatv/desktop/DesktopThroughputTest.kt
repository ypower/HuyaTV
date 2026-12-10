package io.github.huyatv.desktop

import org.junit.Assert.*
import org.junit.Test

class DesktopThroughputTest {
    @Test fun hlsPlaylistBytesDoNotMaskTheLargerGrowingMediaCounter() {
        val throughput=DesktopThroughput()
        throughput.updateNative(1000,1218,10000)
        assertEquals(80000,throughput.updateNative(2000,1218,20000))
    }
    @Test fun hlsDemuxBytesRemainObservableWhenAccessInputBytesAreUnavailable() {
        val throughput=DesktopThroughput()
        assertEquals(0,throughput.updateNative(1000,0,1000))
        assertEquals(8000,throughput.updateNative(2000,0,2000))
    }
    @Test fun changingNativeCounterDoesNotCreateAFictitiousThroughputSpike() {
        val throughput=DesktopThroughput()
        throughput.updateNative(1000,0,1000)
        assertEquals(8000,throughput.updateNative(2000,0,2000))
        assertEquals(0,throughput.updateNative(3000,100000,3000))
        assertEquals(8000,throughput.updateNative(4000,101000,4000))
        throughput.reset()
        assertEquals(0,throughput.updateNative(5000,0,900000))
    }
}
