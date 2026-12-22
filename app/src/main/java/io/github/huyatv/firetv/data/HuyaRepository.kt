package io.github.huyatv.firetv.data
import io.github.huyatv.firetv.core.*

class HuyaRepository(private val fetchText:(String)->String,private val playbackToken:(String)->HuyaPlaybackTokenLease) {
    constructor(fetchText:(String)->String):this(fetchText,HuyaPlaybackTokenClient()::fetch)
    fun checkRoomAvailable(input:String):RoomInfo {
        val id=Inputs.room(input)
        return HuyaParser.parseProfile(id,profile(id))
    }
    fun loadPlaybackRoom(input:String):RoomInfo {
        val room=loadRoom(input)
        if(room.kind!=ContentKind.LIVE) return room
        val leases=mutableMapOf<String,Result<HuyaPlaybackTokenLease>>()
        fun checkActive() { if(Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException("请求已取消") }
        val streams=room.streams.map { source ->
            checkActive()
            if(source.protocol!="flv") return@map source
            val uri=java.net.URI(source.url)
            val stream=uri.path.substringAfterLast('/').removeSuffix(".flv")
            val lease=leases.getOrPut(stream) { runCatching { playbackToken(stream) } }
            checkActive()
            lease.fold(onSuccess={ token ->
                runCatching {
                    check(token.expiresAtMillis>System.currentTimeMillis()) { "播放凭据已过期" }
                    val uid=source.presenterUid.takeIf {it>0} ?: room.uid.toLongOrNull()?.takeIf {it>0} ?: viewerUid.toLong()
                    val signed=HuyaSigner.signNative(token.antiCode,stream,uid,System.currentTimeMillis())
                        .split('&').filterNot {it.substringBefore('=') in setOf("ratio","codec")}.toMutableList()
                    val original=uri.rawQuery.orEmpty().split('&').associate {it.substringBefore('=') to it.substringAfter('=',"")}
                    original["ratio"]?.takeIf {it.toLongOrNull()?.let {n->n>0}==true}?.let {signed.add("ratio=$it")}
                    signed.add("codec=${original["codec"] ?: "264"}")
                    source.copy(url=source.url.substringBefore('?')+"?"+signed.joinToString("&"),credentialExpiresAtMs=token.expiresAtMillis,credentialRefreshAtMs=token.refreshAtMillis)
                }.getOrDefault(source)
            },onFailure={ source })
        }
        return room.copy(streams=streams)
    }
    // Anonymous viewer identity; the broadcaster's account ID is not a viewer ID.
    private val viewerUid=(10_000_000L+kotlin.random.Random.nextInt(90_000_000)).toString()
    private fun profile(id:String)=fetchText("https://mp.huya.com/cache.php?m=Live&do=profileRoom&roomid=$id")
    fun loadRoom(input:String):RoomInfo {
        val id=Inputs.room(input)
        val room=HuyaParser.parseProfile(id,profile(id))
        if(room.kind==ContentKind.LOOP) {
            val variants=if(room.videoId.isNotBlank()) runCatching { loadVideo(room.videoId).streams }.getOrDefault(room.streams) else room.streams
            check(variants.isNotEmpty()) { "该轮播暂时没有可用视频" }
            return room.copy(streams=(variants+room.streams).distinctBy { it.url to QualityOptions.key(it) })
        }
        var streams=HuyaParser.parseLiveStreams(fetchText("https://www.huya.com/$id"),viewerUid,room.originalBitrateKbps)
        if(streams.isEmpty()) streams=HuyaParser.parseLiveStreams(fetchText("https://m.huya.com/$id"),viewerUid,room.originalBitrateKbps)
        check(streams.isNotEmpty()) { "未找到可公开播放的直播源，请稍后重试" }
        return room.copy(streams=streams)
    }
    fun loadVideo(input:String):RoomInfo {
        val id=Inputs.videoId(input)
        val html=fetchText("https://www.huya.com/video/play/$id.html")
        val title=Regex("<title>([^<]+)</title>",RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.substringBefore("-虎牙").orEmpty().ifBlank { "虎牙回放 $id" }
        return RoomInfo(id,title,"历史回放","",ContentKind.VOD,streams=HuyaParser.parseVideo(html),videoId=id)
    }
    fun loadVideos(roomId:String,page:Int):List<VideoInfo> {
        require(page in 1..50) { "无效的回放页码" }
        val id=Inputs.room(roomId)
        val data=HuyaParser.profileData(profile(id))
        val uid=HuyaParser.text(data.getAsJsonObject("profileInfo"),"uid").ifBlank { HuyaParser.text(data.getAsJsonObject("liveData"),"uid") }
        check(uid.matches(Regex("[0-9]+"))) { "无法取得该主播的回放信息" }
        return HuyaParser.parseVideos(fetchText("https://www.huya.com/video/u/$uid?tabName=live&pageIndex=$page"))
    }
}
