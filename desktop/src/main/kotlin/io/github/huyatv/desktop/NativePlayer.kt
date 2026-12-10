package io.github.huyatv.desktop

import com.sun.jna.NativeLibrary
import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.HuyaHttp
import io.github.huyatv.firetv.data.HuyaRepository
import java.awt.*
import java.awt.event.*
import java.nio.file.*
import java.util.concurrent.ExecutorService
import javax.swing.*
import javax.swing.border.EmptyBorder
import uk.co.caprica.vlcj.binding.support.runtime.RuntimeUtil
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.component.EmbeddedMediaPlayerComponent

object VlcNative {
    fun configure():Path {
        val app=System.getProperty("jpackage.app-path")?.let { Paths.get(it).parent }
        val paths=listOfNotNull(System.getProperty("huyatv.native.path")?.let { Paths.get(it) },System.getenv("HUYATV_VLC_PATH")?.let { Paths.get(it) },app?.resolve("vlc"),Paths.get("vlc"),Paths.get("../../huya-desktop-deps/vlc-3.0.23"),Paths.get("C:/Program Files/VideoLAN/VLC"))
        val path=paths.firstOrNull { Files.isRegularFile(it.resolve("libvlc.dll")) }?.toAbsolutePath()
            ?: error("未找到 VLC x64。请保持便携包中的 vlc 文件夹完整，或设置 HUYATV_VLC_PATH。")
        NativeLibrary.addSearchPath(RuntimeUtil.getLibVlcLibraryName(),path.toString())
        NativeLibrary.addSearchPath("libvlccore",path.toString())
        System.setProperty("jna.library.path",path.toString())
        return path
    }
}

class NativePlayer(private val frame:JFrame,private var room:RoomInfo,private val repository:HuyaRepository,private val executor:ExecutorService,private val back:()->Unit,private val favorite:()->Unit,private val replays:()->Unit):JPanel(BorderLayout()) {
    private val component:EmbeddedMediaPlayerComponent
    private val top=Theme.panel(BorderLayout(20,0),Theme.surface)
    private val controls=Theme.panel(BorderLayout(0,8),Theme.surface)
    private val message=Theme.label("正在打开播放源…",13,Theme.muted)
    private val timing=Theme.label("00:00",13,Theme.muted)
    private val pause=Theme.button("暂停") { togglePause() }
    private val quality=Theme.button("自动清晰度") { qualityMenu() }
    private val line=Theme.button("线路") { lineMenu() }
    private val fullscreenButton=Theme.button("全屏 F11") { toggleFullscreen() }
    private val seek=JSlider(0,1000,0)
    private val coordinator=PlaybackCoordinator()
    private var current=AdaptivePolicy.chooseInitial(room.streams,0)
    private var automatic=true; private var failed=mutableSetOf<String>(); private var recovering=false; private var terminalError=false
    private var pendingPosition=room.initialPositionMs; private var opened=0L; private var lastInteraction=System.currentTimeMillis()
    private var lastControlDebug=0L
    private val seekBinding=SeekBinding(seek) { value,adjusting ->
        interact()
        if(!adjusting && room.kind!=ContentKind.LIVE) {
            val length=component.mediaPlayer().status().length(); if(length>0) { coordinator.intentionalSeek(now()); component.mediaPlayer().controls().setTime(length*value/1000) }
        }
    }
    @Volatile private var closed=false
    var fullscreen=false; private set
    private val timer=Timer(350) { tick() }
    init {
        VlcNative.configure()
        background=Color.BLACK
        component=EmbeddedMediaPlayerComponent("--no-video-title-show","--no-snapshot-preview","--quiet","--avcodec-hw=any")
        component.videoSurfaceComponent().background=Color.BLACK
        component.mediaPlayer().input().enableMouseInputHandling(false); component.mediaPlayer().input().enableKeyInputHandling(false)
        top.border=EmptyBorder(14,22,14,22)
        top.add(Theme.button("← 返回") { back() },BorderLayout.WEST)
        top.add(Theme.panel(GridLayout(2,1,0,4),Theme.surface).apply { add(Theme.label(room.title.take(90),19,Theme.text,true)); add(Theme.label("${room.nickname}  ·  ${when(room.kind) { ContentKind.LIVE -> "直播"; ContentKind.LOOP -> "轮播"; ContentKind.VOD -> "历史回放" }}",13,Theme.muted)) },BorderLayout.CENTER)
        val actions=Theme.row(); actions.background=Theme.surface
        if(room.kind!=ContentKind.VOD) { actions.add(Theme.button("＋ 收藏",false,favorite)); actions.add(Theme.button("历史回放",false,replays)) }
        top.add(actions,BorderLayout.EAST); add(top,BorderLayout.NORTH); add(component,BorderLayout.CENTER)
        controls.border=EmptyBorder(10,22,16,22)
        seek.background=Theme.surface; seek.foreground=Theme.accent; seek.isOpaque=false; seek.toolTipText="拖动定位回放"; seek.isVisible=room.kind!=ContentKind.LIVE
        controls.add(seek,BorderLayout.NORTH)
        val buttons=Theme.row(10); buttons.background=Theme.surface
        buttons.add(pause); buttons.add(quality); buttons.add(line)
        buttons.add(Theme.button("重新连接") { failed.clear(); coordinator.resetRecovery(); refreshSource(false) })
        buttons.add(Theme.button("静音 M") { component.mediaPlayer().audio().mute(); interact() })
        val volume=JSlider(0,100,80).apply { preferredSize=Dimension(95,35); background=Theme.surface; foreground=Theme.accent; toolTipText="音量"; addChangeListener { component.mediaPlayer().audio().setVolume(value); interact() } }
        buttons.add(volume); buttons.add(fullscreenButton)
        controls.add(buttons,BorderLayout.CENTER)
        controls.add(Theme.panel(BorderLayout(),Theme.surface).apply { add(message,BorderLayout.CENTER); add(timing,BorderLayout.EAST) },BorderLayout.SOUTH)
        add(controls,BorderLayout.SOUTH)
        VideoPointerBinding(component.videoSurfaceComponent()) { interact() }
        component.videoSurfaceComponent().addMouseListener(object:MouseAdapter() { override fun mouseClicked(e:MouseEvent) { interact(); if(e.clickCount==2) toggleFullscreen() } })
        component.videoSurfaceComponent().addKeyListener(object:KeyAdapter() { override fun keyPressed(e:KeyEvent) { if(e.keyCode==KeyEvent.VK_M) component.mediaPlayer().audio().mute() } })
        component.mediaPlayer().events().addMediaPlayerEventListener(object:MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer:MediaPlayer)=onUi {
                recovering=false; coordinator.phaseChanged(PlaybackPhase.READY,now())
                if(pendingPosition>0 && room.kind!=ContentKind.LIVE) { mediaPlayer.controls().setTime(pendingPosition); pendingPosition=0 }
                if(!coordinator.playWhenReady) mediaPlayer.controls().setPause(true)
                pause.text=if(coordinator.playWhenReady) "暂停" else "播放"
                message("正在播放 · ${if(automatic) "自动" else "手动"} · ${current.label} · ${current.cdn}")
            }
            override fun buffering(mediaPlayer:MediaPlayer,newCache:Float)=onUi {
                if(newCache<100f) { coordinator.phaseChanged(PlaybackPhase.BUFFERING,now()); message("正在缓冲 ${newCache.toInt()}% · ${current.label}") }
                else coordinator.phaseChanged(PlaybackPhase.READY,now())
            }
            override fun paused(mediaPlayer:MediaPlayer)=onUi { pause.text="播放"; message("已暂停"); interact() }
            override fun error(mediaPlayer:MediaPlayer)=onUi { recover("播放源连接失败") }
            override fun finished(mediaPlayer:MediaPlayer)=onUi {
                if(coordinator.afterEnd(room.kind)==EndAction.FINISHED) { message("回放已结束"); coordinator.playIntentChanged(false,now()); pause.text="重新播放"; interact() }
                else refreshSource(true)
            }
        })
        component.mediaPlayer().audio().setVolume(80)
    }
    fun start() { open(current,room.initialPositionMs); timer.start() }
    fun message(text:String) { message.text=text; message.foreground=Theme.muted }
    private fun now()=System.currentTimeMillis()
    private fun onUi(action:()->Unit) { SwingUtilities.invokeLater { if(!closed) action() } }
    private fun interact() {
        lastInteraction=now()
        if(!controls.isVisible || !top.isVisible) { controls.isVisible=true; top.isVisible=true; revalidate(); repaint() }
        component.videoSurfaceComponent().cursor=Cursor.getDefaultCursor()
    }
    private fun open(stream:StreamVariant,position:Long) {
        current=stream; terminalError=false; pendingPosition=if(room.kind==ContentKind.LIVE) 0 else position; opened=now(); coordinator.sourceOpened(opened)
        quality.text=if(automatic) "自动 · ${stream.label.substringBefore(" ·")}" else stream.label.substringBefore(" ·")
        line.text="线路 ${stream.cdn.ifBlank { "默认" }}"; message("正在连接 ${stream.cdn} · ${stream.label}…"); interact()
        val opts=listOf(":http-user-agent=${HuyaHttp.USER_AGENT}",":http-referrer=https://www.huya.com/",":network-caching=2500",":live-caching=2500",":http-reconnect")
        component.mediaPlayer().media().play(stream.url,*opts.toTypedArray())
    }
    private fun togglePause() {
        val wantsPlay=!coordinator.playWhenReady; coordinator.playIntentChanged(wantsPlay,now())
        if(wantsPlay && component.mediaPlayer().status().length()>0 && component.mediaPlayer().status().time()>=component.mediaPlayer().status().length()-500) open(current,0)
        else component.mediaPlayer().controls().setPause(!wantsPlay)
        pause.text=if(wantsPlay) "暂停" else "播放"; interact()
    }
    private fun qualityMenu() {
        interact(); val menu=JPopupMenu()
        menu.add(JCheckBoxMenuItem("自动 · 优先流畅",automatic).apply { addActionListener { automatic=true; val chosen=AdaptivePolicy.chooseInitial(room.streams,0); open(chosen,position()) } })
        room.streams.sortedByDescending { it.bitrate }.distinctBy { it.bitrate }.forEach { option ->
            menu.add(JCheckBoxMenuItem(option.label,!automatic && option.bitrate==current.bitrate).apply { addActionListener {
                automatic=false; failed.clear(); val chosen=room.streams.filter { it.bitrate==option.bitrate }.sortedWith(compareBy<StreamVariant> { if(it.cdn==current.cdn) 0 else 1 }.thenBy { if(it.protocol=="hls") 0 else 1 }).first(); open(chosen,position())
            } })
        }
        menu.show(quality,0,-menu.preferredSize.height)
    }
    private fun lineMenu() {
        interact(); val menu=JPopupMenu()
        room.streams.filter { it.bitrate==current.bitrate }.map { it.cdn }.distinct().forEach { cdn ->
            menu.add(JCheckBoxMenuItem(cdn.ifBlank { "默认线路" },cdn==current.cdn).apply { addActionListener { DesktopPlaybackOptions.chooseLine(room.streams,current,cdn)?.let { failed.clear(); open(it,position()) } } })
        }
        menu.show(line,0,-menu.preferredSize.height)
    }
    private fun position()=component.mediaPlayer().status().time().coerceAtLeast(0)
    private fun recover(reason:String) {
        if(recovering || !coordinator.playWhenReady) return
        failed.add(current.id)
        if(!coordinator.beginRecovery()) { terminalError=true; message("连接失败次数过多，请点击重新连接"); message.foreground=Theme.error; interact(); return }
        val target=RecoveryPolicy.next(room.streams,current,failed,automatic,room.kind,position(),coordinator.playWhenReady)
        if(target!=null) { message("$reason · 正在切换线路"); open(target.stream,target.positionMs) }
        else if(coordinator.allowAuthRefresh(current.id)) refreshSource(false)
        else { terminalError=true; message("$reason · 暂无可用线路，请重新连接或切换清晰度"); message.foreground=Theme.error; interact() }
    }
    private fun refreshSource(contentChanged:Boolean) {
        if(recovering) return
        recovering=true; val previous=position(); message("正在刷新播放地址…")
        executor.submit {
            runCatching { if(room.kind==ContentKind.VOD) repository.loadVideo(room.videoId.ifBlank { room.id }) else repository.loadRoom(room.id) }.fold(onSuccess={ updated -> onUi {
                recovering=false; val chosen=RecoveryPolicy.refreshed(updated.streams,current,automatic,0,contentChanged)
                if(chosen==null) { terminalError=true; message("当前清晰度暂时不可用，请选择其他清晰度"); interact() } else { room=updated; failed.clear(); open(chosen,if(contentChanged) updated.initialPositionMs else previous) }
            } },onFailure={ e -> onUi { recovering=false; terminalError=true; message("${e.message} · 点击重新连接重试"); message.foreground=Theme.error; interact() } })
        }
    }
    private fun tick() {
        if(closed) return
        val media=component.mediaPlayer(); val time=media.status().time().coerceAtLeast(0); val length=media.status().length()
        timing.text=if(room.kind==ContentKind.LIVE) "直播 · ${formatTime(time)}" else "${formatTime(time)} / ${formatTime(length)}"
        if(!seek.valueIsAdjusting && length>0) seekBinding.update((time*1000/length).toInt().coerceIn(0,1000))
        val since=coordinator.bufferingSince
        if(!recovering && coordinator.playWhenReady && since!=null && now()-since>20_000 && now()-opened>20_000) recover("缓冲超时")
        val menuOpen=MenuSelectionManager.defaultManager().selectedPath.isNotEmpty()
        // libVLC can report BUFFERING between HLS segments while video continues.
        // The explicit pause intent determines whether controls should stay visible.
        val visible=ControlVisibility.visible(fullscreen,coordinator.playWhenReady && !terminalError,menuOpen,now(),lastInteraction)
        if(java.lang.Boolean.getBoolean("huyatv.debugControls") && now()-lastControlDebug>=1000) {
            lastControlDebug=now()
            System.err.println("HUYA_CONTROLS fullscreen=$fullscreen wantsPlay=${coordinator.playWhenReady} nativePlaying=${media.status().isPlaying} menu=$menuOpen idleMs=${now()-lastInteraction} visible=$visible positionMs=$time")
        }
        if(controls.isVisible!=visible) { controls.isVisible=visible; top.isVisible=visible; revalidate(); repaint() }
    }
    fun toggleFullscreen() {
        fullscreen=!fullscreen; frame.graphicsConfiguration.device.fullScreenWindow=if(fullscreen) frame else null
        fullscreenButton.text=if(fullscreen) "退出全屏 F11" else "全屏 F11"; interact()
    }
    fun key(code:Int) { when(code) { KeyEvent.VK_F11 -> toggleFullscreen(); KeyEvent.VK_SPACE -> togglePause(); KeyEvent.VK_LEFT -> seekBy(-10_000); KeyEvent.VK_RIGHT -> seekBy(10_000); KeyEvent.VK_M -> component.mediaPlayer().audio().mute() }; interact() }
    private fun seekBy(delta:Long) { if(room.kind!=ContentKind.LIVE) { coordinator.intentionalSeek(now()); component.mediaPlayer().controls().setTime((position()+delta).coerceIn(0,component.mediaPlayer().status().length().coerceAtLeast(0))) } }
    fun close() { if(closed) return; closed=true; timer.stop(); if(fullscreen) { fullscreen=false; frame.graphicsConfiguration.device.fullScreenWindow=null }; component.release() }
    private fun formatTime(ms:Long):String { val seconds=(ms/1000).coerceAtLeast(0); return if(seconds>=3600) "%d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60) else "%02d:%02d".format(seconds/60,seconds%60) }
}
