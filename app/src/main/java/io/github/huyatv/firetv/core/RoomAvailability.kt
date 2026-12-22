package io.github.huyatv.firetv.core

import com.google.gson.JsonElement
import com.google.gson.JsonObject

enum class RoomUnavailableReason { OFFLINE, ACCESS_REQUIRED }
class RoomUnavailableException(val reason:RoomUnavailableReason,message:String):IllegalStateException(message)

object RoomAvailability {
    private fun objectValue(value:JsonElement?):JsonObject?=HuyaParser.unwrap(value)?.takeIf {it.isJsonObject}?.asJsonObject
    private fun flag(owner:JsonObject?,key:String):Boolean?=when(HuyaParser.text(owner,key).trim().lowercase()) {
        "1","true"->true
        "0","false"->false
        else->null
    }
    fun requiresViewingPass(data:JsonObject):Boolean {
        val live=objectValue(data["liveData"])
        // Prefer the profile's decision; retain legacy nested fields as fallbacks.
        val paid=flag(data,"isRoomPay") ?: flag(live,"isRoomPay")
            ?: flag(objectValue(data["roomPay"]),"isRoomPay")
            ?: flag(objectValue(live?.get("roomPay")),"isRoomPay") ?: false
        if(!paid)return false
        val visible=HuyaParser.text(data,"liveStatus").uppercase()
        val actual=HuyaParser.text(data,"realLiveStatus").uppercase()
        return !(visible=="OFF" && actual=="OFF")
    }
}
