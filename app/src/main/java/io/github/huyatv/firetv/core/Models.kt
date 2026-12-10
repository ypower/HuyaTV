package io.github.huyatv.firetv.core

enum class ContentKind { LIVE, LOOP, VOD }
data class StreamVariant @JvmOverloads constructor(val id:String,val url:String,val label:String,val bitrate:Int=0,val cdn:String="",val protocol:String="hls",val height:Int=0,val knownBitrate:Boolean=true,val qualityId:String="",val presenterUid:Long=0,val credentialExpiresAtMs:Long=0,val credentialRefreshAtMs:Long=0)
data class RoomInfo(val id:String,val title:String,val nickname:String,val uid:String,val kind:ContentKind,val initialPositionMs:Long=0,val streams:List<StreamVariant> = emptyList(),val videoId:String="",val originalBitrateKbps:Int=0)
data class VideoInfo(val id:String,val title:String,val cover:String="",val date:String="")
data class PlaybackSample(val nowMs:Long,val bufferedMs:Long,val bandwidthBps:Long,val buffering:Boolean,val isLive:Boolean=false)
