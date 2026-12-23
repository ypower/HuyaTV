package io.github.huyatv.desktop

import com.sun.jna.NativeLibrary
import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.HuyaHttp
import io.github.huyatv.firetv.data.HuyaRepository
import java.awt.*
import java.awt.event.*
import java.nio.file.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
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
        NativeLibrary.addSearchPath("libvlccore",path.toString());System.setProperty("jna.library.path",path.toString())
        return path
    }
}

class NativePlayer(private val frame:JFrame,private var room:RoomInfo,private val repository:HuyaRepository,
    private val executor:ExecutorService,private val back:()->Unit,private val favorite:()->Unit,private val replays:()->Unit,
    stateDir:Path=System.getProperty("huyatv.stateDir")?.let {Paths.get(it)} ?: Paths.get(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"),"HuyaTV")):JPanel(BorderLayout()) {
    private val component:EmbeddedMediaPlayerComponent
    private val top=Theme.panel(BorderLayout(20,0),Theme.surface)
    private val controls=Theme.panel(BorderLayout(0,8),Theme.surface)
    private val message=DesktopMessage("正在打开播放源…",13,Theme.muted).apply {compact=true}
    private val gesture=SeekGesture()
    private val seekFeedback=DesktopSeekFeedback()
    private var seekOrigin=0L
    private val seekMute=DesktopSeekMute({component.mediaPlayer().audio().isMute},{component.mediaPlayer().audio().setMute(it)})
    private val repeatTimer=Timer(40) {applySeekDelta(gesture.repeat(now()));seekFeedback.tick(now(),gesture.activeDirection!=0);seekMute.tick(now(),seekAcknowledgement.target==null && component.mediaPlayer().status().state().name in setOf("PLAYING","PAUSED"))}
    private val timing=Theme.label("00:00",13,Theme.muted)
    private val pause=Theme.button("暂停") {togglePause()}
    private val quality=Theme.button("自动清晰度") {qualityMenu()}
    private val line=Theme.button("线路") {lineMenu()}
    private val danmakuButton=Theme.button("弹幕：关") {danmakuMenu()}
    private val fullscreenButton=Theme.button("全屏 F11") {toggleFullscreen()}
    private val seek=JSlider(0,1000,0)
    private val coordinator=PlaybackCoordinator()
    private val history=DesktopPlaybackHistory(stateDir.resolve("history.json"))
    private val diagnostics=DesktopPlaybackDiagnostics()
    private val throughput=DesktopThroughput()
    private val progress=DesktopPlaybackProgress()
    private val probes=DesktopAdaptiveProbes()
    private var current=AdaptivePolicy.chooseInitial(room.streams,0,if(room.kind==ContentKind.LIVE)"flv" else "hls")
    private var hasOutput=false
    private var pausedEndpointEnded=false
    private val liveReconnect=LiveReconnectPolicy()
    private var automatic=true
    private val failed=mutableSetOf<String>()
    private var recovering=false
    private var refreshing=false
    private var terminalError=false
    private var availabilityTerminal=false
    private var ended=false
    private var pendingPosition=0L
    private val seekAcknowledgement=DesktopSeekAcknowledgement()
    private var opened=0L
    private var readySince=0L
    private var lastSaved=0L
    private var lastAuthRefresh=0L
    private var lastStats=0L
    private var lastControlDebug=0L
    private var lastInteraction=now()
    @Volatile private var generation=0L
    private var future:Future<*>?=null
    private var recoveryTimer:Timer?=null
    private var dialogDepth=0
    private var cache=0f
    private var displayedFrames=0
    private var playedAudioBuffers=0
    private var statsText="VLC 输入吞吐：等待采样（不是可用网络带宽）；缓冲时长：VLC 未提供"
    private var showStats=false
    private var lastPointer:Point?=null
    private val seekBinding=SeekBinding(seek) {value,adjusting->
        interact()
        if(!adjusting && room.kind!=ContentKind.LIVE) {
            val length=component.mediaPlayer().status().length()
            if(length>0)seekTo(length*value/1000)
        }
    }
    val bullets:DesktopDanmakuOverlay
    val danmaku:DesktopDanmakuController
    @Volatile private var closed=false
    var fullscreen=false;private set
    private val timer=Timer(350) {tick()}
    private val wakeKeys=KeyEventDispatcher {event->
        if(event.id==KeyEvent.KEY_PRESSED && event.component?.let {SwingUtilities.isDescendingFrom(it,this)}==true)interact()
        false
    }
    private val windowListener=object:WindowAdapter() {
        override fun windowDeactivated(e:WindowEvent) {cancelSeek()}
        override fun windowIconified(e:WindowEvent) {cancelSeek();danmaku.pause()}
        override fun windowDeiconified(e:WindowEvent) {resumeDanmakuIfForeground();interact()}
    }
    private val inputListener=AWTEventListener {event->
        if(!closed && event is MouseEvent && SwingUtilities.isDescendingFrom(event.component,this)) {
            if(event.id==MouseEvent.MOUSE_PRESSED) {cancelSeek();interact()}
            else if(event.id==MouseEvent.MOUSE_MOVED || event.id==MouseEvent.MOUSE_DRAGGED) {
                val point=runCatching {event.locationOnScreen}.getOrNull()
                if(point!=lastPointer) {lastPointer=point;interact()}
            }
        }
    }
    init {
        VlcNative.configure();background=Color.BLACK
        component=EmbeddedMediaPlayerComponent("--no-video-title-show","--no-snapshot-preview","--quiet","--avcodec-hw=any")
        component.videoSurfaceComponent().background=Color.BLACK
        component.videoSurfaceComponent().isFocusable=true
        component.mediaPlayer().input().enableMouseInputHandling(false);component.mediaPlayer().input().enableKeyInputHandling(false)
        top.border=EmptyBorder(14,22,14,22)
        top.add(Theme.button("← 返回") {back()},BorderLayout.WEST)
        top.add(Theme.panel(GridLayout(2,1,0,4),Theme.surface).apply {
            add(Theme.label(room.title.take(90),19,Theme.text,true))
            add(Theme.label("${room.nickname}  ·  ${when(room.kind) {ContentKind.LIVE->"直播";ContentKind.LOOP->"轮播";ContentKind.VOD->"历史回放"}}",13,Theme.muted))
        },BorderLayout.CENTER)
        val actions=Theme.row();actions.background=Theme.surface
        if(room.kind!=ContentKind.VOD) {actions.add(Theme.button("＋ 收藏",false,favorite));actions.add(Theme.button("历史回放",false,replays))}
        top.add(actions,BorderLayout.EAST);add(top,BorderLayout.NORTH);add(component,BorderLayout.CENTER)
        controls.border=EmptyBorder(10,18,14,18)
        seek.background=Theme.surface;seek.foreground=Theme.accent;seek.isOpaque=false;seek.toolTipText="拖动定位回放";seek.isVisible=room.kind!=ContentKind.LIVE
        controls.add(seek,BorderLayout.NORTH)
        val buttons=Theme.row(7);buttons.background=Theme.surface
        buttons.add(pause);buttons.add(quality);buttons.add(line);buttons.add(danmakuButton)
        buttons.add(Theme.button("重新连接") {retry()})
        val tools=Theme.row(7);tools.background=Theme.surface
        tools.add(Theme.button("静音 M") {seekMute.toggle();interact()})
        tools.add(JSlider(0,100,80).apply {
            preferredSize=Dimension(80,35);background=Theme.surface;foreground=Theme.accent;toolTipText="音量"
            addChangeListener {component.mediaPlayer().audio().setVolume(value);interact()}
        })
        tools.add(Theme.button("诊断") {showStats=!showStats;showDiagnostics()})
        tools.add(Theme.button("错误信息") {showRecent()});buttons.add(fullscreenButton)
        controls.add(Theme.panel(GridLayout(2,1,0,7),Theme.surface).apply {add(buttons);add(tools)},BorderLayout.CENTER)
        controls.add(Theme.panel(BorderLayout(),Theme.surface).apply {add(message,BorderLayout.CENTER);add(Theme.panel(GridLayout(2,1),Theme.surface).apply {add(seekFeedback);add(timing)},BorderLayout.EAST)},BorderLayout.SOUTH)
        add(controls,BorderLayout.SOUTH)
        bullets=DesktopDanmakuOverlay(frame,component.mediaPlayer())
        danmaku=DesktopDanmakuController(stateDir,bullets,dispatch={action->onUi(action)},changed=::updateDanmakuButton)
        VideoPointerBinding(component.videoSurfaceComponent()) {interact()}
        component.videoSurfaceComponent().addMouseListener(object:MouseAdapter() {
            override fun mouseClicked(e:MouseEvent) {component.videoSurfaceComponent().requestFocusInWindow();interact();if(e.clickCount==2)toggleFullscreen()}
        })
        Toolkit.getDefaultToolkit().addAWTEventListener(inputListener,AWTEvent.MOUSE_EVENT_MASK or AWTEvent.MOUSE_MOTION_EVENT_MASK)
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(wakeKeys)
        frame.addWindowListener(windowListener)
        component.mediaPlayer().events().addMediaPlayerEventListener(object:MediaPlayerEventAdapter() {
            override fun playing(mediaPlayer:MediaPlayer)=onUi {
                if(recovering || availabilityTerminal)return@onUi
                cache=100f
                if(room.kind!=ContentKind.LIVE || hasOutput) {
                    coordinator.phaseChanged(PlaybackPhase.READY,now())
                    if(readySince==0L)readySince=now()
                    probes.ready()
                }
                applyPendingPosition()
                if(!coordinator.playWhenReady)mediaPlayer.controls().setPause(true)
                danmaku.setPlaying(coordinator.playWhenReady && (room.kind!=ContentKind.LIVE || hasOutput))
                pause.text=if(coordinator.playWhenReady)"暂停" else "播放"
                message(if(room.kind==ContentKind.LIVE && !hasOutput)"正在等待直播首帧…" else "正在播放 · ${if(automatic)"自动" else "手动"} · ${QualityOptions.display(current)} · ${current.cdn}/${current.protocol.uppercase()}")
            }
            override fun buffering(mediaPlayer:MediaPlayer,newCache:Float)=onUi {
                if(availabilityTerminal)return@onUi
                cache=newCache
                // VLC reports HLS segment buffering while media time still advances.
                // tick() confirms a stall from playback progress before recovery or adaptation.
                if(newCache<100f && !mediaPlayer.status().isPlaying)message("正在缓冲 ${newCache.toInt()}% · ${current.label}")
            }
            override fun paused(mediaPlayer:MediaPlayer)=onUi {if(availabilityTerminal)return@onUi;applyPendingPosition();readySince=0;pause.text="播放";danmaku.setPlaying(false);message("已暂停");interact()}
            override fun error(mediaPlayer:MediaPlayer)=onUi {recover("播放源连接失败")}
            override fun finished(mediaPlayer:MediaPlayer)=onUi {
                if(availabilityTerminal)return@onUi
                danmaku.setPlaying(false)
                if(coordinator.afterEnd(room.kind)==EndAction.FINISHED) {
                    ended=true;savePosition(0,0);coordinator.phaseChanged(PlaybackPhase.ENDED,now());coordinator.playIntentChanged(false,now())
                    message("回放已结束 · 点击播放重新开始");terminalError=true;pause.text="重新播放";interact()
                } else {
                    if(!coordinator.playWhenReady) {pausedEndpointEnded=true;return@onUi}
                    val stableMs=if(hasOutput && readySince>0)now()-readySince else 0
                    val cached=coordinator.playWhenReady && liveReconnect.allow(room.kind,HuyaSigner.needsRefresh(current,System.currentTimeMillis()),stableMs)
                    if(room.kind==ContentKind.LIVE && stableMs>=30_000)coordinator.resetRecovery()
                    recover("直播或轮播流已结束",forceRefresh=!cached,contentChanged=true,cachedCurrent=cached)
                }
            }
        })
        component.mediaPlayer().audio().setVolume(80)
    }
    fun start() {
        resumeDanmakuIfForeground()
        val initial=if(room.kind==ContentKind.VOD)history.position(videoKey()).takeIf {it>0} ?: room.initialPositionMs else room.initialPositionMs
        open(current,initial);timer.start();repeatTimer.start();SwingUtilities.invokeLater {if(!closed)component.videoSurfaceComponent().requestFocusInWindow()}
    }
    fun message(text:String) {if(terminalError)return;message.compact=true;message.text=text;message.foreground=Theme.muted}
    private fun updateDanmakuButton() {
        danmakuButton.text=if(danmaku.enabled)"弹幕：开" else "弹幕：关"
        danmakuButton.toolTipText=danmaku.status
    }
    private fun now()=System.nanoTime()/1_000_000
    private fun onUi(action:()->Unit) {
        val token=generation
        SwingUtilities.invokeLater {if(!closed && token==generation)action()}
    }
    private fun chatRoom()=room.id.takeIf {room.kind!=ContentKind.VOD}
    private fun resumeDanmakuIfForeground() {
        if(availabilityTerminal)return
        if(frame.extendedState and Frame.ICONIFIED==0)danmaku.resume(chatRoom())else danmaku.pause()
    }
    private fun videoKey()=room.videoId.ifBlank {room.id}
    private fun interact() {
        if(closed)return
        lastInteraction=now()
        if(!controls.isVisible || !top.isVisible) {controls.isVisible=true;top.isVisible=true;revalidate();repaint()}
        component.videoSurfaceComponent().cursor=Cursor.getDefaultCursor()
    }
    private fun cancelPending() {cancelSeek();
        generation++;future?.cancel(true);future=null;recoveryTimer?.stop();recoveryTimer=null;recovering=false;refreshing=false
    }
    private fun switchSource(stream:StreamVariant) {
        if(availabilityTerminal)return
        val previous=position();cancelPending();probes.reset();liveReconnect.reset();failed.clear();coordinator.resetRecovery();open(stream,previous)
    }
    private fun open(stream:StreamVariant,position:Long) {
        if(closed)return
        generation++
        current=stream;terminalError=false;ended=false;pausedEndpointEnded=false;hasOutput=false;cache=0f;readySince=0L;displayedFrames=0;playedAudioBuffers=0
        pendingPosition=if(room.kind==ContentKind.LIVE)0 else position.coerceAtLeast(0)
        opened=now()
        if(pendingPosition>0)seekAcknowledgement.request(pendingPosition,opened)else seekAcknowledgement.clear()
        coordinator.sourceOpened(opened);throughput.reset();progress.reset(opened,pendingPosition);probes.opening();danmaku.setPlaying(false)
        quality.text=if(automatic)"自动 · ${QualityOptions.display(stream)}" else QualityOptions.display(stream)
        line.text="${stream.cdn.ifBlank {"默认线路"}} / ${stream.protocol.uppercase()}"
        message("正在连接 ${stream.cdn} · ${stream.label}…")
        diagnostics.record("source ${room.kind} ${stream.cdn}/${stream.protocol}/${stream.label}; position=$pendingPosition play=${coordinator.playWhenReady}")
        val cacheMs=if(room.kind==ContentKind.LIVE)1500 else 2500
        val opts=mutableListOf(":http-user-agent=${HuyaHttp.playbackUserAgent(stream)}",":http-referrer=https://www.huya.com/",":network-caching=$cacheMs",":live-caching=$cacheMs",":http-reconnect")
        if(pendingPosition>0)opts+=":start-time=${pendingPosition/1000.0}"
        if(!coordinator.playWhenReady)opts+=":start-paused"
        if(!component.mediaPlayer().media().play(stream.url,*opts.toTypedArray()))showError("播放源无法打开，请点击重新连接")
    }
    private fun applyPendingPosition() {
        if(seekAcknowledgement.target==null || room.kind==ContentKind.LIVE)return
        val native=component.mediaPlayer();val status=native.status();val at=now()
        val ready=status.state().name in setOf("PLAYING","PAUSED")
        val actual=status.time().coerceAtLeast(0)
        val target=seekAcknowledgement.poll(at,actual,status.isSeekable,ready,coordinator.playWhenReady)
        if(target!=null) {
            native.controls().setTime(target);progress.reset(at,target);coordinator.intentionalSeek(at)
            if(!coordinator.playWhenReady)native.controls().setPause(true)
            diagnostics.record("seek request=$target actual=$actual attempt=${seekAcknowledgement.attempts} seekable=${status.isSeekable}")
        }
        pendingPosition=seekAcknowledgement.target ?: 0
        if(seekAcknowledgement.timedOut)diagnostics.record("seek acknowledgement timed out; native position=$actual")
    }
    private fun togglePause() {cancelSeek();
        if(availabilityTerminal) {coordinator.playIntentChanged(true,now());retry();return}
        val wantsPlay=!coordinator.playWhenReady;coordinator.playIntentChanged(wantsPlay,now())
        probes.reset();readySince=0;progress.reset(now(),position())
        if(wantsPlay && pausedEndpointEnded) {
            pausedEndpointEnded=false;cancelPending();liveReconnect.reset();coordinator.resetRecovery();refreshSource(true)
        } else if(wantsPlay && ended) {cancelPending();failed.clear();coordinator.resetRecovery();open(current,0)}
        else {component.mediaPlayer().controls().setPause(!wantsPlay);danmaku.setPlaying(wantsPlay && !recovering && (room.kind!=ContentKind.LIVE || hasOutput))}
        if(!wantsPlay)saveCurrentPosition()
        pause.text=if(wantsPlay)"暂停" else "播放";interact()
    }
    private fun popup(button:JButton,build:(JPopupMenu)->Unit) {
        cancelSeek();interact();val menu=JPopupMenu();menu.isLightWeightPopupEnabled=false;build(menu)
        menu.show(button,0,-menu.preferredSize.height)
    }
    private fun qualityMenu():Unit=popup(quality) {menu->
        menu.add(JCheckBoxMenuItem("自动 · 稳定优先",automatic).apply {addActionListener {automatic=true;switchSource(AdaptivePolicy.chooseInitial(room.streams,0,if(room.kind==ContentKind.LIVE)"flv" else "hls"))}})
        QualityOptions.choices(room.streams).forEach {option->
            menu.add(JCheckBoxMenuItem(QualityOptions.display(option),!automatic && QualityOptions.key(option)==QualityOptions.key(current)).apply {
                addActionListener {automatic=false;switchSource(QualityOptions.onLine(room.streams,option,current.cdn,current.protocol))}
            })
        }
    }
    private fun lineMenu():Unit=popup(line) {menu->
        DesktopPlaybackOptions.lines(room.streams,current).forEach {source->
            menu.add(JCheckBoxMenuItem("${source.cdn.ifBlank {"默认线路"}} / ${source.protocol.uppercase()}",source.id==current.id).apply {addActionListener {switchSource(source)}})
        }
    }
    private fun danmakuMenu() {
        dialog {
            val enabled=JCheckBox("开启弹幕",danmaku.enabled)
            val density=JComboBox(DanmakuDensity.entries.map {it.title}.toTypedArray()).apply {selectedIndex=danmaku.density.ordinal}
            val area=JComboBox(DanmakuArea.entries.map {it.title}.toTypedArray()).apply {selectedIndex=danmaku.area.ordinal}
            val content=Theme.panel(GridLayout(0,1,0,12),Theme.surface).apply {
                add(Theme.label(danmaku.status,13));add(enabled);add(Theme.label("密度",13));add(density);add(Theme.label("位置",13));add(area)
            }
            if(JOptionPane.showConfirmDialog(frame,content,"弹幕设置",JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION) {
                danmaku.configure(DanmakuDensity.entries[density.selectedIndex],DanmakuArea.entries[area.selectedIndex]);danmaku.setEnabled(enabled.isSelected)
                if(enabled.isSelected && !danmaku.enabled)JOptionPane.showMessageDialog(frame,danmaku.status,"弹幕",JOptionPane.INFORMATION_MESSAGE)
            }
        }
    }
    private fun dialog(action:()->Unit) {
        cancelSeek();interact();dialogDepth++;bullets.suspend(true)
        try {action()}finally {dialogDepth--;bullets.suspend(dialogDepth>0);interact()}
    }
    private fun showDiagnostics():Unit=dialog {
        val text=JTextArea(diagnosticsSnapshot(),11,80).apply {isEditable=false;font=Theme.font(14);lineWrap=true;wrapStyleWord=true}
        val pane=JDialog(frame,"播放诊断",true).apply {
            contentPane=Theme.panel(BorderLayout(0,10),Theme.surface).apply {
                border=EmptyBorder(15,15,15,15);add(JScrollPane(text),BorderLayout.CENTER)
                add(Theme.button("关闭") {dispose()},BorderLayout.SOUTH)
            }
            pack();setSize(minOf(width,frame.width.coerceAtLeast(300)),minOf(height,frame.height.coerceAtLeast(200)));setLocationRelativeTo(frame)
        }
        val update=Timer(1000) {text.text=diagnosticsSnapshot()}
        try {update.start();pane.isVisible=true} finally {update.stop();pane.dispose();showStats=false}
    }
    private fun showRecent()=dialog {
        val text=JTextArea(diagnostics.recent().ifBlank {"暂无错误记录"},18,85).apply {isEditable=false;font=Theme.font(13);lineWrap=true;wrapStyleWord=true;caretPosition=0}
        val pane=JDialog(frame,"最近播放信息",true).apply {
            contentPane=Theme.panel(BorderLayout(0,8),Theme.surface).apply {add(JScrollPane(text),BorderLayout.CENTER);add(Theme.button("关闭") {dispose()},BorderLayout.SOUTH)}
            setSize(minOf(800,frame.width),minOf(500,frame.height));setLocationRelativeTo(frame)
        };try {pane.isVisible=true} finally {pane.dispose()}
    }
    fun diagnosticsSnapshot()="${room.kind} · ${if(automatic)"自动" else "手动"} · ${current.label}\n${current.cdn} / ${current.protocol.uppercase()} · ${current.height}p · ${current.bitrate/1000} kbps\n位置 ${formatTime(position())} · 播放意图 ${coordinator.playWhenReady} · 重试 ${coordinator.recoveryAttempts}/8\n$statsText\n自动：稳定优先；缺少带宽余量测量时不主动升档，可手动选择更高画质\n弹幕 ${danmaku.status} · ${danmaku.density.title}/${danmaku.area.title}\n${bullets.snapshot()}"
    private fun position()=seekAcknowledgement.target ?: pendingPosition.takeIf {it>0} ?: component.mediaPlayer().status().time().coerceAtLeast(0)
    private fun seekTo(position:Long) {
        if(room.kind==ContentKind.LIVE)return
        seekMute.begin();if(gesture.activeDirection==0)seekMute.release(now())
        coordinator.intentionalSeek(now());danmaku.setPlaying(false)
        probes.reset();readySince=0
        val length=component.mediaPlayer().status().length()
        val target=if(length>0)position.coerceIn(0,length) else position.coerceAtLeast(0)
        seekAcknowledgement.request(target,now());pendingPosition=target;applyPendingPosition()
        progress.reset(now(),target)
        if(!coordinator.playWhenReady)component.mediaPlayer().controls().setPause(true)
        savePosition(target,length);interact()
    }
    private fun retry() {
        availabilityTerminal=false
        val previous=if(ended)0 else position();cancelPending();probes.reset();liveReconnect.reset();failed.clear();coordinator.resetRecovery()
        if(ended)coordinator.playIntentChanged(true,now())
        pendingPosition=previous;refreshSource(false)
    }
    private fun recover(reason:String,preferLower:Boolean=false,forceRefresh:Boolean=false,contentChanged:Boolean=false,cachedCurrent:Boolean=false) {
        if(recovering || closed || availabilityTerminal)return
        probes.trouble(now())
        diagnostics.record("$reason; ${current.cdn}/${current.protocol}/${current.label}")
        if(!coordinator.playWhenReady) {showError("$reason · 点击重新连接重试");return}
        cancelPending();if(!cachedCurrent)failed.add(current.id)
        if(!coordinator.beginRecovery()) {showError("多次尝试后仍无法播放，请查看错误信息并重新连接");return}
        val sourceKey=current.id+"|"+runCatching {java.net.URI(current.url).rawPath}.getOrDefault("")
        val target=if(cachedCurrent)RecoveryTarget(current,0,coordinator.playWhenReady) else if(forceRefresh)null else RecoveryPolicy.next(room.streams,current,failed,automatic,room.kind,position(),coordinator.playWhenReady,preferLower)
        if(target==null && coordinator.allowAuthRefresh(sourceKey))diagnostics.record("first URL refresh for source identity")
        recovering=true;danmaku.setPlaying(false)
        val token=generation;val delay=if(cachedCurrent)500 else (coordinator.recoveryAttempts*1500).coerceAtMost(15_000)
        message("$reason · 正在${if(target==null)"刷新播放地址" else "切换线路或清晰度"}（${coordinator.recoveryAttempts}/8）")
        recoveryTimer=Timer(delay) {
            recoveryTimer?.stop();recoveryTimer=null
            if(!closed && token==generation) {
                recovering=false
                if(target!=null && room.kind==ContentKind.LIVE)checkRecoveryAvailability(target)
                else if(target!=null)open(target.stream,position()) else refreshSource(contentChanged)
            }
        }.apply {isRepeats=false;start()}
    }
    private fun stopUnavailable(error:RoomUnavailableException) {
        cancelPending();availabilityTerminal=true
        component.mediaPlayer().controls().stop();danmaku.setPlaying(false);danmaku.pause()
        showError("${error.message ?: "直播已结束"} · 点击重新连接重试")
        pause.text="重新连接"
    }
    private fun openAutomatic(stream:StreamVariant) {
        if(availabilityTerminal || closed)return
        if(room.kind==ContentKind.LIVE)checkRecoveryAvailability(RecoveryTarget(stream,position(),coordinator.playWhenReady))
        else open(stream,position())
    }
    private fun checkRecoveryAvailability(target:RecoveryTarget) {
        recovering=true
        val token=generation;val oldRoom=room
        future=executor.submit {
            val result=runCatching {repository.checkRoomAvailable(oldRoom.id)}
            onUi {
                if(token!=generation || closed || availabilityTerminal)return@onUi
                recovering=false
                result.fold(onSuccess={available->
                    if(available.kind!=oldRoom.kind)refreshSource(true)
                    else open(target.stream,position())
                },onFailure={error->
                    if(error is RoomUnavailableException)stopUnavailable(error)
                    else {
                        diagnostics.record("availability: ${error.message}")
                        open(target.stream,position())
                    }
                })
            }
        }
    }
    private fun refreshSource(contentChanged:Boolean,background:Boolean=false) {
        if(recovering || refreshing || closed || availabilityTerminal)return
        refreshing=true;lastAuthRefresh=now()
        val token=generation;val before=current;val oldRoom=room
        if(!background) {recovering=true;danmaku.setPlaying(false);message("正在刷新播放地址…")}
        future=executor.submit {
            val result=runCatching {if(oldRoom.kind==ContentKind.VOD)repository.loadVideo(oldRoom.videoId.ifBlank {oldRoom.id}) else repository.loadPlaybackRoom(oldRoom.id)}
            onUi {
                if(token!=generation || current.id!=before.id)return@onUi
                refreshing=false;recovering=false
                result.fold(onSuccess={updated->
                    val changed=coordinator.contentChanged(oldRoom.kind,oldRoom.videoId,updated.kind,updated.videoId)
                    val chosen=RecoveryPolicy.refreshed(updated.streams,before,automatic,0,changed,if(updated.kind==ContentKind.LIVE)"flv" else "hls")
                    if(background && !changed && hasOutput && !terminalError && PlaybackLeasePolicy.isNativeFlv(before) && (chosen==null || !PlaybackLeasePolicy.isNativeFlv(chosen))) {
                        // A failed credential prefetch must not replace a healthy native connection
                        // with the short-lived web fallback. The existing throttle permits retry.
                        diagnostics.record("native credential prefetch unavailable; keeping active connection")
                        return@fold
                    }
                    if(chosen==null)showError("当前清晰度暂时不可用，请选择其他清晰度")
                    else {
                        val previous=position();room=updated
                        seek.isVisible=room.kind!=ContentKind.LIVE;resumeDanmakuIfForeground()
                        if(changed) {failed.clear();probes.reset();liveReconnect.reset()}
                        if(background && !changed && PlaybackLeasePolicy.canRetainConnection(before,chosen)) {
                            current=chosen
                            diagnostics.record("native credentials refreshed; active connection retained")
                        } else {
                            diagnostics.record(if(background)"live token refreshed (source replaced)" else "metadata refreshed")
                            open(chosen,if(changed || (contentChanged && updated.kind==ContentKind.LOOP))updated.initialPositionMs else previous)
                        }
                    }
                },onFailure={error->
                    diagnostics.record("metadata: ${error.message}")
                    if(error is RoomUnavailableException)stopUnavailable(error)
                    else if(!background)showError("${error.message ?: "取流失败"} · 点击重新连接重试")
                })
            }
        }
    }
    private fun showError(text:String) {cancelSeek();
        recovering=false;refreshing=false;terminalError=true;danmaku.setPlaying(false)
        message.text=text;message.compact=false;message.foreground=Theme.error;diagnostics.record(text);interact()
    }
    private fun savePosition(position:Long,length:Long) {
        if(room.kind==ContentKind.VOD)runCatching {history.save(videoKey(),position,length)}.onFailure {diagnostics.record("resume save: ${it.message}")}
    }
    private fun saveCurrentPosition() {savePosition(if(ended)0 else position(),component.mediaPlayer().status().length())}
    private fun tick() {
        if(closed)return
        if(!recovering && !terminalError)applyPendingPosition()
        val now=now();val media=component.mediaPlayer();val time=position();val length=media.status().length()
        timing.text=if(room.kind==ContentKind.LIVE)"直播 · ${formatTime(time)}" else "${formatTime(time)} / ${formatTime(length)}"
        if(!seek.valueIsAdjusting && length>0)seekBinding.update((time*1000/length).toInt().coerceIn(0,1000))
        danmaku.setPlaying(coordinator.playWhenReady && media.status().isPlaying && !recovering && !terminalError && (room.kind!=ContentKind.LIVE || hasOutput))
        if(now-lastStats>1000) {
            lastStats=now
            runCatching {media.media().info().statistics()}.getOrNull()?.let {stats->
                throughput.updateNative(now,stats.inputBytesRead(),stats.demuxBytesRead())
                if(stats.picturesDisplayed()>0 || stats.audioBuffersPlayed()>0)hasOutput=true
                if(coordinator.playWhenReady && (stats.picturesDisplayed()>displayedFrames || stats.audioBuffersPlayed()>playedAudioBuffers))progress.activity(now)
                displayedFrames=stats.picturesDisplayed();playedAudioBuffers=stats.audioBuffersPlayed()
                statsText="VLC 输入吞吐 ${throughput.bps/1000} kbps（已接收速率，非可用带宽）\n解码帧 ${stats.decodedVideo()} · 丢帧 ${stats.picturesLost()} · 缓冲 ${cache.toInt()}%（VLC 未提供缓冲时长）"
            }
        }
        val stalled=progress.buffering(now,media.status().time().coerceAtLeast(0),coordinator.playWhenReady,cache)
        val startupPending=room.kind==ContentKind.LIVE && StartupPolicy.waiting(now,opened,hasOutput)
        if(!recovering && !refreshing && !terminalError && seekAcknowledgement.target==null && coordinator.playWhenReady) {
            if(startupPending) {
                // Waiting for the first live keyframe is not a rebuffer after playback.
            } else if(stalled) {
                if(coordinator.bufferingSince==null) {
                    coordinator.phaseChanged(PlaybackPhase.BUFFERING,now);readySince=0
                    if(probes.origin==null)probes.trouble(now)
                }
            } else if(media.status().isPlaying) {
                coordinator.phaseChanged(PlaybackPhase.READY,now)
                if(readySince==0L) {
                    readySince=now
                    message("正在播放 · ${if(automatic)"自动" else "手动"} · ${QualityOptions.display(current)} · ${current.cdn}/${current.protocol.uppercase()}")
                }
                probes.ready()
            }
        }
        if(!recovering && !refreshing && !terminalError && !startupPending && seekAcknowledgement.target==null && coordinator.playWhenReady) {
            val since=coordinator.bufferingSince
            val rollback=probes.rollback(now,since)
            if(rollback!=null) {
                diagnostics.record("stable-playback probe stalled; restoring previous quality")
                failed.add(current.id)
                openAutomatic(QualityOptions.onLine(room.streams,rollback,current.cdn,current.protocol))
            } else if(coordinator.frequentStalls(now,opened))recover("短时间内多次缓冲",preferLower=true)
            else if(since!=null && now-since>12_000 && now-opened>12_000)recover("缓冲时间较长",preferLower=true)
            else if(automatic && since!=null && now-opened>10_000) {
                AdaptivePolicy.decide(room.streams,current,PlaybackSample(now,0,0,true,room.kind==ContentKind.LIVE),opened,true,failed)?.let {next->
                    probes.trouble(now);diagnostics.record("automatic downshift after input/buffering sample");openAutomatic(next)
                }
            } else if(media.status().isPlaying) {
                // VLC exposes consumed media rate, not spare capacity; it cannot authorize a speculative upgrade.
                probes.candidate(room.streams,current,automatic,false,now,opened,readySince,failed)?.let {next->
                    diagnostics.record("stable-playback probe ${current.label} -> ${next.label}; no capacity estimate")
                    probes.begin(current);openAutomatic(next)
                }
            }
            if(room.kind==ContentKind.LIVE && now-lastAuthRefresh>15_000 && HuyaSigner.needsRefresh(current,System.currentTimeMillis()))refreshSource(false,background=true)
            if(media.status().isPlaying && readySince>0 && now-readySince>120_000) {failed.clear();coordinator.resetRecovery()}
        }
        if(now-lastSaved>10_000 && seekAcknowledgement.target==null) {lastSaved=now;saveCurrentPosition();if(showStats)diagnostics.record(statsText)}
        val menuOpen=MenuSelectionManager.defaultManager().selectedPath.isNotEmpty() || dialogDepth>0 || frame.ownedWindows.any {it is Dialog && it.isVisible}
        val visible=ControlVisibility.visible(fullscreen,coordinator.playWhenReady && !terminalError,menuOpen,now,lastInteraction)
        if(java.lang.Boolean.getBoolean("huyatv.debugControls") && now-lastControlDebug>=1000) {
            lastControlDebug=now
            System.err.println("HUYA_CONTROLS fullscreen=$fullscreen wantsPlay=${coordinator.playWhenReady} nativePlaying=${media.status().isPlaying} menu=$menuOpen idleMs=${now-lastInteraction} visible=$visible positionMs=$time")
        }
        if(controls.isVisible!=visible) {
            controls.isVisible=visible;top.isVisible=visible;revalidate();repaint()
            component.videoSurfaceComponent().cursor=if(visible)Cursor.getDefaultCursor() else Toolkit.getDefaultToolkit().createCustomCursor(java.awt.image.BufferedImage(1,1,2),Point(0,0),"hidden")
        }
    }
    fun toggleFullscreen() {
        fullscreen=!fullscreen;frame.graphicsConfiguration.device.fullScreenWindow=if(fullscreen)frame else null
        fullscreenButton.text=if(fullscreen)"退出全屏 F11" else "全屏 F11";interact()
    }
    fun key(code:Int) {
        when(code) {KeyEvent.VK_F11->toggleFullscreen();KeyEvent.VK_SPACE->togglePause();KeyEvent.VK_LEFT->{seekKey(code,true);seekKey(code,false)};KeyEvent.VK_RIGHT->{seekKey(code,true);seekKey(code,false)};KeyEvent.VK_M->seekMute.toggle()}
        interact()
    }
    fun hasSeekKey(code:Int)=gesture.activeDirection==if(code==KeyEvent.VK_LEFT)-1 else 1
    fun cancelSeek() {seekMute.cancel();gesture.cancel();seekFeedback.isVisible=false}
    fun seekKey(code:Int,pressed:Boolean) {
        if(!closed)interact()
        if(closed || room.kind==ContentKind.LIVE || terminalError || availabilityTerminal) {cancelSeek();return}
        val direction=if(code==KeyEvent.VK_LEFT)-1 else 1
        if(pressed) {if(!seekFeedback.isVisible)seekOrigin=position();applySeekDelta(gesture.press(direction,now()))} else {gesture.release(direction);seekMute.release(now());seekFeedback.released(now())}
    }
    private fun applySeekDelta(delta:Long) {
        if(delta==0L || closed || room.kind==ContentKind.LIVE)return
        val duration=component.mediaPlayer().status().length()
        val target=SeekGesture.target(position(),duration,delta)
        seekTo(target);seekFeedback.show(target,duration,target-seekOrigin,now())
    }
    fun close() {
        if(closed)return
        cancelSeek();repeatTimer.stop();saveCurrentPosition();closed=true;cancelPending();probes.reset();timer.stop();danmaku.close();bullets.close()
        Toolkit.getDefaultToolkit().removeAWTEventListener(inputListener);frame.removeWindowListener(windowListener)
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(wakeKeys)
        if(fullscreen) {fullscreen=false;frame.graphicsConfiguration.device.fullScreenWindow=null}
        component.release()
    }
    private fun formatTime(ms:Long):String {
        val seconds=(ms/1000).coerceAtLeast(0)
        return if(seconds>=3600)"%d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60) else "%02d:%02d".format(seconds/60,seconds%60)
    }
}
