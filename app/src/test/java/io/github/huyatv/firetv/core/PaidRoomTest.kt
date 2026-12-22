package io.github.huyatv.firetv.core

import io.github.huyatv.firetv.data.HuyaRepository
import io.github.huyatv.firetv.data.RoomPresentation
import org.junit.Assert.*
import org.junit.Test

class PaidRoomTest {
    private fun sample(id:String)=javaClass.getResourceAsStream("/huya/paid-$id.json")!!.bufferedReader().use {it.readText()}
    @Test fun actualPaidRoomsAreNotMistakenForOfflineAndDoNotRequestMedia() {
        for(id in listOf("154825","30608702")) {
            var profiles=0
            val repository=HuyaRepository({url->profiles++;assertTrue(url.contains("profileRoom"));sample(id)}) {throw AssertionError("Paid rooms must not request playback credentials")}
            val initial=assertThrows(RoomUnavailableException::class.java) {repository.loadPlaybackRoom(id)}
            assertEquals(RoomUnavailableReason.ACCESS_REQUIRED,initial.reason)
            assertTrue(initial.message.orEmpty().contains("观赛卡"))
            assertEquals(1,profiles)
            val recovery=assertThrows(RoomUnavailableException::class.java) {repository.checkRoomAvailable(id)}
            assertEquals(RoomUnavailableReason.ACCESS_REQUIRED,recovery.reason)
        }
    }
    @Test fun homeShowsPaidBadgeRatherThanOfflineForMaskedActiveRooms() {
        assertEquals("付费直播",RoomPresentation.parse("154825",sample("154825")).state)
    }
    @Test fun paymentFlagsSupportObservedRepresentationsAndNestedRoomPay() {
        for(flag in listOf("true","1","\"1\"","\"true\"")) {
            val json="""{"status":200,"data":{"liveStatus":"ON","liveData":{"isRoomPay":$flag}}}"""
            assertEquals(RoomUnavailableReason.ACCESS_REQUIRED,assertThrows(RoomUnavailableException::class.java) {HuyaParser.parseProfile("1",json)}.reason)
        }
        val nested="""{"status":200,"data":{"liveStatus":"OFF","realLiveStatus":"ON","liveData":{"roomPay":{"isRoomPay":1}}}}"""
        assertEquals(RoomUnavailableReason.ACCESS_REQUIRED,assertThrows(RoomUnavailableException::class.java) {HuyaParser.parseProfile("1",nested)}.reason)
    }
    @Test fun endedPaidRoomIsOfflineAndFreeRoomMarketingTextDoesNotCreateAPaywall() {
        val ended=sample("154825").replace("\"realLiveStatus\":\"ON\"","\"realLiveStatus\":\"OFF\"")
        assertEquals(RoomUnavailableReason.OFFLINE,assertThrows(RoomUnavailableException::class.java) {HuyaParser.parseProfile("1",ended)}.reason)
        assertEquals("未开播",RoomPresentation.parse("1",ended).state)
        val free="""{"status":200,"data":{"liveStatus":"ON","realLiveStatus":"ON","isRoomPay":false,"liveData":{"isRoomPay":0,"roomName":"观赛卡活动与会员抽奖"}}}"""
        assertEquals(ContentKind.LIVE,HuyaParser.parseProfile("1",free).kind)
        val conflicting=free.replace("\"isRoomPay\":0","\"isRoomPay\":1")
        assertEquals(ContentKind.LIVE,HuyaParser.parseProfile("1",conflicting).kind)
    }
}
