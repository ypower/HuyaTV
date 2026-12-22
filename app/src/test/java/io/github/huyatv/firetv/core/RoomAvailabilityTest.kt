package io.github.huyatv.firetv.core

import io.github.huyatv.firetv.data.HuyaRepository
import org.junit.Assert.*
import org.junit.Test

class RoomAvailabilityTest {
    private fun profile(state:String)="""{"status":200,"data":{"liveStatus":"$state","profileInfo":{"nick":"test","uid":"42"},"liveData":{}}}"""
    @Test fun confirmedOffIsTypedAndCannotBeConfusedWithATransientMetadataFailure() {
        val failure=assertThrows(RoomUnavailableException::class.java) {HuyaParser.parseProfile("1",profile("OFF"))}
        assertEquals(RoomUnavailableReason.OFFLINE,failure.reason)
        assertTrue(failure.message.orEmpty().contains("直播已结束"))
        val unknown=assertThrows(IllegalStateException::class.java) {HuyaParser.parseProfile("1",profile("UNKNOWN"))}
        assertFalse(unknown is RoomUnavailableException)
    }
    @Test fun availabilityCheckReadsOnlyProfileAndPreservesLegitimateLoopState() {
        var requests=0
        val repository=HuyaRepository({url->requests++;assertTrue(url.contains("profileRoom"));profile("REPLAY")}) {throw AssertionError("State check must not request playback credentials")}
        assertEquals(ContentKind.LOOP,repository.checkRoomAvailable("1").kind)
        assertEquals(1,requests)
    }
}
