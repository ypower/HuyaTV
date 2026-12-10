package io.github.huyatv.firetv.core

import org.junit.Assert.*
import org.junit.Test

class TransportPreferenceTest {
    private val hls=StreamVariant("hls","https://a/live.m3u8","高清",2_000_000,"AL","hls",720)
    private val flv=hls.copy(id="flv",protocol="flv",url="https://a/live.flv")
    @Test fun initialPreferenceSelectsTransportWithoutChangingQualityBudget() {
        val original=flv.copy(id="original",bitrate=20_000_000,height=2160)
        assertEquals(flv,AdaptivePolicy.chooseInitial(listOf(hls,flv,original),0,"flv"))
        assertEquals(hls,AdaptivePolicy.chooseInitial(listOf(flv,hls,original),0))
        assertEquals(hls,AdaptivePolicy.chooseInitial(listOf(hls),0,"flv"))
    }
    @Test fun manualQualitySelectionRetainsRequestedTransportAndCdn() {
        val txHls=hls.copy(id="tx-hls",cdn="TX")
        val txFlv=flv.copy(id="tx-flv",cdn="TX")
        val choices=listOf(hls,flv,txHls,txFlv)
        assertEquals(txFlv,QualityOptions.onLine(choices,hls,"TX","flv"))
        assertEquals(txHls,QualityOptions.onLine(choices,flv,"TX"))
        assertEquals(hls,QualityOptions.onLine(listOf(hls,txFlv),flv,"AL","flv"))
        assertEquals(listOf(hls),QualityOptions.choices(choices))
    }
    @Test fun newContentUsesRequestedTransportButManualRefreshRetainsChoice() {
        assertEquals(flv,RecoveryPolicy.refreshed(listOf(hls,flv),null,true,0,false,"flv"))
        assertEquals(flv,RecoveryPolicy.refreshed(listOf(hls,flv),hls,true,0,true,"flv"))
        assertEquals(hls,RecoveryPolicy.refreshed(listOf(hls,flv),hls,false,0,true,"flv"))
    }
    @Test fun adaptiveDownshiftPreservesCurrentTransport() {
        val lowHls=hls.copy(id="low-hls",bitrate=500_000,height=360,label="流畅")
        val lowFlv=lowHls.copy(id="low-flv",protocol="flv")
        assertEquals(lowFlv,AdaptivePolicy.decide(listOf(lowHls,lowFlv,flv),flv,PlaybackSample(30_000,1000,700_000,true,true),0,true))
    }
    @Test fun recoveryTriesAnotherCdnWithCurrentTransport() {
        val txHls=hls.copy(id="tx-hls",cdn="TX")
        val txFlv=flv.copy(id="tx-flv",cdn="TX")
        assertEquals(txFlv,RecoveryPolicy.next(listOf(flv,txHls,txFlv),flv,setOf(flv.id),true,ContentKind.LIVE,0,true)!!.stream)
    }
    @Test fun stalledRecoveryKeepsTransportWithinTheHighestLowerBitrate() {
        val lowHls=hls.copy(id="low-hls",bitrate=500_000,height=360,label="流畅")
        val lowFlv=lowHls.copy(id="low-flv",protocol="flv")
        val smallestFlv=lowFlv.copy(id="smallest-flv",bitrate=200_000)
        assertEquals(lowFlv,RecoveryPolicy.next(listOf(flv,lowHls,lowFlv,smallestFlv),flv,setOf(flv.id),true,ContentKind.LIVE,0,true,true)!!.stream)
        assertEquals(lowHls,RecoveryPolicy.next(listOf(flv,lowHls,smallestFlv),flv,setOf(flv.id),true,ContentKind.LIVE,0,true,true)!!.stream)
    }
    @Test fun refreshingChangedIdsRetainsTransportAtTheRecoveredQuality() {
        assertEquals(flv,RecoveryPolicy.refreshed(listOf(hls,flv),flv.copy(id="expired"),true,100_000_000))
    }
}
