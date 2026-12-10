package io.github.huyatv.firetv.core

import com.google.common.io.BaseEncoding
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class SubscriptionCodecTest {
    @Test fun actualAnonymousServiceRefusalIsNeverReportedAsSuccess() {
        val bytes=BaseEncoding.base64().decode("AAAASBADLDxAAVYKaHV5YXVzZXJ1aWYMYWRkU3Vic2NyaWJlfQAAGwgAAgYAHQAAAwEDiQYEdFJzcB0AAAUKDBYAC4yYDKgM")
        val error=assertThrows(IOException::class.java) {HuyaWupCodec.decodeSubscription(bytes)}
        assertTrue(error.message.orEmpty().contains("905"))
    }
    @Test fun independentlyEncodedSuccessfulMutationReadsItsRelation() {
        val bytes=BaseEncoding.base64().decode("AAAAJhADfQAAHAgAAgYAHQAAAQwGBHRSc3AdAAAICgABFgJvaws=")
        assertEquals(1,HuyaWupCodec.decodeSubscription(bytes))
    }
    @Test fun requestsUseOfficialSubscribeMethodAndDistinctOperation() {
        val add=HuyaWupCodec.encodeSubscription(123,"g","",456,true)
        val remove=HuyaWupCodec.encodeSubscription(123,"g","",456,false)
        assertTrue(String(add,Charsets.ISO_8859_1).contains("addSubscribe"))
        assertTrue(String(remove,Charsets.ISO_8859_1).contains("delSubscribe"))
        assertFalse(add.contentEquals(remove))
    }
    @Test fun emptyOrMalformedMutationResponseCannotReportSuccess() {
        assertThrows(IOException::class.java) {HuyaWupCodec.decodeSubscription(byteArrayOf())}
        assertThrows(IOException::class.java) {HuyaWupCodec.decodeSubscription(byteArrayOf(0,0,0,4))}
    }
}
