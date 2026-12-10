package io.github.huyatv.firetv.core

import java.io.IOException

data class DanmakuRoom(val id:String,val uid:Long,val channel:Long,val subChannel:Long)
data class DanmakuMessage(val text:String,val id:String="")

/** Anonymous receive-only frames, following the website's WSUserInfo and MessageNotice schema. */
object HuyaDanmakuProtocol {
    fun room(id:String,html:String):DanmakuRoom {
        val data=HuyaParser.literals(html,"TT_ROOM_DATA").firstOrNull {it.isJsonObject}?.asJsonObject
            ?: throw IOException("未找到该房间的弹幕频道")
        fun positive(key:String)=HuyaParser.text(data,key).toLongOrNull()?.takeIf {it>0}
        return DanmakuRoom(Inputs.room(id),positive("id") ?: throw IOException("弹幕主播信息缺失"),
            positive("channel") ?: positive("liveChannel") ?: throw IOException("弹幕频道信息缺失"),
            positive("sid") ?: throw IOException("弹幕子频道信息缺失"))
    }
    private fun command(type:Long,payload:ByteArray=byteArrayOf())=HuyaWupCodec.Writer().apply {
        number(0,type);binary(1,payload);number(2,0);string(3,"");number(4,0);number(5,0);string(6,"")
    }.bytes()
    fun register(room:DanmakuRoom,guid:String):ByteArray = command(1,HuyaWupCodec.Writer().apply {
        number(0,0);number(1,1);string(2,guid);string(3,"");number(4,room.channel);number(5,room.subChannel)
        number(6,0);number(7,0);string(8,"");string(9,"webh5&1.0.0&huya")
    }.bytes())
    fun groups(room:DanmakuRoom)=command(16,HuyaWupCodec.Writer().apply {strings(0,listOf("live:${room.uid}","chat:${room.uid}"));string(1,"")}.bytes())
    fun heartbeat()=command(20)
    fun registrationCode(bytes:ByteArray):Int? = runCatching {
        val envelope=HuyaWupCodec.Reader(bytes).fields()
        if(envelope[0]!=2L)return null
        val body=envelope[1] as? ByteArray ?: return -1
        ((HuyaWupCodec.Reader(body).fields()[0] as? Long) ?: -1).toInt()
    }.getOrNull()
    fun messages(bytes:ByteArray):List<DanmakuMessage> {
        if(bytes.size>1_048_576)return emptyList()
        return runCatching {
            val envelope=HuyaWupCodec.Reader(bytes).fields()
            if((envelope[4] as? Long ?: 0)!=0L)return emptyList()
            val payload=envelope[1] as? ByteArray ?: return emptyList()
            val push=HuyaWupCodec.Reader(payload).fields()
            when(envelope[0]) {
                7L->if(push[1]==1400L)listOfNotNull(message(push[2],push[5]))else emptyList()
                22L->(push[1] as? List<*>).orEmpty().take(100).mapNotNull {item->
                    val row=item as? Map<*,*> ?: return@mapNotNull null
                    if(row[0]==1400L)message(row[1],row[2])else null
                }
                else->emptyList()
            }
        }.getOrDefault(emptyList())
    }
    private fun message(raw:Any?,id:Any?):DanmakuMessage? {
        val bytes=raw as? ByteArray ?: return null
        val text=(HuyaWupCodec.Reader(bytes).fields()[3] as? String)?.let(BulletLayout::clean).orEmpty()
        return text.takeIf {it.isNotBlank()}?.let {DanmakuMessage(it,(id as? Long)?.takeIf {it!=0L}?.toString().orEmpty())}
    }
}
