package io.github.huyatv.firetv.core
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64

object HuyaSigner {
    private fun decode(s:String)=URLDecoder.decode(s,"UTF-8")
    private fun encode(s:String)=URLEncoder.encode(s,"UTF-8").replace("+","%20")
    private fun md5(s:String)=MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    fun sign(antiCode:String,streamName:String,uid:Long,nowMs:Long):String {
        val pairs=linkedMapOf<String,String>()
        antiCode.replace("&amp;","&").split('&').filter { it.isNotBlank() }.forEach {
            val p=it.split('=',limit=2); pairs[decode(p[0])]=decode(p.getOrElse(1){""})
        }
        val fm=pairs["fm"] ?: return antiCode.replace("&amp;","&")
        val template=String(Base64.getDecoder().decode(fm.replace(' ','+')),Charsets.UTF_8).substringBefore('_')
        val ctype=pairs["ctype"].orEmpty().ifBlank { "tars_mobile" }
        val t=pairs["t"]?.toIntOrNull() ?: 103
        val low=uid and 0xffffffffL
        val identity=if(t==103) uid else (uid and -0x100000000L) or (((low ushr 24) or (low shl 8)) and 0xffffffffL)
        val seq=(uid+nowMs).toString()
        val expiry=(nowMs/1000+21600).toString(16)
        pairs["wsSecret"]=md5("${template}_${identity}_${streamName}_${md5("$seq|$ctype|$t")}_$expiry")
        pairs["wsTime"]=expiry; pairs["seqid"]=seq; pairs["ctype"]=ctype; pairs["ver"]="1"; pairs["t"]=t.toString()
        if(t==103) { pairs["uid"]=uid.toString(); pairs["uuid"]=(nowMs and 0xffffffffL).toString() } else pairs["u"]=identity.toString()
        return pairs.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
    }
}
