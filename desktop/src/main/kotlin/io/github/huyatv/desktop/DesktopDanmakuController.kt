package io.github.huyatv.desktop

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.*
import java.io.Closeable
import java.nio.file.*

interface DesktopBulletView {
    fun configure(density:DanmakuDensity,area:DanmakuArea)
    fun setRunning(running:Boolean)
    fun offer(message:DanmakuMessage)
    fun clear()
}

/** Socket failures are kept entirely separate from media recovery. Call on the UI thread. */
class DesktopDanmakuController(stateDir:Path,private val view:DesktopBulletView,
    private val factory:(String,(DanmakuMessage)->Unit,(String)->Unit)->DanmakuFeed={id,received,status->HuyaDanmakuClient(id,received,status)},
    private val dispatch:((()->Unit)->Unit)={it()},private val changed:()->Unit={}):Closeable {
    private val file=stateDir.resolve("danmaku.json")
    private val settings=runCatching {JsonParser.parseString(Files.readString(file)).asJsonObject}.getOrDefault(JsonObject())
    var enabled=false;private set
    var density=DanmakuDensity.entries.firstOrNull {it.name==runCatching {settings["density"].asString}.getOrNull()} ?: DanmakuDensity.SPARSE;private set
    var area=DanmakuArea.entries.firstOrNull {it.name==runCatching {settings["area"].asString}.getOrNull()} ?: DanmakuArea.TOP;private set
    var status="弹幕默认关闭";private set
    private var room:String?=null
    private var foreground=false
    private var playing=false
    private var closed=false
    private var generation=0L
    private var feed:DanmakuFeed?=null
    init {view.configure(density,area);view.setRunning(false)}
    fun resume(roomId:String?) {
        if(closed)return
        if(room!=roomId)disconnect()
        room=roomId;foreground=true
        if(room==null && enabled) {enabled=false;status="该历史回放暂未提供可用的历史弹幕"}
        connect();changed()
    }
    fun pause() {if(closed)return;foreground=false;disconnect()}
    fun setEnabled(value:Boolean) {
        if(closed)return
        if(value && room==null) {status="该历史回放暂未提供可用的历史弹幕";changed();return}
        enabled=value
        if(value)connect() else {disconnect();status="弹幕已关闭"}
        changed()
    }
    fun configure(newDensity:DanmakuDensity,newArea:DanmakuArea) {
        if(closed)return
        density=newDensity;area=newArea
        val json=JsonObject().apply {addProperty("density",density.name);addProperty("area",area.name)}
        runCatching {writeDesktopJson(file,json.toString())}.onFailure {status="弹幕设置未能保存"}
        view.configure(density,area);changed()
    }
    fun setPlaying(value:Boolean) {
        if(closed || playing==value)return
        playing=value
        if(value)connect() else {view.setRunning(false);view.clear()}
    }
    private fun connect() {
        val id=room
        val active=enabled && foreground && id!=null && !closed
        view.setRunning(active && playing)
        if(!active || feed!=null)return
        val token=++generation
        status="正在连接弹幕…"
        try {
            feed=factory(id,{message->dispatch {if(token==generation && enabled && foreground && playing && !closed)view.offer(message)}},
                {text->dispatch {if(token==generation && !closed) {status=text;changed()}}})
        } catch(_:Exception) {status="弹幕暂时无法连接，可关闭后重新开启";changed()}
    }
    private fun disconnect() {
        generation++;val before=feed;feed=null
        runCatching {before?.close()};view.setRunning(false);view.clear()
    }
    override fun close() {if(closed)return;closed=true;foreground=false;disconnect()}
}
