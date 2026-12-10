package io.github.huyatv.firetv.core

import io.github.huyatv.firetv.data.HuyaPlaybackTokenClient
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.nio.ByteBuffer

class HuyaPlaybackTokenCodecTest {
    private val now=1_700_000_000_000L
    private val token="wsSecret=fake-test-only&wsTime=6553f100&ctype=huya_pc_exe&t=100"
    private fun packet(token:String=this.token,expiry:Long=0,status:Long=0):ByteArray {
        val response=HuyaWupCodec.Writer().apply {structure(0,HuyaWupCodec.Writer().apply {string(0,token);number(1,expiry)}.bytes())}.bytes()
        val params=HuyaWupCodec.Writer().apply {byteMap(0,mapOf("" to HuyaWupCodec.Writer().apply {number(0,status)}.bytes(),"tRsp" to response))}.bytes()
        val body=HuyaWupCodec.Writer().apply {number(1,3);binary(7,params)}.bytes()
        return ByteBuffer.allocate(body.size+4).putInt(body.size+4).put(body).array()
    }
    @Test fun requestHasAnonymousNativeUserAndOfficialAppFields() {
        val bytes=HuyaPlaybackTokenCodec.encode("test-stream",42)
        assertEquals(bytes.size,ByteBuffer.wrap(bytes).int)
        val envelope=HuyaWupCodec.Reader(bytes.copyOfRange(4,bytes.size)).fields()
        assertEquals(3L,envelope[1]); assertEquals(42L,envelope[4])
        assertEquals("liveui",envelope[5]);assertEquals("getCdnTokenInfoEx",envelope[6])
        assertEquals(6000L,envelope[8])
        val params=HuyaWupCodec.Reader(envelope[7] as ByteArray).fields()[0] as Map<*,*>
        assertEquals(setOf("tReq"),params.keys)
        val request=HuyaWupCodec.Reader(params["tReq"] as ByteArray).fields()[0] as Map<*,*>
        assertEquals("",request[0]);assertEquals("test-stream",request[1]);assertEquals(0L,request[2]);assertEquals(66L,request[4])
        val user=request[3] as Map<*,*>
        assertEquals(mapOf(0 to 0L,1 to "",2 to "",3 to "pc_exe&7060000&official",4 to "",5 to 0L,6 to "",7 to ""),user)
    }
    @Test fun nativeWindowUsesRawServerWsTimePlusFiveMinutesWithoutEditingQuery() {
        // 0x6553f100 = 1,700,000,000; native deadline = 1,700,000,300,000 ms.
        val lease=HuyaPlaybackTokenCodec.decode(packet(),now)
        assertEquals(token,lease.antiCode);assertEquals(1_700_000_300_000L,lease.expiresAtMillis)
        assertEquals(1_700_000_270_000L,lease.refreshAtMillis)
        assertFalse(lease.toString().contains("fake-test-only"))
    }
    @Test fun earlierExplicitExpiryAcceptsTtlSecondsEpochSecondsAndEpochMillis() {
        for(expiry in listOf(120L,1_700_000_120L,1_700_000_120_000L)) {
            val lease=HuyaPlaybackTokenCodec.decode(packet(expiry=expiry),now)
            assertEquals(1_700_000_120_000L,lease.expiresAtMillis)
            assertEquals(1_700_000_090_000L,lease.refreshAtMillis)
        }
        assertEquals(1_700_000_300_000L,HuyaPlaybackTokenCodec.decode(packet(expiry=3600),now).expiresAtMillis)
        assertEquals(now,HuyaPlaybackTokenCodec.decode(packet(expiry=30),now).refreshAtMillis)
    }
    @Test fun expiredMalformedWrongClientAndServiceFailuresAreRejectedWithoutTokenLeak() {
        val bad=listOf(packet(token=""),packet(token=token.replace("huya_pc_exe","huya_live")),packet(token=token.replace("t=100","t=103")),packet(token=token.replace("6553f100","invalid")),packet(token=token+"&ctype=huya_pc_exe"),packet(token=token.replace("fake-test-only","")),packet(status=905),packet(expiry=-1))
        for(bytes in bad) {
            val error=assertThrows(IOException::class.java) {HuyaPlaybackTokenCodec.decode(bytes,now)}
            assertFalse(error.message.orEmpty().contains("fake-test-only"))
        }
        assertThrows(IOException::class.java) {HuyaPlaybackTokenCodec.decode(packet(),1_700_000_300_000L)}
    }
    @Test fun truncatedWrongLengthMissingFieldsAndOversizedBodiesAreRejected() {
        val bytes=packet()
        assertThrows(IOException::class.java) {HuyaPlaybackTokenCodec.decode(bytes.copyOf(bytes.size-1),now)}
        val corrupt=bytes.copyOf();ByteBuffer.wrap(corrupt).putInt(4)
        assertThrows(IOException::class.java) {HuyaPlaybackTokenCodec.decode(corrupt,now)}
        assertThrows(IOException::class.java) {HuyaPlaybackTokenCodec.decode(byteArrayOf(0,0,0,4),now)}
        assertThrows(IOException::class.java) {HuyaPlaybackTokenCodec.decode(ByteArray(1_048_577),now)}
        assertThrows(IllegalArgumentException::class.java) {HuyaPlaybackTokenCodec.encode("")}
    }
    @Test fun clientEncodesRequestAndDecodesResponseWithInjectedClockAndTransport() {
        val client=HuyaPlaybackTokenClient(transport={request ->
            assertTrue(request.size>4)
            packet(expiry=120)
        },clock={now})
        assertEquals(1_700_000_120_000L,client.fetch("test-stream").expiresAtMillis)
    }
}
