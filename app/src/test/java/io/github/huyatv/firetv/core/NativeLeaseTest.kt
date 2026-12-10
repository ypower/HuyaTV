package io.github.huyatv.firetv.core

import java.net.URLDecoder
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class NativeLeaseTest {
    private val now=1_700_000_000_000L
    private val uid=0x1234567812345678L
    private val anti="fm=cHJlZml4XyQwXyQxXyQyXyQz&ctype=huya_live&t=102&wsTime=6553f164&fs=test&extra=keep"
    private fun query(value:String)=value.substringAfter('?',value).split('&').associate { val part=it.split('=',limit=2); URLDecoder.decode(part[0],"UTF-8") to URLDecoder.decode(part.getOrElse(1){""},"UTF-8") }
    private fun md5(value:String)=MessageDigest.getInstance("MD5").digest(value.toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}
    @Test fun nativeSignaturePreservesUpperUidBitsAndIssuedTimeWithoutBrowserDefaults() {
        val signed=query(HuyaSigner.signNative(anti,"stream",uid,now))
        val rotated=0x1234567834567812L
        assertEquals(rotated.toString(),signed["u"])
        assertEquals("huya_pc_exe",signed["ctype"])
        assertEquals("100",signed["t"])
        assertEquals("6553f164",signed["wsTime"])
        assertEquals(md5("prefix_${rotated}_stream_${md5("${uid+now}|huya_pc_exe|100")}_6553f164"),signed["wsSecret"])
        assertEquals("keep",signed["extra"])
        for(key in listOf("fm","sdk_sid","sv")) assertFalse("Native signing must not emit $key",signed.containsKey(key))
    }
    @Test fun nativeSigningNeverInventsAnExtendedDeadline() {
        assertThrows(IllegalArgumentException::class.java) { HuyaSigner.signNative(anti.replace("&wsTime=6553f164",""),"stream",uid,now) }
        assertEquals("1",query(HuyaSigner.signNative(anti.replace("6553f164","1"),"stream",uid,now))["wsTime"])
    }
    @Test fun browserSigningAlsoRetainsUpperUidBitsWhileKeepingLegacyParameters() {
        val signed=query(HuyaSigner.sign(anti,"stream",uid,now))
        assertEquals(0x1234567834567812L.toString(),signed["u"])
        assertEquals("huya_live",signed["ctype"])
        assertTrue(signed.containsKey("fm"));assertTrue(signed.containsKey("sdk_sid"));assertTrue(signed.containsKey("sv"))
    }
    @Test fun parsedLiveVariantsRetainEachLinesPresenterUid() {
        val html="""var config={stream:{"data":[{"gameStreamInfoList":[{"lPresenterUid":1311768465173141112,"sCdnType":"AL","sStreamName":"abc","sFlvUrl":"http://flv.huya.com/live","sFlvAntiCode":"wsSecret=ok&wsTime=123"},{"lPresenterUid":42,"sCdnType":"TX","sStreamName":"def","sFlvUrl":"http://tx.huya.com/live","sFlvAntiCode":"wsSecret=ok&wsTime=123"}]}]}};"""
        val streams=HuyaParser.parseLiveStreams(html,"12",6000)
        assertEquals(listOf(1311768465173141112L,42L),streams.map { it.presenterUid })
    }
    @Test fun javaCallersKeepTheOriginalStreamConstructor() {
        val constructor=StreamVariant::class.java.getConstructor(String::class.java,String::class.java,String::class.java,Int::class.javaPrimitiveType,String::class.java,String::class.java,Int::class.javaPrimitiveType,Boolean::class.javaPrimitiveType,String::class.java)
        val source=constructor.newInstance("legacy","https://cdn/live.flv","720P",2_000_000,"AL","flv",720,true,"720")
        assertEquals(0L,source.presenterUid)
        assertEquals(0L,source.credentialExpiresAtMs)
        assertEquals(0L,source.credentialRefreshAtMs)
    }
    private fun native()=StreamVariant("low","https://flv.huya.com/live/room.flv?ctype=huya_pc_exe&t=100&wsTime=1&wsSecret=old","720P",2_000_000,"AL","flv",720,qualityId="720",credentialExpiresAtMs=now+299_000,credentialRefreshAtMs=now+240_000)
    @Test fun explicitCredentialRefreshDeadlineOverridesNativeRawIssueTime() {
        val source=native()
        assertFalse(HuyaSigner.needsRefresh(source,now))
        assertFalse(HuyaSigner.needsRefresh(source,now+239_999))
        assertTrue(HuyaSigner.needsRefresh(source,now+240_000))
        assertTrue(HuyaSigner.needsRefresh(source.copy(credentialRefreshAtMs=0),now))
    }
    @Test fun healthyNativeCredentialRenewalRetainsTheOpenConnection() {
        val old=native()
        val fresh=old.copy(url=old.url.replace("old","new").replace("wsTime=1","wsTime=2"),credentialExpiresAtMs=now+600_000,credentialRefreshAtMs=now+540_000)
        assertTrue(PlaybackLeasePolicy.isNativeFlv(old))
        assertTrue(PlaybackLeasePolicy.canRetainConnection(old,fresh))
        for(changed in listOf(fresh.copy(id="other"),fresh.copy(qualityId="1080"),fresh.copy(bitrate=3_000_000),fresh.copy(cdn="TX"),fresh.copy(protocol="hls"),fresh.copy(url=fresh.url.replace("room.flv","different.flv")),fresh.copy(url=fresh.url.replace("https:","http:")),fresh.copy(url=fresh.url.replace("flv.huya.com","other.huya.com")),fresh.copy(url=fresh.url.replace("huya_pc_exe","huya_live")),fresh.copy(url=fresh.url.replace("t=100","t=103")))) {
            assertFalse("Changed source must reconnect: $changed",PlaybackLeasePolicy.canRetainConnection(old,changed))
            assertFalse(PlaybackLeasePolicy.canRetainConnection(changed,fresh))
        }
    }
}
