package io.github.huyatv.firetv
import io.github.huyatv.firetv.data.RoomPresentation
import org.junit.Assert.*
import org.junit.Test

class RoomPresentationTest {
    @Test fun offlineRoomStillProvidesIdentityAndReplayEntry() {
        val room=RoomPresentation.parse("29385237","""{"status":200,"data":{"liveStatus":"OFF","profileInfo":{"nick":"主播甲"},"liveData":{"roomName":"节目标题","screenshot":"http://huyaimg.msstatic.com/a.jpg"}}}""")
        assertEquals("主播甲",room.name); assertEquals("节目标题",room.title)
        assertEquals("未开播",room.state); assertEquals("https://huyaimg.msstatic.com/a.jpg",room.cover)
    }
    @Test fun loopAndMaliciousImageLinksAreHandledWithoutLaunchingAnything() {
        val room=RoomPresentation.parse("29385237","""{"status":200,"data":{"liveStatus":"REPLAY","profileInfo":{"nick":"测试"},"liveData":{"screenshot":"file:///tmp/private"}}}""")
        assertEquals("轮播中",room.state); assertEquals("",room.cover)
    }
}
