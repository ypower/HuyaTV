package io.github.huyatv.firetv.core

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.Base64

class HuyaAccountParserTest {
    @Test fun realQrCreationAndWaitingResponsesAreAccepted() {
        assertEquals("official-qr", HuyaAccountParser.qrId("""{"returnCode":0,"data":{"qrId":"official-qr"}}"""))
        val status = HuyaAccountParser.qrPoll("""{"returnCode":0,"data":{"stage":0}}""")
        assertEquals(0, status.stage)
        assertNull(status.account)
    }

    @Test fun aScannedCodeAloneDoesNotCreateAnAccount() {
        for (stage in listOf(1, 2, 3)) {
            assertNull(HuyaAccountParser.qrPoll("""{"returnCode":0,"data":{"stage":$stage}}""").account)
        }
    }

    @Test fun expiredAndUnknownQrStagesRemainExplicit() {
        assertTrue(HuyaAccountParser.qrPoll("""{"returnCode":0,"data":{"stage":5}}""").message.contains("过期"))
        assertTrue(HuyaAccountParser.qrPoll("""{"returnCode":0,"data":{"stage":42}}""").message.contains("42"))
    }

    @Test fun checkLoginRequiresTheServerLoginFlagAndUid() {
        assertNull(HuyaAccountParser.account("""probe({"isLogined":false,"uid":"123"});"""))
        assertNull(HuyaAccountParser.account("""{"isLogined":true,"uid":0}"""))
        val account=HuyaAccountParser.account("""probe({"isLogined":true,"uid":"123","userNick":"测试账号","userLogo":"https://img.huya.com/a.png"});""")!!
        assertEquals("123", account.uid)
        assertEquals("测试账号", account.nickname)
    }

    @Test fun qrCallbackUsesOnlyOfficialHostAndEscapesServerValues() {
        val url=HuyaAccountParser.callbackUrl("""{"returnCode":0,"data":{"stage":2,"loginTime":"123","sign":"a&next=https://invalid.example"}}""")!!
        assertTrue(url.startsWith("https://l.huya.com/udb_web/udbport2.php?"))
        assertTrue(url.contains("sign=a%26next%3Dhttps%3A%2F%2Finvalid.example"))
        assertNull(HuyaAccountParser.callbackUrl("""{"returnCode":0,"data":{"stage":0,"sign":"x","loginTime":"1"}}"""))
    }

    @Test fun aChallengeIsReportedInsteadOfBeingTreatedAsQrSuccess() {
        try {
            HuyaAccountParser.qrId("""{"returnCode":10030,"description":"验证","data":{"sessionData":"secret"}}""")
            fail("Expected official verification challenge to fail")
        } catch (error: IOException) {
            assertTrue(error.message!!.contains("验证"))
            assertFalse(error.message!!.contains("secret"))
        }
    }

    @Test fun followsRejectUnauthenticatedWupReplyRatherThanReturningAnEmptyList() {
        // WUP v3 response with the actual unauthenticated service return code 905.
        val bytes=byteArrayOf(0,0,0,24,0x10,3,0x7d,0,0,12,8,0,1,6,0,0x1d,0,0,3,1,3,0x89.toByte(),0x9c.toByte(),0xac.toByte())
        try {
            HuyaWupCodec.decodeFollowing(bytes)
            fail("Expected login error")
        } catch (error: IOException) {
            assertTrue(error.message!!.contains("905"))
        }
    }

    @Test fun followingRequestMatchesTheIndependentlyProbedOfficialProtocol() {
        val encoded=HuyaWupCodec.encodeFollowing(0,"","",0)
        assertEquals("0000006d10032c3c4001560a68757961757365727569661a67657455736572537562736372696265546f496e666f4c6973747d0000300800010604745265711d0000230a0a0c160026003610776562683526312e302e30266875796146005c660076000b1c0b813a98980ca80c",encoded.joinToString("") { "%02x".format(it.toInt() and 255) })
    }

    @Test fun followingResponsePreservesRoomIdentityUnicodeAndPaging() {
        // An independent fixture with the public website's JCE field definitions.
        val bytes=Base64.getDecoder().decode("AAAAYBADfQAAVggAAgYAHQAAAQwGBHRSc3AdAABCCgYAGQABCgB7EQHIJgbkuLvmkq02BHJvb21GBmF2YXRhclBkkAHGDOebtOaSreagh+mimNYFY292ZXILIAEwFEwL")
        val result=HuyaWupCodec.decodeFollowing(bytes)
        assertEquals(1,result.total)
        assertEquals(20,result.pageSize)
        assertEquals(0,result.pageIndex)
        assertEquals("100",result.items.single().roomId)
        assertEquals("主播",result.items.single().nickname)
        assertEquals("直播标题",result.items.single().title)
        assertTrue(result.items.single().live)
    }

    @Test fun truncatedFollowingResponseFailsWithoutPublishingPartialFavorites() {
        val bytes=HuyaWupCodec.encodeFollowing(1,"guid","",0)
        try { HuyaWupCodec.decodeFollowing(bytes.copyOf(bytes.size-1)); fail("Expected invalid packet error") }
        catch (error: IOException) { assertTrue(error.message!!.contains("长度")) }
    }
}
