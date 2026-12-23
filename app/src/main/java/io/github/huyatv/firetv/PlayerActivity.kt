package io.github.huyatv.firetv

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.datasource.HttpDataSource
import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.*
import io.github.huyatv.firetv.playback.*
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.net.URI

@androidx.annotation.OptIn(UnstableApi::class)
class PlayerActivity:Activity() {
    private val session=HuyaSession()
    private val repository=HuyaRepository(session::get)
    private val executor=Executors.newSingleThreadExecutor()
    private val handler=Handler(Looper.getMainLooper())
    private val diagnostics by lazy { Diagnostics(this) }
    private lateinit var store:RoomStore
    private lateinit var videoView:PlayerView
    private lateinit var toolbar:LinearLayout
    private lateinit var messagePanel:LinearLayout
    private lateinit var transientIndicator:LinearLayout
    private lateinit var transientStatus:TextView
    private lateinit var message:TextView
    private lateinit var spinner:ProgressBar
    private lateinit var retryButton:Button
    private lateinit var stats:TextView
    private lateinit var qualityButton:Button
    private lateinit var danmakuButton:Button
    private lateinit var danmaku:DanmakuPanel
    private var engine:PlaybackEngine?=null
    private var info:RoomInfo?=null
    private var current:StreamVariant?=null
    private var input=""
    private var isVideo=false
    private var validated=false
    private var foreground=false
    private var automatic=true
    private var showStats=false
    private var chromeVisible=true
    private var fatalMessage=false
    private val seekGesture=SeekGesture()
    private var seekKey=-1
    private var seekOrigin:Long?=null
    private lateinit var seekFeedback:TextView
    private val hideSeek=Runnable { seekFeedback.visibility=View.GONE; seekOrigin=null }
    private val heldSeek=object:Runnable {
        override fun run() {
            if(seekGesture.activeDirection==0) return
            applySeek(seekGesture.repeat(SystemClock.elapsedRealtime()))
            handler.postDelayed(this,SeekGesture.REPEAT_MS)
        }
    }
    private var seekVolume:Float?=null
    private var seekReleasedAt=0L
    private val restoreSeekAudio=Runnable { restoreSeekVolume() }
    private val readySeekAudio=Runnable { if(engine?.player?.playbackState==Player.STATE_READY) restoreSeekVolume() }
    private fun muteSeekVolume() { val player=engine?.player ?: return; handler.removeCallbacks(restoreSeekAudio); handler.removeCallbacks(readySeekAudio); seekReleasedAt=0; if(seekVolume==null) seekVolume=player.volume; player.volume=0f }
    private fun releaseSeekVolume() { if(seekVolume==null) return; seekReleasedAt=SystemClock.elapsedRealtime(); handler.postDelayed(readySeekAudio,250); handler.postDelayed(restoreSeekAudio,5000) }
    private fun restoreSeekVolume() { handler.removeCallbacks(restoreSeekAudio); handler.removeCallbacks(readySeekAudio); seekVolume?.let { engine?.player?.volume=it }; seekVolume=null; seekReleasedAt=0 }
    private fun cancelSeek() { restoreSeekVolume(); seekGesture.cancel(); handler.removeCallbacks(heldSeek); seekKey=-1; seekOrigin=null; handler.removeCallbacks(hideSeek); if(::seekFeedback.isInitialized) seekFeedback.visibility=View.GONE }
    private fun applySeek(delta:Long) {
        if(delta==0L) return
        val player=engine?.player ?: return
        if(seekOrigin==null) seekOrigin=player.currentPosition
        val target=SeekGesture.target(player.currentPosition,player.duration,delta)
        coordinator.intentionalSeek(SystemClock.elapsedRealtime())
        muteSeekVolume()
        player.seekTo(target)
        seekFeedback.text=SeekGesture.feedback(target,player.duration,target-(seekOrigin ?: target))
        seekFeedback.contentDescription=seekFeedback.text
        seekFeedback.visibility=View.VISIBLE
        handler.removeCallbacks(hideSeek); handler.postDelayed(hideSeek,1200)
    }
    private var wakeKey=-1
    private val clearChrome=Runnable { if(!fatalMessage) hideChrome() }
    private val coordinator=PlaybackCoordinator()
    private val liveReconnect=LiveReconnectPolicy()
    private var playIntent:Boolean
        get()=coordinator.playWhenReady
        set(value) {
            coordinator.playIntentChanged(value,SystemClock.elapsedRealtime())
            if(!value) { readySince=0; cancelSeek() }
            if(value && pausedEndpointEnded && foreground && !terminalRoom) {
                pausedEndpointEnded=false
                loadMetadata(refresh=true,forceSync=true)
            }
        }
    private var position=-1L
    private var savedSourceId=""
    private var loading=false
    private var generation=0
    private var future:Future<*>?=null
    private var lastSwitch=0L
    private var readySince=0L
    private var startupHasOutput=false
    private var pausedEndpointEnded=false
    private var lastSaved=0L
    private var recoveryTicket=0
    private var recoveryPending=false
    private var terminalRoom=false
    private val retries:Int get()=coordinator.recoveryAttempts
    private var refreshingToken=false
    private var lastAuthRefresh=-60_000L
    private val failed=mutableSetOf<String>()

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        store=RoomStore(this); buildUi()
        automatic=savedInstanceState?.getBoolean("automatic",true) ?: true
        playIntent=savedInstanceState?.getBoolean("play",true) ?: true
        position=savedInstanceState?.getLong("position",-1) ?: -1
        savedSourceId=savedInstanceState?.getString("source").orEmpty()
        try {
            isVideo=intent.hasExtra("video")
            val raw=intent.getStringExtra(if(isVideo) "video" else "room").orEmpty()
            require(raw.isNotBlank()) { "缺少房间号或回放编号，请返回重新选择。" }
            input=if(isVideo) Inputs.videoId(raw) else Inputs.room(raw)
            validated=true
        } catch(e:Exception) { showError(e.message ?: "播放参数无效") }
    }
    private fun buildUi() {
        val root=object:FrameLayout(this) {
            override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
                val w=View.MeasureSpec.getSize(widthMeasureSpec)
                val h=View.MeasureSpec.getSize(heightMeasureSpec)
                if(::messagePanel.isInitialized) {
                    val width=(w-TvUi.dp(this@PlayerActivity,48)).coerceAtLeast(1)
                    val height=(h*0.65f).toInt().coerceAtLeast(1)
                    val params=messagePanel.layoutParams as FrameLayout.LayoutParams
                    if(params.width!=width || params.height!=height) {
                        params.width=width; params.height=height
                        messagePanel.layoutParams=params
                    }
                }
                if(::transientIndicator.isInitialized) {
                    val params=transientIndicator.layoutParams as FrameLayout.LayoutParams
                    params.width=TvUi.dp(this@PlayerActivity,320).coerceAtMost((w-TvUi.dp(this@PlayerActivity,32)).coerceAtLeast(1))
                    transientIndicator.layoutParams=params
                }
                super.onMeasure(widthMeasureSpec,heightMeasureSpec)
            }
        }.apply { setBackgroundColor(Color.BLACK) }
        videoView=PlayerView(this).apply { keepScreenOn=true; controllerShowTimeoutMs=0; controllerAutoShow=false; controllerHideOnTouch=false; useController=true }
        root.addView(videoView,FrameLayout.LayoutParams(-1,-1))
        seekFeedback=TvUi.label(this,"",22f).apply { visibility=View.GONE; gravity=Gravity.CENTER; setBackgroundColor(0xdd0b1020.toInt()); setPadding(20,12,20,12); accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE }
        root.addView(seekFeedback,FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin=TvUi.dp(this@PlayerActivity,100) })
        val bullets=DanmakuOverlay(this).apply {id=R.id.danmaku_overlay}
        root.addView(bullets,FrameLayout.LayoutParams(-1,-1).apply {topMargin=TvUi.dp(this@PlayerActivity,76);bottomMargin=TvUi.dp(this@PlayerActivity,90)})
        danmaku=DanmakuPanel(this,bullets) {if(::danmakuButton.isInitialized) {
            danmakuButton.text=if(danmaku.enabled)"弹幕：开"else"弹幕：关"
            danmakuButton.contentDescription="弹幕设置，${danmaku.status}"
        }}
        toolbar=TvUi.row(this).apply { id=R.id.player_chrome; setBackgroundColor(0xdd0b1020.toInt()); setPadding(TvUi.dp(this@PlayerActivity,16),TvUi.dp(this@PlayerActivity,8),TvUi.dp(this@PlayerActivity,16),TvUi.dp(this@PlayerActivity,8)) }
        toolbar.addView(TvUi.button(this,"返回") { finish() })
        qualityButton=TvUi.button(this,"清晰度：自动") { chooseQuality() }; toolbar.addView(qualityButton)
        toolbar.addView(TvUi.button(this,"线路") { chooseLine() })
        danmakuButton=TvUi.button(this,"弹幕：关") {cancelSeek(); danmaku.show(this)}.apply {id=R.id.danmaku_button};toolbar.addView(danmakuButton)
        toolbar.addView(TvUi.button(this,"诊断") { showStats=!showStats; stats.visibility=if(showStats) View.VISIBLE else View.GONE; if(showStats) stats.text=engine?.stats(current,automatic) ?: "尚未开始播放" })
        toolbar.addView(TvUi.button(this,"错误信息") { showDiagnostics() })
        root.addView(toolbar,FrameLayout.LayoutParams(-1,-2,Gravity.TOP))
        messagePanel=TvUi.column(this).apply { visibility=View.GONE; gravity=Gravity.CENTER; setPadding(TvUi.dp(this@PlayerActivity,20),TvUi.dp(this@PlayerActivity,20),TvUi.dp(this@PlayerActivity,20),TvUi.dp(this@PlayerActivity,20)); background=TvUi.rounded(this@PlayerActivity,0xe6111a2e.toInt()) }
        transientIndicator=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; isFocusable=false; visibility=View.GONE; setPadding(TvUi.dp(this@PlayerActivity,12),TvUi.dp(this@PlayerActivity,4),TvUi.dp(this@PlayerActivity,12),TvUi.dp(this@PlayerActivity,4)) }
        spinner=ProgressBar(this); transientIndicator.addView(spinner,LinearLayout.LayoutParams(TvUi.dp(this,28),TvUi.dp(this,28)))
        transientStatus=TvUi.label(this,"",16f).apply { id=R.id.playback_transient_status; maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END; setPadding(TvUi.dp(this@PlayerActivity,12),0,0,0) }
        transientIndicator.addView(transientStatus,LinearLayout.LayoutParams(0,-2,1f))
        root.addView(transientIndicator,FrameLayout.LayoutParams(TvUi.dp(this,320).coerceAtMost((resources.displayMetrics.widthPixels-TvUi.dp(this,32)).coerceAtLeast(1)),TvUi.dp(this,48),Gravity.BOTTOM or Gravity.LEFT).apply {leftMargin=TvUi.dp(this@PlayerActivity,16);bottomMargin=TvUi.dp(this@PlayerActivity,16)})
        message=TvUi.label(this,"正在准备播放…",20f).apply { id=R.id.playback_status; gravity=Gravity.CENTER }; val messageScroll=ScrollView(this).apply { isFillViewport=false; addView(message) }; messagePanel.addView(messageScroll,LinearLayout.LayoutParams(-1,0,1f))
        retryButton=TvUi.button(this,"重试") {
            coordinator.resetRecovery(); liveReconnect.reset(); failed.clear()
            val ended=engine?.player?.playbackState==Player.STATE_ENDED
            if(ended) position=0 else rememberPosition()
            if(validated) loadMetadata(refresh=true,forceSync=ended)
        }; retryButton.visibility=View.GONE; messagePanel.addView(retryButton)
        root.addView(messagePanel,FrameLayout.LayoutParams((resources.displayMetrics.widthPixels-TvUi.dp(this,48)).coerceAtLeast(1), (resources.displayMetrics.heightPixels*0.65f).toInt().coerceAtLeast(1),Gravity.CENTER))
        stats=TvUi.label(this,"",15f).apply { setPadding(16,10,16,10); setBackgroundColor(0xdd0b1020.toInt()); visibility=View.GONE }
        root.addView(stats,FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.START).apply { leftMargin=TvUi.dp(this@PlayerActivity,16); bottomMargin=TvUi.dp(this@PlayerActivity,110) })
        videoView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
            if(visibility==View.VISIBLE && !chromeVisible) { videoView.hideController(); return@ControllerVisibilityListener }
            chromeVisible=visibility==View.VISIBLE
            toolbar.visibility=visibility
            stats.visibility=if(chromeVisible && showStats) View.VISIBLE else View.GONE
            handler.removeCallbacks(clearChrome)
            if(chromeVisible && !fatalMessage) handler.postDelayed(clearChrome,5000)
        })
        videoView.setOnTouchListener { _,event ->
            if(event.action==android.view.MotionEvent.ACTION_DOWN) { showChrome(); true } else false
        }
        setContentView(root)
        showChrome()
    }
    private fun showChrome() {
        chromeVisible=true; videoView.showController(); toolbar.visibility=View.VISIBLE
        stats.visibility=if(showStats) View.VISIBLE else View.GONE
        handler.removeCallbacks(clearChrome)
        if(!fatalMessage) handler.postDelayed(clearChrome,5000)
    }
    private fun hideChrome() {
        handler.removeCallbacks(clearChrome); chromeVisible=false
        videoView.hideController(); toolbar.visibility=View.GONE; stats.visibility=View.GONE
        videoView.requestFocus()
    }
    override fun onWindowFocusChanged(hasFocus:Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if(!::videoView.isInitialized) return
        if(!hasFocus) { cancelSeek(); handler.removeCallbacks(clearChrome) } else if(chromeVisible) showChrome()
    }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
        val key=event.keyCode
        val direction=when(key) { KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_MEDIA_REWIND -> -1; KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> 1; else -> 0 }
        if(event.action==KeyEvent.ACTION_UP && key==seekKey) {
            releaseSeekVolume(); seekGesture.release(direction); handler.removeCallbacks(heldSeek); seekKey=-1
            handler.removeCallbacks(hideSeek); handler.postDelayed(hideSeek,1200); return true
        }
        val focus=currentFocus
        val videoContext= !chromeVisible || focus==null || focus===videoView || focus is androidx.media3.ui.TimeBar
        val explicit=key==KeyEvent.KEYCODE_MEDIA_REWIND || key==KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        if(direction!=0 && (explicit || videoContext || key==seekKey) && !fatalMessage) {
            if(event.action==KeyEvent.ACTION_DOWN) {
                showChrome()
                if(info?.kind==ContentKind.LIVE || engine==null) return true
                if(seekKey!=key) { seekGesture.cancel(); handler.removeCallbacks(heldSeek); seekKey=key }
                applySeek(seekGesture.press(direction,SystemClock.elapsedRealtime()))
                if(event.repeatCount==0) { handler.removeCallbacks(heldSeek); handler.postDelayed(heldSeek,SeekGesture.HOLD_DELAY_MS) }
                return true
            }
        }
        if(event.action==KeyEvent.ACTION_UP && key==wakeKey) { wakeKey=-1; return true }
        if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0 && ::videoView.isInitialized) {
            if(key==KeyEvent.KEYCODE_BACK || key==KeyEvent.KEYCODE_ESCAPE) {
                if(chromeVisible && !fatalMessage) { hideChrome(); wakeKey=key; return true }
            } else if(key in listOf(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER)) {
                val hidden=!chromeVisible
                showChrome()
                if(hidden) {
                    if(key==KeyEvent.KEYCODE_DPAD_UP) qualityButton.requestFocus() else videoView.requestFocus()
                    wakeKey=key; return true
                }
            } else if(key in listOf(KeyEvent.KEYCODE_MENU,KeyEvent.KEYCODE_MEDIA_PLAY,KeyEvent.KEYCODE_MEDIA_PAUSE,KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,KeyEvent.KEYCODE_MEDIA_REWIND)) showChrome()
        }
        return super.dispatchKeyEvent(event)
    }
    override fun onStart() {
        super.onStart(); foreground=true
        if(terminalRoom) return
        danmaku.resume(input.takeIf {validated && !isVideo})
        if(validated) {
            coordinator.resetRecovery(); liveReconnect.reset(); failed.clear()
            val room=info; val source=current
            if(room?.kind==ContentKind.LIVE && source!=null && HuyaSigner.needsRefresh(source,System.currentTimeMillis())) loadMetadata(refresh=true)
            else if(room!=null && source!=null) startSource(source,position.coerceAtLeast(0)) else loadMetadata()
            handler.postDelayed(tick,1000)
        }
    }
    private fun loadMetadata(refresh:Boolean=false,forceSync:Boolean=false) {
        if(!foreground || !validated) return
        loading=true; refreshingToken=false; recoveryPending=false; recoveryTicket++; generation++; val token=generation
        future?.cancel(true); session.cancelRequests()
        beginLoading(if(refresh) "正在刷新线路与播放地址…" else "正在获取虎牙播放信息…")
        val previous=info; val previousSource=current
        future=executor.submit {
            val result=runCatching { if(isVideo) repository.loadVideo(input) else repository.loadPlaybackRoom(input) }
            runOnUiThread {
                if(token!=generation || !foreground || isDestroyed) return@runOnUiThread
                loading=false
                result.fold(onSuccess={ fresh ->
                    if(terminalRoom) handler.postDelayed(tick,1000)
                    terminalRoom=false
                    danmaku.resume(input.takeIf {validated && !isVideo})
                    if(previous!=null && engine!=null && !forceSync) rememberPosition()
                    info=fresh
                    if(!isVideo) store.updateSavedName(input,fresh.nickname.ifBlank { fresh.title })
                    val programmeChanged=previous!=null && coordinator.contentChanged(previous.kind,previous.videoId,fresh.kind,fresh.videoId)
                    if(position<0 || forceSync || programmeChanged) position=if(fresh.kind==ContentKind.VOD && !forceSync) store.position(fresh.videoId) else fresh.initialPositionMs
                    val chosen=if(refresh) RecoveryPolicy.refreshed(fresh.streams,previousSource,automatic,engine?.sample()?.bandwidthBps ?: 0,programmeChanged,if(fresh.kind==ContentKind.LIVE)"flv" else "hls")
                        else fresh.streams.firstOrNull { it.id==savedSourceId } ?: AdaptivePolicy.chooseInitial(fresh.streams,0,if(fresh.kind==ContentKind.LIVE)"flv" else "hls")
                    if(chosen==null) { showError("原清晰度已不可用，请重新选择清晰度。"); return@fold }
                    if(!refresh || programmeChanged) { failed.clear(); liveReconnect.reset(); coordinator.resetRecovery() }
                    diagnostics.record("loaded kind=${fresh.kind} room=${fresh.id} video=${fresh.videoId} variants=${fresh.streams.size}")
                    startSource(chosen,position)
                },onFailure={ error -> diagnostics.record("metadata: ${error.message}"); if(error is RoomUnavailableException) stopUnavailable(error) else showError(error.message ?: "取流失败，请重试") })
            }
        }
    }
    private fun startSource(source:StreamVariant,startMs:Long) {
        cancelSeek()
        val room=info ?: return
        if(!foreground || terminalRoom) return
        pausedEndpointEnded=false
        val target=coordinator.target(source,room.kind,startMs)
        recoveryTicket++; recoveryPending=false; refreshingToken=false; current=source; position=target.positionMs
        lastSwitch=SystemClock.elapsedRealtime(); readySince=0; startupHasOutput=false
        coordinator.sourceOpened(lastSwitch)
        val playback=engine ?: PlaybackEngine(this,{ state->onPlayerState(state) },{ error->
            diagnostics.record("player error=${error.errorCodeName}: ${error.message}; ${error.cause?.message}")
            var cause:Throwable?=error; var status=0
            repeat(8) { val item=cause; if(item is HttpDataSource.InvalidResponseCodeException) status=item.responseCode; cause=item?.cause }
            val sourceKey=current?.let { it.id+"|"+URI(it.url).rawPath }.orEmpty()
            val auth=(status==401 || status==403) && !loading && !recoveryPending && coordinator.allowAuthRefresh(sourceKey)
            if(auth) lastAuthRefresh=SystemClock.elapsedRealtime()
            recover("播放错误 ${error.errorCodeName}",auth)
        },{ wantsPlay->playIntent=wantsPlay },{ newPosition->position=newPosition; coordinator.intentionalSeek(SystemClock.elapsedRealtime()); if(seekKey==-1) { muteSeekVolume(); releaseSeekVolume() } }).also { engine=it; videoView.player=it.player }
        qualityButton.text="清晰度：${if(automatic) "自动" else source.label}"
        beginLoading("正在播放 ${source.label}…")
        diagnostics.record("source=${source.cdn}/${source.protocol}/${source.label} position=$startMs")
        playback.open(room,source,target.positionMs,target.playWhenReady)
        if(chromeVisible) videoView.showController()
    }
    private fun onPlayerState(state:Int) {
        if(!foreground || terminalRoom) return
        coordinator.phaseChanged(when(state) { Player.STATE_BUFFERING->PlaybackPhase.BUFFERING; Player.STATE_READY->PlaybackPhase.READY; Player.STATE_ENDED->PlaybackPhase.ENDED; else->PlaybackPhase.IDLE },SystemClock.elapsedRealtime())
        when(state) {
            Player.STATE_BUFFERING -> { readySince=0; if(!loading && !recoveryPending) showMessage("正在缓冲…") }
            Player.STATE_READY -> {
                startupHasOutput=true
                if(recoveryPending) { recoveryTicket++; recoveryPending=false; current?.let { failed.remove(it.id) } }
                readySince=if(playIntent) SystemClock.elapsedRealtime() else 0
                transientIndicator.visibility=View.GONE
                if(seekReleasedAt>0 && SystemClock.elapsedRealtime()-seekReleasedAt>=250) restoreSeekVolume()
                if(!loading && !fatalMessage) messagePanel.visibility=View.GONE
                danmaku.setPlaying(engine?.player?.isPlaying==true)
            }
            Player.STATE_ENDED -> if(info?.let { coordinator.afterEnd(it.kind) }==EndAction.REFRESH_ROOM) {
                if(!playIntent) { pausedEndpointEnded=true; return }
                val room=info ?: return
                val stableMs=if(readySince>0) (SystemClock.elapsedRealtime()-readySince).coerceAtLeast(0) else 0
                val cached=current?.let { liveReconnect.allow(room.kind,HuyaSigner.needsRefresh(it,System.currentTimeMillis()),stableMs) } ?: false
                if(room.kind==ContentKind.LIVE && stableMs>=30_000) coordinator.resetRecovery()
                readySince=0
                recover("直播或轮播流已结束，正在更新",forceRefresh=!cached,forceSync=true,cachedCurrent=cached)
            } else {
                info?.let { store.savePosition(it.videoId,0,0) }; showMessage("回放已播放完",fatal=true)
            }
        }
    }
    private fun rememberPosition() {
        engine?.let { position=if(info?.kind==ContentKind.LIVE) 0 else it.player.currentPosition.coerceAtLeast(0) }
    }
    private fun switchSource(source:StreamVariant) { if(terminalRoom) return; rememberPosition(); future?.cancel(true); session.cancelRequests(); generation++; loading=false; failed.clear(); coordinator.resetRecovery(); liveReconnect.reset(); startSource(source,position.coerceAtLeast(0)) }
    private fun recover(reason:String,forceRefresh:Boolean=false,forceSync:Boolean=false,preferLower:Boolean=false,cachedCurrent:Boolean=false) {
        val playback=engine ?: return; val room=info ?: return; val source=current ?: return
        if(!foreground || terminalRoom || loading || recoveryPending) return
        rememberPosition(); if(!cachedCurrent) failed.add(source.id)
        if(!coordinator.beginRecovery()) { showError("多次尝试后仍无法播放。请查看诊断信息，检查网络后重试。"); return }
        val target=if(cachedCurrent) source else if(forceRefresh) null else RecoveryPolicy.next(room.streams,source,failed,automatic,room.kind,position,playIntent,preferLower)?.stream
        recoveryPending=true; val ticket=++recoveryTicket
        val delay=if(cachedCurrent) 500L else (retries*1500L).coerceAtMost(15_000)
        diagnostics.record("recover $retries: $reason; next=${target?.id ?: "refresh"}")
        showMessage("$reason\n正在${if(target!=null) "更换清晰度或线路" else "刷新播放地址"}（$retries/8）…")
        handler.postDelayed({
            if(!foreground || terminalRoom || ticket!=recoveryTicket) return@postDelayed
            recoveryPending=false
            rememberPosition()
            if(target!=null) {
                startCheckedSource(target,position)
            } else {
                loadMetadata(refresh=true,forceSync=forceSync)
            }
        },delay)
    }
    private fun startCheckedSource(target:StreamVariant,startMs:Long) {
        if(!foreground || terminalRoom || loading || recoveryPending) return
        if(info?.kind!=ContentKind.LIVE) { startSource(target,startMs); return }
        recoveryPending=true
        val token=generation; val ticket=++recoveryTicket
        future=executor.submit {
            val result=runCatching { repository.checkRoomAvailable(input) }
            runOnUiThread {
                if(!foreground || terminalRoom || token!=generation || ticket!=recoveryTicket) return@runOnUiThread
                recoveryPending=false
                result.fold(onSuccess={ fresh ->
                    if(fresh.kind!=ContentKind.LIVE) loadMetadata(refresh=true,forceSync=true)
                    else startSource(target,startMs)
                },onFailure={ error ->
                    if(error is RoomUnavailableException) stopUnavailable(error)
                    else { diagnostics.record("room availability: "+error.message); startSource(target,startMs) }
                })
            }
        }
    }
    private fun renewLiveUrl() {
        val before=current ?: return
        if(refreshingToken || loading || !foreground || terminalRoom) return
        refreshingToken=true; lastAuthRefresh=SystemClock.elapsedRealtime(); val token=generation
        future=executor.submit {
            val result=runCatching { repository.loadPlaybackRoom(input) }
            runOnUiThread {
                if(token!=generation || !foreground || current?.id!=before.id) return@runOnUiThread
                refreshingToken=false
                result.fold(onSuccess={ fresh ->
                    val next=fresh.streams.firstOrNull { it.id==before.id }
                    val nativeBefore=PlaybackLeasePolicy.isNativeFlv(before)
                    val canRenew=next!=null && (PlaybackLeasePolicy.canRetainConnection(before,next) || (!nativeBefore && !PlaybackLeasePolicy.isNativeFlv(next)))
                    if(fresh.kind==ContentKind.LIVE && next!=null && canRenew && engine?.renew(next)==true) {
                        info=fresh; current=next; diagnostics.record("renewed live URL without resetting player")
                    } else if(fresh.kind==ContentKind.LIVE && nativeBefore && (next==null || !PlaybackLeasePolicy.isNativeFlv(next))) {
                        // Prefetch failure is not an active media failure. Keep its native contract
                        // and due refresh deadline; the tick retries after the existing 15-second gate.
                        diagnostics.record("native credential refresh unavailable; retaining active connection")
                    } else { rememberPosition(); loadMetadata(refresh=true,forceSync=true) }
                },onFailure={ if(it is RoomUnavailableException) stopUnavailable(it) else diagnostics.record("background URL refresh: ${it.message}") })
            }
        }
    }
    private val tick=object:Runnable {
        override fun run() {
            if(!foreground || terminalRoom) return
            val playback=engine; val room=info; val source=current; val now=SystemClock.elapsedRealtime()
            danmaku.setPlaying(playback?.player?.isPlaying==true)
            if(playback!=null && room!=null && source!=null) {
                if(showStats) stats.text=playback.stats(source,automatic)
                // READY belongs to this source; a nonzero live-window position alone is not output.
                if(playback.player.isPlaying) { startupHasOutput=true; if(readySince<=0) readySince=now }
                val waitingForLiveOutput=room.kind==ContentKind.LIVE && StartupPolicy.waiting(now,lastSwitch,startupHasOutput)
                if(playback.player.playWhenReady && !loading && !recoveryPending && !waitingForLiveOutput) {
                    val bufferStart=coordinator.bufferingSince
                    if(coordinator.frequentStalls(now,lastSwitch)) recover("短时间内多次缓冲",preferLower=true)
                    else if(bufferStart!=null && now-bufferStart>12_000) recover("缓冲时间较长",preferLower=true)
                    else if(playback.player.isPlaying) {
                        val next=AdaptivePolicy.decide(room.streams,source,playback.sample(),lastSwitch,automatic,failed)
                        if(next!=null) { rememberPosition(); startCheckedSource(next,position) }
                    }
                }
                if(room.kind==ContentKind.LIVE && !loading && !recoveryPending && now-lastAuthRefresh>15_000 && HuyaSigner.needsRefresh(source,System.currentTimeMillis())) renewLiveUrl()
                if(playback.player.isPlaying && readySince>0 && now-readySince>120_000) { failed.clear(); coordinator.resetRecovery() }
                if(now-lastSaved>10_000) {
                    lastSaved=now
                    if(room.kind==ContentKind.VOD) store.savePosition(room.videoId,playback.player.currentPosition,playback.player.duration)
                    if(showStats) diagnostics.record(playback.stats(source,automatic))
                }
            }
            handler.postDelayed(this,1000)
        }
    }
    private fun showDiagnostics() {
        cancelSeek()
        val text=TvUi.label(this,diagnostics.recent().ifBlank { "暂无记录" },18f).apply { setPadding(24,16,24,16); setTextIsSelectable(true) }
        val scroll=ScrollView(this).apply { addView(text) }
        val dialog=AlertDialog.Builder(this).setTitle("最近播放信息").setView(scroll).setPositiveButton("关闭",null).create()
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels*0.9f).toInt(),(resources.displayMetrics.heightPixels*0.8f).toInt())
    }
    private fun chooseQuality() {
        cancelSeek()
        val room=info ?: return
        val options=QualityOptions.choices(room.streams)
        val labels=(listOf("自动（自适应画质）")+options.map(QualityOptions::display)).toTypedArray()
        val selected=if(automatic) 0 else options.indexOfFirst { QualityOptions.key(it)==current?.let(QualityOptions::key) }+1
        AlertDialog.Builder(this).setTitle("清晰度").setSingleChoiceItems(labels,selected) { dialog,index ->
            dialog.dismiss(); automatic=index==0
            val chosen=if(automatic) AdaptivePolicy.chooseInitial(room.streams,engine?.sample()?.bandwidthBps ?: 0,if(room.kind==ContentKind.LIVE)"flv" else "hls") else {
                val quality=options[index-1]
                QualityOptions.onLine(room.streams,quality,current?.cdn.orEmpty(),current?.protocol ?: if(room.kind==ContentKind.LIVE)"flv" else "hls")
            }
            switchSource(chosen)
        }.setNegativeButton("取消",null).show()
    }
    private fun chooseLine() {
        cancelSeek()
        val source=current ?: return
        val lines=info?.streams?.filter {QualityOptions.key(it)==QualityOptions.key(source)}.orEmpty()
        AlertDialog.Builder(this).setTitle("当前清晰度的可用线路").setSingleChoiceItems(lines.map { "${it.cdn} / ${it.protocol.uppercase()}" }.toTypedArray(),lines.indexOfFirst { it.id==source.id }) { dialog,index -> dialog.dismiss(); switchSource(lines[index]) }.setNegativeButton("取消",null).show()
    }
    private fun beginLoading(text:String) {
        val wasFatal=fatalMessage
        fatalMessage=false; messagePanel.visibility=View.GONE
        if(wasFatal && chromeVisible) showChrome()
        showMessage(text)
    }
    private fun showMessage(text:String,fatal:Boolean=false) {
        if(!fatal && fatalMessage) return
        if(fatal) {
            cancelSeek(); fatalMessage=true
            transientIndicator.visibility=View.GONE
            message.text=text; retryButton.visibility=View.VISIBLE; messagePanel.visibility=View.VISIBLE
            showChrome(); retryButton.requestFocus()
        } else {
            messagePanel.visibility=View.GONE
            transientStatus.text=text.substringAfterLast('\n').take(40)
            transientIndicator.visibility=if(engine?.player?.playbackState==Player.STATE_READY && !loading) View.GONE else View.VISIBLE
        }
    }
    private fun stopUnavailable(error:RoomUnavailableException) {
        terminalRoom=true; generation++; recoveryTicket++; recoveryPending=false; refreshingToken=false
        future?.cancel(true); session.cancelRequests(); handler.removeCallbacksAndMessages(null)
        danmaku.pause()
        showError(error.message ?: "房间暂不可播放")
    }
    private fun showError(text:String) { loading=false; recoveryTicket++; recoveryPending=false; engine?.player?.stop();danmaku.setPlaying(false);showMessage(text,true) }
    override fun onKeyDown(keyCode:Int,event:KeyEvent):Boolean {
        when(keyCode) {
            KeyEvent.KEYCODE_MENU -> { chooseQuality(); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,KeyEvent.KEYCODE_MEDIA_REWIND -> return true
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,KeyEvent.KEYCODE_MEDIA_PLAY,KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                val player=engine?.player
                playIntent=when(keyCode) { KeyEvent.KEYCODE_MEDIA_PLAY->true; KeyEvent.KEYCODE_MEDIA_PAUSE->false; else->!(player?.playWhenReady ?: playIntent) }
                if(player!=null) player.playWhenReady=playIntent
                if(!playIntent) { cancelSeek(); danmaku.setPlaying(false) }
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> if(!videoView.isControllerFullyVisible) { videoView.showController(); qualityButton.requestFocus(); return true }
        }
        return super.onKeyDown(keyCode,event)
    }
    override fun onSaveInstanceState(outState:Bundle) { rememberPosition(); outState.putLong("position",position); outState.putBoolean("play",playIntent); outState.putBoolean("automatic",automatic); outState.putString("source",current?.id ?: savedSourceId); super.onSaveInstanceState(outState) }
    override fun onPause() { cancelSeek(); super.onPause() }
    override fun onStop() {
        cancelSeek()
        danmaku.pause()
        foreground=false; generation++; recoveryTicket++; recoveryPending=false; loading=false; refreshingToken=false
        handler.removeCallbacksAndMessages(null); future?.cancel(true); session.cancelRequests(); rememberPosition()
        val room=info; val playback=engine
        if(room?.kind==ContentKind.VOD && playback!=null) store.savePosition(room.videoId,position,playback.player.duration)
        videoView.player=null; engine=null; playback?.release()
        super.onStop()
    }
    override fun onDestroy() {danmaku.close();session.close(); executor.shutdownNow(); super.onDestroy() }
}
