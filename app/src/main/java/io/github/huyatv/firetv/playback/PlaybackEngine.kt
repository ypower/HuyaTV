package io.github.huyatv.firetv.playback

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.HuyaHttp
import java.util.Locale
import java.net.URI
import java.util.concurrent.atomic.AtomicReference

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackEngine(context:Context,private val onState:(Int)->Unit,private val onError:(PlaybackException)->Unit,private val onPlayIntent:(Boolean)->Unit,private val onSeek:(Long)->Unit) {
    private val app=context.applicationContext
    private val meter=DefaultBandwidthMeter.Builder(app).setInitialBitrateEstimate(1_500_000L).build()
    private val sourceFactory=OkHttpDataSource.Factory(HuyaHttp.mediaClient).setUserAgent(HuyaHttp.USER_AGENT).setTransferListener(meter)
    private data class Lease(val original:String,val renewed:String)
    private val lease=AtomicReference<Lease?>(null)
    private val renewingFactory=DataSource.Factory { object:DataSource {
        private val delegate=sourceFactory.createDataSource()
        override fun addTransferListener(listener:TransferListener)=delegate.addTransferListener(listener)
        override fun open(dataSpec:DataSpec):Long {
            val auth=lease.get()
            val url=if(auth==null) dataSpec.uri.toString() else AuthUrlRewriter.rewrite(dataSpec.uri.toString(),auth.original,auth.renewed)
            return delegate.open(dataSpec.buildUpon().setUri(Uri.parse(url)).build())
        }
        override fun read(buffer:ByteArray,offset:Int,length:Int)=delegate.read(buffer,offset,length)
        override fun getUri():Uri?=delegate.uri
        override fun getResponseHeaders():Map<String,List<String>> = delegate.responseHeaders
        override fun close()=delegate.close()
    } }
    private val lowRam=(app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).isLowRamDevice
    private val loadControl=DefaultLoadControl.Builder().setBufferDurationsMs(15_000,45_000,2_000,5_000)
        .setTargetBufferBytes((if(lowRam) 16 else 32)*1024*1024).setPrioritizeTimeOverSizeThresholds(false).build()
    private val selector=DefaultTrackSelector(app).apply {
        setParameters(buildUponParameters()
            .setMaxVideoSize(Int.MAX_VALUE,Int.MAX_VALUE)
            .setViewportSize(Int.MAX_VALUE,Int.MAX_VALUE,false)
            .setExceedRendererCapabilitiesIfNecessary(false))
    }
    val player:ExoPlayer=ExoPlayer.Builder(app,DefaultRenderersFactory(app).setEnableDecoderFallback(true))
        .setMediaSourceFactory(DefaultMediaSourceFactory(app).setDataSourceFactory(renewingFactory))
        .setBandwidthMeter(meter).setTrackSelector(selector).setLoadControl(loadControl)
        .setSeekBackIncrementMs(15_000).setSeekForwardIncrementMs(15_000).build()
    private var released=false
    private var live=false
    private var decoderName="等待解码器"
    private var droppedFrames=0
    init {
        player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),true)
        player.setHandleAudioBecomingNoisy(true)
        player.addAnalyticsListener(object:AnalyticsListener {
            override fun onVideoDecoderInitialized(eventTime:AnalyticsListener.EventTime,name:String,initializedTimestampMs:Long,initializationDurationMs:Long) { decoderName=name }
            override fun onDroppedVideoFrames(eventTime:AnalyticsListener.EventTime,count:Int,elapsedMs:Long) { droppedFrames+=count }
        })
        player.addListener(object:Player.Listener {
            override fun onPlaybackStateChanged(state:Int) {
                if(released) return
                onState(state)
            }
            override fun onPlayerError(error:PlaybackException) { if(!released) onError(error) }
            override fun onPlayWhenReadyChanged(playWhenReady:Boolean,reason:Int) { if(!released) onPlayIntent(playWhenReady) }
            override fun onPositionDiscontinuity(oldPosition:Player.PositionInfo,newPosition:Player.PositionInfo,reason:Int) {
                if(!released && (reason==Player.DISCONTINUITY_REASON_SEEK || reason==Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)) onSeek(newPosition.positionMs.coerceAtLeast(0))
            }
        })
    }
    fun open(room:RoomInfo,source:StreamVariant,positionMs:Long,playWhenReady:Boolean) {
        live=room.kind==ContentKind.LIVE
        lease.set(Lease(source.url,source.url))
        val referer=if(room.kind==ContentKind.VOD) "https://www.huya.com/video/play/${room.videoId}.html" else "https://www.huya.com/${room.id}"
        sourceFactory.setUserAgent(HuyaHttp.playbackUserAgent(source))
        sourceFactory.setDefaultRequestProperties(mapOf("Referer" to referer,"Origin" to "https://www.huya.com"))
        val item=MediaItem.Builder().setUri(source.url).setMediaId("${room.id}:${source.id}")
            .setMimeType(when(source.protocol) { "hls"->MimeTypes.APPLICATION_M3U8; "flv"->MimeTypes.VIDEO_FLV; else->MimeTypes.VIDEO_MP4 })
        // Keep a segment of headroom in short Huya HLS windows; gently recover delay after stalls.
        // Media3 clamps the target to the available live window. Recorded playback stays at 1x.
        if(live) item.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(6_000).setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1.03f).build())
        player.setPlaybackSpeed(1f)
        player.setMediaItem(item.build(),if(room.kind==ContentKind.LIVE) C.TIME_UNSET else positionMs.coerceAtLeast(0))
        player.prepare(); player.playWhenReady=playWhenReady
    }
    fun renew(source:StreamVariant):Boolean {
        val old=lease.get() ?: return false
        val original=URI(old.original); val fresh=URI(source.url)
        if(original.scheme!=fresh.scheme || original.rawAuthority!=fresh.rawAuthority || original.rawPath!=fresh.rawPath) return false
        lease.set(Lease(old.renewed,source.url)); return true
    }
    fun sample()=PlaybackSample(SystemClock.elapsedRealtime(),player.totalBufferedDuration.coerceAtLeast(0),meter.bitrateEstimate.coerceAtLeast(0),player.playbackState==Player.STATE_BUFFERING,live)
    fun stats(source:StreamVariant?,automatic:Boolean):String {
        val format=player.videoFormat
        val video=if(format==null) "等待视频格式" else "${format.width} × ${format.height}  ${format.sampleMimeType.orEmpty()}"
        val state=when(player.playbackState) { Player.STATE_BUFFERING->"缓冲中"; Player.STATE_READY->if(player.playWhenReady) "播放中" else "已暂停"; Player.STATE_ENDED->"已结束"; else->"准备中" }
        val liveDelay=if(live) { val offset=player.currentLiveOffset; "\n直播延迟 ${if(offset==C.TIME_UNSET) "未知" else "%.1f 秒".format(Locale.ROOT,offset.coerceAtLeast(0)/1000.0)} · 速度 ${"%.2f".format(Locale.ROOT,player.playbackParameters.speed)}x" } else ""
        return "$state · ${if(automatic) "自动" else "手动"} ${source?.label.orEmpty()}\n$video\n$decoderName · 丢帧 $droppedFrames\n缓冲 ${"%.1f".format(Locale.ROOT,player.totalBufferedDuration.coerceAtLeast(0)/1000.0)} 秒  ·  下载估计 ${"%.2f".format(Locale.ROOT,meter.bitrateEstimate/1_000_000.0)} Mbps\n线路 ${source?.cdn.orEmpty()} / ${source?.protocol.orEmpty()}\n播放位置 ${player.currentPosition.coerceAtLeast(0)/1000} 秒$liveDelay"
    }
    fun release() { released=true; player.release() }
}
