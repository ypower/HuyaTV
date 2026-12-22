package io.github.huyatv.firetv.core

enum class RoomUnavailableReason { OFFLINE, ACCESS_REQUIRED }
class RoomUnavailableException(val reason:RoomUnavailableReason,message:String):IllegalStateException(message)
