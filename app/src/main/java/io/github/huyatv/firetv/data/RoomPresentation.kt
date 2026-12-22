package io.github.huyatv.firetv.data

import io.github.huyatv.firetv.core.HuyaParser
import java.net.URI

data class RoomPresentation(val id:String,val name:String,val title:String,val cover:String,val state:String) {
    companion object {
        fun parse(id:String,json:String):RoomPresentation {
            val data=HuyaParser.profileData(json)
            val live=data.get("liveData")?.takeIf { it.isJsonObject }?.asJsonObject
            val profile=data.get("profileInfo")?.takeIf { it.isJsonObject }?.asJsonObject
            val name=HuyaParser.text(profile,"nick").ifBlank { HuyaParser.text(live,"nick") }.ifBlank { id }
            val raw=HuyaParser.text(live,"screenshot")
            val cover=runCatching { HuyaParser.https(raw) }.getOrDefault("").takeIf {
                val host=runCatching { URI(it).host.orEmpty().lowercase() }.getOrDefault("")
                host=="msstatic.com" || host.endsWith(".msstatic.com") || host=="huya.com" || host.endsWith(".huya.com")
            }.orEmpty()
            return RoomPresentation(id,name,HuyaParser.text(live,"introduction").ifBlank { HuyaParser.text(live,"roomName") },cover,
                if(io.github.huyatv.firetv.core.RoomAvailability.requiresViewingPass(data))"付费直播"
                else when(HuyaParser.text(data,"liveStatus").uppercase()) { "ON","LIVE"->"直播中"; "REPLAY"->"轮播中";else->"未开播" })
        }
    }
}
