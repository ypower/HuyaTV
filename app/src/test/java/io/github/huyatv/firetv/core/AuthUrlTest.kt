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
    @Test fun routedHuyaSegmentRenewsMatchingLeaseAndKeepsExtinfAndRatio() {
        val old="https://al.hls.huya.com/src/123-456-789.m3u8?wsSecret=old&wsTime=1&seqid=10&ratio=2000"
        val fresh=old.replace("wsSecret=old","wsSecret=new").replace("wsTime=1","wsTime=2").replace("seqid=10","seqid=20")
        val segment="https://al.hls.huya.com/src/al.rtmp.huya.com_123-456-789_2000-1768000000.ts?wsSecret=old&wsTime=1&seqid=10&ratio=2000&EXTINF=6.000"
        assertEquals(segment.replace("wsSecret=old","wsSecret=new").replace("wsTime=1","wsTime=2").replace("seqid=10","seqid=20"),AuthUrlRewriter.rewrite(segment,old,fresh))
        assertEquals(segment.replace("wsSecret=old","wsSecret=unrelated"),AuthUrlRewriter.rewrite(segment.replace("wsSecret=old","wsSecret=unrelated"),old,fresh))
        assertEquals(segment.replace("123-456-789","123-456-780"),AuthUrlRewriter.rewrite(segment.replace("123-456-789","123-456-780"),old,fresh))
    }
}
