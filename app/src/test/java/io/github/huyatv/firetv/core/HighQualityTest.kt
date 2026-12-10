package io.github.huyatv.firetv.core

import org.junit.Assert.*
import org.junit.Test

class HighQualityTest {
    @Test fun originalTwoAndFourKDefinitionsKeepTheirResolutionAndUrls() {
        val html="""HNF_GLOBAL_INIT={"videoDefinitions":{"value":[{"sDefName":"4K 原画","sDefinition":"4k","sM3u8":"https://cdn.huya.com/4k.m3u8"},{"sDefName":"2K","sDefinition":"2k","sM3u8":"https://cdn.huya.com/2k.m3u8"},{"sDefName":"1080P","sDefinition":"1080","sM3u8":"https://cdn.huya.com/1080.m3u8"}]}};"""
        val streams=HuyaParser.parseVideo(html)
        assertEquals(listOf(2160,1440,1080),streams.map {it.height})
        assertEquals("https://cdn.huya.com/4k.m3u8",streams.first().url)
    }
    @Test fun manualQualityOptionsDoNotCollapseDifferentResolutionsWithEqualBitrates() {
        val fhd=StreamVariant("fhd","https://cdn.huya.com/1080.m3u8","1080P",6_000_000,"AL","hls",1080)
        val uhd=fhd.copy(id="uhd",url="https://cdn.huya.com/4k.m3u8",label="4K",height=2160)
        val other=uhd.copy(id="uhd-tx",url="https://cdn.huya.com/4k-tx.m3u8",cdn="TX")
        assertEquals(2,QualityOptions.choices(listOf(fhd,uhd,other)).size)
        assertEquals("uhd",QualityOptions.onLine(listOf(fhd,uhd,other),uhd,"AL").id)
    }
    @Test fun highBandwidthCanSelectAndUpgradeToSupported4k() {
        val fhd=StreamVariant("fhd","https://cdn.huya.com/1080.m3u8","1080P",6_000_000,"AL","hls",1080)
        val uhd=fhd.copy(id="uhd",url="https://cdn.huya.com/4k.m3u8",label="4K",height=2160,bitrate=20_000_000)
        assertEquals(uhd,AdaptivePolicy.chooseInitial(listOf(fhd,uhd),100_000_000))
        assertEquals(uhd,AdaptivePolicy.decide(listOf(fhd,uhd),fhd,PlaybackSample(90_000,30_000,100_000_000,false),0,true))
    }
}
