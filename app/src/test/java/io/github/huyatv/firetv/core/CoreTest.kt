package io.github.huyatv.firetv.core

import org.junit.Assert.*
import org.junit.Test

class CoreTest {
    @Test fun roomInputExtractsOfficialRoomAndRejectsUnrelatedHost() {
        assertEquals("29385237", Inputs.room(" https://www.huya.com/29385237?from=share "))
        assertEquals("abc_123", Inputs.room("abc_123"))
        for (bad in listOf("", "https://example.com/29385237", "https://www.huya.com.evil.test/29385237", "../foo")) {
            assertThrows(IllegalArgumentException::class.java) { Inputs.room(bad) }
        }
    }
    @Test fun replayRoomWithoutLiveStreamsKeepsVodUrlAndServerOffset() {
        val room = HuyaParser.parseProfile("29385237", """{"status":200,"data":{"liveStatus":"REPLAY","profileInfo":{"uid":"42","nick":"主播"},"liveData":{"uid":"42","introduction":"轮播节目","hlsUrl":"http://video.cdn.huya.com/a.m3u8?vid=99&x=1","videoSyncTime":9327}}}""")
        assertEquals(ContentKind.LOOP, room.kind)
        assertEquals(9_327_000L, room.initialPositionMs)
        assertEquals("https://video.cdn.huya.com/a.m3u8?vid=99&x=1", room.streams.single().url)
        assertEquals("99", room.videoId)
    }
    @Test fun offlineAndMalformedResponsesGiveUsefulFailure() {
        assertThrows(IllegalStateException::class.java) { HuyaParser.parseProfile("1", """{"status":200,"data":{"liveStatus":"OFF","liveData":{}}}""") }
        assertThrows(IllegalArgumentException::class.java) { HuyaParser.parseProfile("1", "<html>error</html>") }
    }
    @Test fun videoDefinitionsHandleWrappedFieldsAndBracesInsideStrings() {
        val html = """<script>HNF_GLOBAL_INIT={"name":"brace } inside", "videoDefinitions":{"value":[{"sDefName":{"value":"720P"},"sDefinition":"1300","sM3u8":"//cdn.huya.com/720.m3u8?x=1&y=2"},{"sDefName":"360P","sDefinition":"350","sM3u8":"https://cdn.huya.com/360.m3u8"}]}, extra:function(){return 1;}};</script>"""
        val streams = HuyaParser.parseVideo(html)
        assertEquals(listOf(720,360), streams.map { it.height })
        assertEquals("https://cdn.huya.com/720.m3u8?x=1&y=2", streams[0].url)
    }
    @Test fun liveVariantsRetainCdnAndBitrateAndPreferHttps() {
        val html = """var hyPlayerConfig={stream:{"data":[{"gameStreamInfoList":[{"sCdnType":"AL","sStreamName":"abc","sHlsUrl":"http://hls.huya.com/live","sHlsAntiCode":"wsSecret=ok&wsTime=123","sFlvUrl":"http://flv.huya.com/live","sFlvAntiCode":"wsSecret=ok&wsTime=123"}]}],"vMultiStreamInfo":[{"sDisplayName":"高清","iBitRate":2000},{"sDisplayName":"原画","iBitRate":0}]}};"""
        val streams=HuyaParser.parseLiveStreams(html,"42",6000)
        assertEquals(4, streams.size)
        assertTrue(streams.any { it.protocol=="hls" && it.bitrate==2_000_000 && it.cdn=="AL" && it.url.contains("ratio=2000") })
        assertTrue(streams.all { it.url.startsWith("https://") })
    }
    @Test fun prototypeFunctionsAreParsedAsDataWithoutExecutingJavascript() {
        val html="""HNF_GLOBAL_INIT={"videoDefinitions":{"_proto":function(){this.name="brace }";this.value=[];},"value":[{"sDefName":"720P","sDefinition":"1300","sM3u8":"https://cdn.huya.com/v.m3u8"}]},"unused":undefined};"""
        assertEquals("720P",HuyaParser.parseVideo(html).single().label)
    }
    @Test fun replayCataloguePreservesIdsDatesAndSkipsMissingVideo() {
        val html="""HNF_GLOBAL_INIT={"userPageLiveRecordVideoRsp":{"videoDataList":{"_proto":function(){this.vid=0;},"value":[{"date":"2026-12-10","videoData":{"vid":1136261656,"videoTitle":"斯诺克录像","covers":{"cover640":"https://img.huya.com/a.jpg"}}},{"videoData":{"vid":0}}]}}};"""
        val videos=HuyaParser.parseVideos(html)
        assertEquals(1,videos.size)
        assertEquals("1136261656",videos[0].id)
        assertEquals("2026-12-10",videos[0].date)
    }
    @Test fun videoInputAcceptsHuyaVideoLinksOnly() {
        assertEquals("1135785764",Inputs.videoId("https://www.huya.com/video/play/1135785764.html"))
        assertEquals("1135785764",Inputs.videoId("https://v.huya.com/play/1135785764.html?share=1"))
        assertThrows(IllegalArgumentException::class.java) { Inputs.videoId("javascript:alert(1)") }
    }
    @Test fun signatureUsesPublicTemplateAndRetainsUnrecognizedParameters() {
        val query=HuyaSigner.sign("fm=cHJlZml4XyQwXyQxXyQyXyQz&ctype=tars_mobile&t=103&fs=test&extra=keep","stream",42,1_700_000_000_000)
        assertTrue(query.contains("wsSecret=93171322733a30ba08b4cdc5b1fc3b9e"))
        assertTrue(query.contains("wsTime=65544560"))
        assertTrue(query.contains("uid=42"))
        assertTrue(query.contains("extra=keep"))
    }
    private val low = StreamVariant("low","https://a/low.m3u8","360P",600_000,"AL","hls",360)
    private val mid = StreamVariant("mid","https://a/mid.m3u8","720P",2_000_000,"AL","hls",720)
    private val high = StreamVariant("high","https://a/high.m3u8","1080P",6_000_000,"AL","hls",1080)
    @Test fun automaticStartupAvoidsUnmeasuredOriginalQuality() {
        assertEquals(mid,AdaptivePolicy.chooseInitial(listOf(high,mid,low),0))
        assertEquals(low,AdaptivePolicy.chooseInitial(listOf(high,mid,low),900_000))
    }
    @Test fun lowBufferAndInsufficientThroughputReduceQuality() {
        val next=AdaptivePolicy.decide(listOf(high,mid,low),mid,PlaybackSample(30_000,1_000,900_000,true),0,true)
        assertEquals(low,next)
    }
    @Test fun recoveryCooldownAndManualModeAvoidOscillation() {
        assertNull(AdaptivePolicy.decide(listOf(high,mid,low),mid,PlaybackSample(30_000,1_000,900_000,true),29_000,true))
        assertNull(AdaptivePolicy.decide(listOf(high,mid,low),mid,PlaybackSample(30_000,1_000,900_000,true),0,false))
    }
    @Test fun upgradesRequireSustainedHeadroomAndHealthyBuffer() {
        assertNull(AdaptivePolicy.decide(listOf(high,mid,low),low,PlaybackSample(30_000,25_000,10_000_000,false),0,true))
        assertEquals(mid,AdaptivePolicy.decide(listOf(high,mid,low),low,PlaybackSample(90_000,25_000,10_000_000,false),0,true))
    }
    @Test fun unknownBitrateDoesNotTriggerSpeculativeQualityUpgrade() {
        assertNull(AdaptivePolicy.decide(listOf(low,high.copy(knownBitrate=false)),low,PlaybackSample(90_000,25_000,100_000_000,false),0,true))
    }
    @Test fun publicWebSignatureDefaultsToProtocol100AndKeepsIssuedExpiration() {
        val query=HuyaSigner.sign("fm=cHJlZml4XyQwXyQxXyQyXyQz&ctype=huya_live&wsTime=6553f164&fs=test","stream",42,1_700_000_000_000)
        assertTrue(query.contains("t=100")); assertTrue(query.contains("u=10752"))
        assertTrue(query.contains("wsTime=6553f164")); assertTrue(query.contains("wsSecret=3e4f510de48e0583028cf3ea10350385"))
    }
    @Test fun failedQualityIsNotSelectedAgainByAdaptiveDowngrade() {
        assertNull(AdaptivePolicy.decide(listOf(low,mid),mid,PlaybackSample(90_000,1000,900_000,true),0,true,setOf("low")))
    }
    @Test fun urlRenewalIsRequestedBeforeServerExpirationOnlyForSignedStreams() {
        assertTrue(HuyaSigner.needsRefresh("https://cdn.huya.com/live.m3u8?wsTime=6553f164",1_700_000_071_000))
        assertFalse(HuyaSigner.needsRefresh("https://cdn.huya.com/live.m3u8?wsTime=6553f164",1_700_000_000_000))
        assertFalse(HuyaSigner.needsRefresh("https://cdn.huya.com/vod.m3u8",1_700_000_071_000))
    }
    @Test fun liveUpgradesUseAchievableBufferWithinTheLiveWindow() {
        assertEquals(mid,AdaptivePolicy.decide(listOf(low,mid),low,PlaybackSample(90_000,9_000,10_000_000,false,true),0,true))
        assertNull(AdaptivePolicy.decide(listOf(low,mid),low,PlaybackSample(90_000,3_000,10_000_000,false,true),0,true))
    }
}
