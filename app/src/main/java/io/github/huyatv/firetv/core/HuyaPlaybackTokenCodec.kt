package io.github.huyatv.firetv.core

import java.io.IOException
import java.nio.ByteBuffer
import java.net.URLDecoder

data class HuyaPlaybackTokenLease(val antiCode:String,val expiresAtMillis:Long,val refreshAtMillis:Long) {
    override fun toString()="HuyaPlaybackTokenLease(antiCode=<redacted>, expiresAtMillis=$expiresAtMillis, refreshAtMillis=$refreshAtMillis)"
}

object HuyaPlaybackTokenCodec {
    const val NATIVE_MEDIA_USER_AGENT="HYSDK(Windows,30000002)_APP(pc_exe&7100004&official)_SDK(trans&2.40.0.6448)"
    const val MAX_RESPONSE_BYTES=1024*1024
    fun encode(streamName:String,requestId:Int=1):ByteArray {
        require(streamName.isNotBlank() && streamName.length<=512 && streamName.none {it.isWhitespace() || it in "/?&#"}) {"直播流名称无效"}
        val user=HuyaWupCodec.Writer().apply {number(0,0);string(1,"");string(2,"");string(3,"pc_exe&7060000&official");string(4,"");number(5,0);string(6,"");string(7,"")}.bytes()
        val request=HuyaWupCodec.Writer().apply {structure(0,HuyaWupCodec.Writer().apply {string(0,"");string(1,streamName);number(2,0);structure(3,user);number(4,66)}.bytes())}.bytes()
        val params=HuyaWupCodec.Writer().apply {byteMap(0,mapOf("tReq" to request))}.bytes()
        val body=HuyaWupCodec.Writer().apply {number(1,3);number(2,0);number(3,0);number(4,requestId.toLong());string(5,"liveui");string(6,"getCdnTokenInfoEx");binary(7,params);number(8,6000);emptyMap(9);emptyMap(10)}.bytes()
        return ByteBuffer.allocate(body.size+4).putInt(body.size+4).put(body).array()
    }
    fun decode(bytes:ByteArray,nowMillis:Long=System.currentTimeMillis()):HuyaPlaybackTokenLease {
        try {
            if(bytes.size !in 5..MAX_RESPONSE_BYTES || ByteBuffer.wrap(bytes).int!=bytes.size) invalid()
            val envelope=HuyaWupCodec.Reader(bytes.copyOfRange(4,bytes.size)).fields()
            if(envelope[1]!=3L) invalid()
            val params=HuyaWupCodec.Reader(envelope[7] as? ByteArray ?: invalid()).fields()[0] as? Map<*,*> ?: invalid()
            if(params.containsKey("")) {
                val status=HuyaWupCodec.Reader(params[""] as? ByteArray ?: invalid()).fields()[0] as? Long ?: invalid()
                if(status!=0L) throw IOException("虎牙播放令牌服务返回错误（$status）")
            }
            val response=params["tRsp"] as? ByteArray ?: invalid()
            if(response.firstOrNull()!=0x0a.toByte() || response.lastOrNull()!=0x0b.toByte()) invalid()
            val fields=HuyaWupCodec.Reader(response).fields()[0] as? Map<*,*> ?: invalid()
            val token=fields[0] as? String ?: invalid()
            val expire=fields[1] as? Long ?: invalid()
            if(token.isBlank() || token.any {it.isWhitespace() || it=='#'} || expire<0) invalid()
            val query=linkedMapOf<String,String>()
            token.split('&').forEach {part ->
                val pair=part.split('=',limit=2)
                if(pair.size!=2 || pair[0].isBlank()) invalid()
                val key=URLDecoder.decode(pair[0],"UTF-8")
                if(query.put(key,URLDecoder.decode(pair[1],"UTF-8"))!=null) invalid()
            }
            if(query["ctype"]!="huya_pc_exe" || query["wsSecret"].isNullOrBlank() || (query["t"] ?: "100")!="100") invalid()
            val rawTime=query["wsTime"]?.takeIf {it.matches(Regex("[0-9a-fA-F]{1,16}"))}?.toLongOrNull(16) ?: invalid()
            val nativeDeadline=Math.multiplyExact(Math.addExact(rawTime,300),1000)
            val explicitDeadline=when {
                expire==0L -> nativeDeadline
                expire>=1_000_000_000_000L -> expire
                expire>=1_000_000_000L -> Math.multiplyExact(expire,1000)
                else -> Math.addExact(nowMillis,Math.multiplyExact(expire,1000))
            }
            val expires=minOf(nativeDeadline,explicitDeadline)
            if(expires<=nowMillis) throw IOException("虎牙播放令牌已过期")
            return HuyaPlaybackTokenLease(token,expires,maxOf(nowMillis,expires-30_000))
        } catch(error:IOException) {throw error}
        catch(_:RuntimeException) {invalid()}
    }
    private fun invalid():Nothing=throw IOException("虎牙播放令牌响应无效")
}
