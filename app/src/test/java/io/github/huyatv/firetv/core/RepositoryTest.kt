package io.github.huyatv.firetv.core
import io.github.huyatv.firetv.data.HuyaRepository
import org.junit.Assert.*
import org.junit.Test

class RepositoryTest {
    private val profile="""{"status":200,"data":{"liveStatus":"REPLAY","profileInfo":{"uid":"42","nick":"主播"},"liveData":{"uid":"42","introduction":"轮播","hlsUrl":"https://cdn.huya.com/original.m3u8?vid=99","videoSyncTime":90}}}"""
    private val video="""<title>回放标题</title><script>HNF_GLOBAL_INIT={"videoDefinitions":{"value":[{"sDefName":"720P","sDefinition":"1300","sM3u8":"https://cdn.huya.com/720.m3u8"},{"sDefName":"360P","sDefinition":"350","sM3u8":"https://cdn.huya.com/360.m3u8"}]}};</script>"""
    @Test fun loopRoomLoadsAllVideoQualitiesWhileKeepingRoomSync() {
        val repo=HuyaRepository { url -> when(url) {
            "https://mp.huya.com/cache.php?m=Live&do=profileRoom&roomid=29385237" -> profile
            "https://www.huya.com/video/play/99.html" -> video
            else -> error("Unexpected request $url")
        } }
        val room=repo.loadRoom("29385237")
        assertEquals(ContentKind.LOOP,room.kind); assertEquals(90_000L,room.initialPositionMs)
        assertEquals(listOf(720,360),room.streams.take(2).map { it.height }); assertEquals("29385237",room.id)
    }
    @Test fun unavailableVideoPageKeepsWorkingRoomReplayUrl() {
        val repo=HuyaRepository { url -> if(url.contains("profileRoom")) profile else throw java.io.IOException("503") }
        assertEquals("https://cdn.huya.com/original.m3u8?vid=99",repo.loadRoom("29385237").streams.single().url)
    }
    @Test fun offlineRoomStillAllowsArchivedReplayCatalogue() {
        val repo=HuyaRepository { url -> when(url) {
            "https://mp.huya.com/cache.php?m=Live&do=profileRoom&roomid=1" -> """{"status":200,"data":{"liveStatus":"OFF","profileInfo":{"uid":"42"}}}"""
            "https://www.huya.com/video/u/42?tabName=live&pageIndex=2" -> """{"userPageLiveRecordVideoRsp":{"videoDataList":{"value":[{"videoData":{"vid":123,"videoTitle":"昨天回放"}}]}}}"""
            else -> error("Unexpected request $url")
        } }
        assertEquals("123",repo.loadVideos("1",2).single().id)
        assertThrows(IllegalArgumentException::class.java) { repo.loadVideos("1",0) }
    }
    @Test fun archivedVideoUsesVodKindRatherThanRoomLoop() {
        val result=HuyaRepository { video }.loadVideo("99")
        assertEquals(ContentKind.VOD,result.kind); assertEquals("99",result.videoId)
    }
    @Test fun roomProvidedReplayCdnRemainsAvailableAsFailover() {
        val repo=HuyaRepository { url -> if(url.contains("profileRoom")) profile else video }
        assertTrue(repo.loadRoom("29385237").streams.any { it.url=="https://cdn.huya.com/original.m3u8?vid=99" })
    }
    @Test fun loopKeepsDistinctBackendQualityNamesEvenForTheSameAddress() {
        val sameUrl=video.replace("/360.m3u8","/720.m3u8")
        val repo=HuyaRepository {url->if(url.contains("profileRoom"))profile else sameUrl}
        assertEquals(listOf("720P","360P"),QualityOptions.choices(repo.loadRoom("29385237").streams).take(2).map {it.label})
    }
}
