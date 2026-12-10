package io.github.huyatv.firetv.core

import io.github.huyatv.firetv.data.HuyaRepository
import org.junit.Assert.*
import org.junit.Test

class NativeRepositoryTest {
    private val profile="""{"status":200,"data":{"liveStatus":"ON","profileInfo":{"nick":"test","uid":"42"},"liveData":{"uid":"42","introduction":"test","bitRate":6000}}}"""
    private val html="""var config={stream:{"data":[{"gameStreamInfoList":[{"sCdnType":"AL","sStreamName":"123-stream","lPresenterUid":123,"sHlsUrl":"https://hls.huya.com/src","sHlsAntiCode":"wsSecret=web&wsTime=ffffffff","sFlvUrl":"https://flv.huya.com/src","sFlvAntiCode":"wsSecret=web&wsTime=ffffffff"},{"sCdnType":"TX","sStreamName":"123-stream","lPresenterUid":123,"sHlsUrl":"https://tx.hls.huya.com/src","sHlsAntiCode":"wsSecret=web&wsTime=ffffffff","sFlvUrl":"https://tx.flv.huya.com/src","sFlvAntiCode":"wsSecret=web&wsTime=ffffffff"}]}],"vMultiStreamInfo":[{"sDisplayName":"高清","iBitRate":2000},{"sDisplayName":"原画","iBitRate":0}]}};"""
    private fun page(url:String)=if("cache.php" in url)profile else html
    @Test fun metadataDoesNotAcquireTokensButPlaybackResolvesFlvOncePerStreamAndKeepsHlsSeparate() {
        var calls=0
        val now=System.currentTimeMillis()
        val lease=HuyaPlaybackTokenLease("fm=dGVzdF9zdHJlYW0%3D&wsSecret=seed&wsTime=${(now/1000+300).toString(16)}&ctype=huya_pc_exe&t=100",now+300_000,now+270_000)
        val repo=HuyaRepository(::page) {stream->assertEquals("123-stream",stream);calls++;lease}
        val metadata=repo.loadRoom("123")
        assertEquals(0,calls)
        val room=repo.loadPlaybackRoom("123")
        assertEquals(1,calls)
        assertEquals(metadata.streams.map {it.id},room.streams.map {it.id})
        assertEquals(metadata.streams.map {it.label},room.streams.map {it.label})
        assertEquals(metadata.streams.filter {it.protocol=="hls"},room.streams.filter {it.protocol=="hls"})
        room.streams.filter {it.protocol=="flv"}.forEach {source->
            assertTrue(source.url.contains("ctype=huya_pc_exe"));assertTrue(source.url.contains("u=31488"));assertFalse(source.url.contains("fm="))
            assertEquals(lease.expiresAtMillis,source.credentialExpiresAtMs)
            assertEquals(lease.refreshAtMillis,source.credentialRefreshAtMs)
            if(source.label=="原画")assertFalse(source.url.contains("ratio="))else assertTrue(source.url.contains("ratio=2000"))
        }
    }
    @Test fun unavailableNativeServiceKeepsProtocolSpecificWebFallbackWithoutRetryingEveryQuality() {
        var calls=0
        val repo=HuyaRepository(::page) {calls++;throw java.io.IOException("offline")}
        val old=repo.loadRoom("123");val fallback=repo.loadPlaybackRoom("123")
        assertEquals(1,calls);assertEquals(old.streams,fallback.streams)
    }
}
