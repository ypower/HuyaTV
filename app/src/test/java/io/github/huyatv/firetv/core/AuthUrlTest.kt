package io.github.huyatv.firetv.core
import org.junit.Assert.*
import org.junit.Test
class AuthUrlTest {
    private val original="https://al.hls.huya.com/src/room.m3u8?wsSecret=old&wsTime=1&seqid=10&ratio=2000"
    private val renewed="https://al.hls.huya.com/src/room.m3u8?wsSecret=new&wsTime=2&seqid=20&ratio=2000"
    @Test fun masterReloadKeepsLowLatencyParametersAndUsesFreshSignature() {
        assertEquals(renewed+"&_HLS_msn=40",AuthUrlRewriter.rewrite(original+"&_HLS_msn=40",original,renewed))
    }
    @Test fun oldSegmentCanUseRenewedAuthWithoutLosingItsOwnParameters() {
        assertEquals("https://al.hls.huya.com/src/room_0001.ts?wsSecret=new&wsTime=2&seqid=20&part=3",AuthUrlRewriter.rewrite("https://al.hls.huya.com/src/room_0001.ts?wsSecret=old&wsTime=1&seqid=10&part=3",original,renewed))
    }
    @Test fun renewalDoesNotLeakTokensToDifferentHostsOrStreams() {
        for(url in listOf("https://other.huya.com/src/room_1.ts?wsSecret=old&wsTime=1","https://al.hls.huya.com/src/other_1.ts?wsSecret=old&wsTime=1","https://al.hls.huya.com/src/room_1.ts")) {
            assertEquals(url,AuthUrlRewriter.rewrite(url,original,renewed))
        }
    }
    @Test fun aDifferentBroadcastPathRequiresAnExplicitPlayerRestart() {
        assertEquals(original,AuthUrlRewriter.rewrite(original,original,renewed.replace("room.m3u8","new-room.m3u8")))
    }
}
