package io.github.huyatv.desktop

import io.github.huyatv.firetv.core.AdaptivePolicy
import io.github.huyatv.firetv.core.ContentKind
import io.github.huyatv.firetv.data.*
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import java.util.concurrent.atomic.AtomicBoolean

fun main(args:Array<String>) {
    HuyaSession().use { session ->
        val repo=HuyaRepository(session::get); val room=repo.loadPlaybackRoom(args.firstOrNull() ?: "29385237")
        println("ROOM ${room.id} kind=${room.kind} title=${room.title} streams=${room.streams.size}")
        println("QUALITY ${room.streams.distinctBy { it.bitrate }.joinToString { "${it.label}:${it.bitrate}" }}")
        val videos=repo.loadVideos(room.id,1); println("REPLAYS ${videos.size}")
        if(videos.isNotEmpty()) { val video=repo.loadVideo(videos.first().id); println("FIRST_REPLAY ${video.id} streams=${video.streams.size}") }
    }
}

fun nativeProbe(id:String) {
    val native=VlcNative.configure(); println("NATIVE ${native.fileName}")
    HuyaSession().use { session ->
        val room=HuyaRepository(session::get).loadPlaybackRoom(id); val stream=AdaptivePolicy.chooseInitial(room.streams,0,if(room.kind==ContentKind.LIVE)"flv" else "hls")
        val factory=MediaPlayerFactory("--intf=dummy","--vout=dummy","--aout=dummy","--no-video-title-show","--quiet","--avcodec-hw=none")
        val media=factory.mediaPlayers().newMediaPlayer(); val error=AtomicBoolean()
        media.events().addMediaPlayerEventListener(object:MediaPlayerEventAdapter() { override fun error(mediaPlayer:MediaPlayer) { error.set(true) } })
        try {
            check(media.media().play(stream.url,":http-user-agent=${HuyaHttp.playbackUserAgent(stream)}",":http-referrer=https://www.huya.com/",":network-caching=2000",":http-reconnect")) { "Native player rejected media" }
            val start=System.currentTimeMillis(); var decoded=0; var audio=0; var time=0L
            while(System.currentTimeMillis()-start<35_000 && !error.get()) {
                Thread.sleep(250); val stats=media.media().info().statistics(); decoded=stats?.decodedVideo() ?: 0; audio=stats?.decodedAudio() ?: 0; time=media.status().time()
                if(decoded>=20 && time>1000) break
            }
            println("NATIVE_PLAYBACK kind=${room.kind} quality=${stream.label} protocol=${stream.protocol} decodedVideo=$decoded decodedAudio=$audio timeMs=$time error=${error.get()}")
            check(decoded>=20 && time>1000 && !error.get()) { "Native playback did not produce advancing decoded video" }
        } finally { media.release(); factory.release() }
    }
}
