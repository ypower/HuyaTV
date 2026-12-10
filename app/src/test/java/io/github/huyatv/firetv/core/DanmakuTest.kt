package io.github.huyatv.firetv.core

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class DanmakuTest {
    @Test fun roomUsesOfficialChannelIdentifiersInsteadOfItsPublicRoomNumber() {
        val room=HuyaDanmakuProtocol.room("13579","""var TT_ROOM_DATA={"id":"123456789","channel":"9990001","sid":"9990002"};""")
        assertEquals(123456789L,room.uid);assertEquals(9990001L,room.channel);assertEquals(9990002L,room.subChannel)
        assertThrows(IOException::class.java) {HuyaDanmakuProtocol.room("13579","<html>offline</html>")}
    }
    @Test fun normalPushReadsOnlyTextDanmaku() {
        // Independent JCE fixture: cmd 7, uri 1400, content at tag 3, message id at tag 5.
        val frame=hex("00071d0000141105782d00000b360968656c6c6f20545621507b")
        assertEquals("hello TV!",HuyaDanmakuProtocol.messages(frame).single().text)
        assertEquals("123",HuyaDanmakuProtocol.messages(frame).single().id)
        assertTrue(HuyaDanmakuProtocol.messages(frame.copyOf().apply {this[8]=0x79}).isEmpty())
        assertTrue(HuyaDanmakuProtocol.messages(frame.copyOf(10)).isEmpty())
    }
    @Test fun batchPushUsesTheSameTextDecoder() {
        val frame=hex("00161d0000210606636861743a311900010a0105781d00000b360968656c6c6f20545621207b0b")
        assertEquals(listOf(DanmakuMessage("hello TV!","123")),HuyaDanmakuProtocol.messages(frame))
    }
    @Test fun registrationNeverUsesTheBroadcasterAsTheViewerIdentity() {
        val room=DanmakuRoom("13579",123456,9991,9992)
        val packet=HuyaWupCodec.Reader(HuyaDanmakuProtocol.register(room,"guid")).fields()
        assertEquals(1L,packet[0])
        val user=HuyaWupCodec.Reader(packet[1] as ByteArray).fields()
        assertEquals(0L,user[0]);assertEquals(1L,user[1]);assertEquals(9991L,user[4]);assertEquals(9992L,user[5])
    }
    @Test fun richDensityAcceptsMoreMessagesWithoutLettingLanesOverlap() {
        val sparse=BulletLayout(DanmakuDensity.SPARSE,DanmakuArea.TOP)
        val rich=BulletLayout(DanmakuDensity.RICH,DanmakuArea.TOP)
        var sparseCount=0;var richCount=0
        for(time in 0L..3000L step 200) {
            if(sparse.offer("hello",100f,time,960f,540f,30f,120f))sparseCount++
            if(rich.offer("hello",100f,time,960f,540f,30f,120f))richCount++
            val rows=rich.frame(time,960f,120f).groupBy {it.line}
            rows.values.forEach {bullets->bullets.sortedBy {it.x}.zipWithNext().forEach {(a,b)->assertTrue(a.x+a.width+20<=b.x)}}
        }
        assertTrue(richCount>sparseCount)
        assertTrue(rich.frame(3000,960f,120f).all {it.y in 30f..270f})
    }
    @Test fun bottomAreaStaysInBottomHalfAndRejectsBlankOrOverloadedInput() {
        val layout=BulletLayout(DanmakuDensity.RICH,DanmakuArea.BOTTOM)
        assertFalse(layout.offer("\n\t",10f,0,960f,540f,30f,120f))
        assertTrue(layout.offer("底部第一行",70f,0,960f,540f,30f,120f))
        assertTrue("Bottom mode should start near the bottom, not near the screen centre",layout.frame(0,960f,120f).single().y>450f)
        layout.clear()
        repeat(1000) {layout.offer("弹幕",70f,it*200L,960f,540f,30f,120f)}
        val frame=layout.frame(199800,960f,120f)
        assertTrue(frame.size<=48);assertTrue(frame.isNotEmpty());assertTrue(frame.all {it.y in 270f..540f})
        layout.clear();assertTrue(layout.frame(200000,960f,120f).isEmpty())
    }
    private fun hex(value:String)=value.chunked(2).map {it.toInt(16).toByte()}.toByteArray()
}
