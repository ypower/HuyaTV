package io.github.huyatv.firetv.core
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import com.google.common.io.BaseEncoding
import java.net.URI

object HuyaSigner {
    fun signNative(antiCode:String,streamName:String,presenterUid:Long,nowMs:Long)=signInternal(antiCode,streamName,presenterUid,nowMs,true)
    fun needsRefresh(source:StreamVariant,nowMs:Long)=if(source.credentialRefreshAtMs>0) nowMs>=source.credentialRefreshAtMs else needsRefresh(source.url,nowMs)
    fun needsRefresh(url:String,nowMs:Long):Boolean = runCatching {
        val value=URI(url).rawQuery.orEmpty().split('&').map { it.split('=',limit=2) }.firstOrNull { it.firstOrNull()=="wsTime" }?.getOrNull(1)
        val seconds=value?.toLongOrNull(16) ?: return@runCatching false
        seconds in 1..Long.MAX_VALUE/1000 && seconds*1000-nowMs<30_000
    }.getOrDefault(false)
    private fun decode(s:String)=URLDecoder.decode(s,"UTF-8")
    private fun encode(s:String)=URLEncoder.encode(s,"UTF-8").replace("+","%20")
    private fun md5(s:String)=MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    fun sign(antiCode:String,streamName:String,uid:Long,nowMs:Long)=signInternal(antiCode,streamName,uid,nowMs,false)
    private fun signInternal(antiCode:String,streamName:String,uid:Long,nowMs:Long,native:Boolean):String {
        val pairs=linkedMapOf<String,String>()
        antiCode.replace("&amp;","&").split('&').filter { it.isNotBlank() }.forEach {
            val p=it.split('=',limit=2); pairs[decode(p[0])]=decode(p.getOrElse(1){""})
        }
        val fm=pairs["fm"] ?: if(native) throw IllegalArgumentException("Native signature template is missing") else return antiCode.replace("&amp;","&")
        val template=String(BaseEncoding.base64().decode(fm.replace(' ','+')),Charsets.UTF_8).substringBefore('_')
        val ctype=if(native) "huya_pc_exe" else pairs["ctype"].orEmpty().ifBlank { "huya_live" }
        val t=if(native) 100 else pairs["t"]?.toIntOrNull() ?: if(ctype=="tars_mobile") 103 else 100
        val low=uid and 0xffffffffL
        val identity=if(t==103) uid else (uid and -0x100000000L) or (((low ushr 24) or (low shl 8)) and 0xffffffffL)
        val seq=(uid+nowMs).toString()
        val issuedTime=pairs["wsTime"].orEmpty()
        require(!native || issuedTime.isNotBlank()) { "Native signature issue time is missing" }
        val expiry=issuedTime.ifBlank { (nowMs/1000+21600).toString(16) }
        pairs["wsSecret"]=md5("${template}_${identity}_${streamName}_${md5("$seq|$ctype|$t")}_$expiry")
        pairs["wsTime"]=expiry; pairs["seqid"]=seq; pairs["ctype"]=ctype; pairs["ver"]="1"; pairs["t"]=t.toString()
        if(native) pairs.remove("fm") else { pairs["sdk_sid"]=nowMs.toString(); pairs.putIfAbsent("sv","2401090219") }
        pairs.putIfAbsent("codec","264")
        if(t==103) { pairs.remove("u"); pairs["uid"]=uid.toString(); pairs["uuid"]=(nowMs and 0xffffffffL).toString() }
        else { pairs.remove("uid"); pairs.remove("uuid"); pairs["u"]=identity.toString() }
        return pairs.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
    }
}
