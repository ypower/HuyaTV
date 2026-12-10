package io.github.huyatv.firetv.core
import org.junit.Assert.*
import org.junit.Test

class BackendQualityTest {
    @Test fun providerLabelsAndOrderAreDisplayedWithoutResolutionAliases() {
        val low=StreamVariant("low","https://cdn.huya.com/low","流畅",500_000,height=360)
        val custom=StreamVariant("x","https://cdn.huya.com/x","影院增强档",20_000_000,height=2160)
        assertEquals("影院增强档",QualityOptions.display(custom))
        assertEquals(listOf(low,custom),QualityOptions.choices(listOf(low,custom,low.copy(id="other-cdn",cdn="TX"))))
    }
    @Test fun liveParserKeepsBackendGearsThatShareABitrate() {
        val html="""stream={"data":[{"gameStreamInfoList":[{"sCdnType":"AL","sStreamName":"stream","sHlsUrl":"https://cdn.huya.com/live","sHlsAntiCode":"fm=cHJlZml4XyQwXyQxXyQyXyQz&ctype=huya_live"}]}],"vMultiStreamInfo":[{"sDisplayName":"低延时","iBitRate":2000},{"sDisplayName":"清晰优先","iBitRate":2000},{"sDisplayName":"后台原画名","iBitRate":0}]};"""
        val streams=HuyaParser.parseLiveStreams(html,"123",20500)
        assertEquals(listOf("低延时","清晰优先","后台原画名"),QualityOptions.choices(streams).map {it.label})
        assertEquals(3,streams.map {it.id}.distinct().size)
    }
}
