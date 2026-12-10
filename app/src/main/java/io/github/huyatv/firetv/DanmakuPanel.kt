package io.github.huyatv.firetv

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import io.github.huyatv.firetv.core.*
import io.github.huyatv.firetv.data.*
import java.io.Closeable

class DanmakuPanel internal constructor(private val context:Context,private val overlay:DanmakuOverlay,private val changed:()->Unit,
    private val factory:(String,(DanmakuMessage)->Unit,(String)->Unit)->DanmakuFeed):Closeable {
    constructor(context:Context,overlay:DanmakuOverlay,changed:()->Unit):this(context,overlay,changed,{id,message,status->HuyaDanmakuClient(id,message,status)})
    private val prefs=context.getSharedPreferences("huya_danmaku",Context.MODE_PRIVATE)
    private val handler=Handler(Looper.getMainLooper())
    private var token=0
    private var room:String?=null
    private var foreground=false
    private var feed:DanmakuFeed?=null
    // Deliberately not persisted: every newly opened player starts without danmaku.
    var enabled=false;private set
    var density=DanmakuDensity.entries.firstOrNull {it.name==prefs.getString("density","")} ?: DanmakuDensity.SPARSE;private set
    var area=DanmakuArea.entries.firstOrNull {it.name==prefs.getString("area","")} ?: DanmakuArea.TOP;private set
    var status="弹幕默认关闭";private set
    init {overlay.configure(density,area);overlay.visibility=View.GONE}
    fun resume(roomId:String?) {room=roomId;foreground=true;connect()}
    fun pause() {foreground=false;disconnect();overlay.running=false}
    fun setEnabled(value:Boolean) {
        if(value && room==null) {status="该历史回放暂未提供可用的历史弹幕";changed();return}
        enabled=value
        if(!value) {disconnect();overlay.running=false;status="弹幕已关闭"}else connect()
        changed()
    }
    fun configure(newDensity:DanmakuDensity,newArea:DanmakuArea) {
        density=newDensity;area=newArea
        prefs.edit().putString("density",density.name).putString("area",area.name).apply()
        overlay.configure(density,area);changed()
    }
    fun setPlaying(playing:Boolean) {overlay.running=enabled && foreground && playing}
    private fun connect() {
        overlay.visibility=if(enabled)View.VISIBLE else View.GONE
        if(!enabled || !foreground || room==null || feed!=null)return
        val generation=++token
        feed=factory(room!!,{message->handler.post {if(generation==token && enabled && foreground)overlay.offer(message)}},
            {text->handler.post {if(generation==token && enabled && foreground) {status=text;changed()}}})
    }
    private fun disconnect() {token++;feed?.close();feed=null;handler.removeCallbacksAndMessages(null);overlay.clear();overlay.visibility=View.GONE}
    fun show(activity:Activity) {
        val entries=arrayOf(if(enabled)"关闭弹幕"else"开启弹幕","密度：${density.title}","位置：${area.title}")
        AlertDialog.Builder(activity).setTitle("弹幕 · $status").setItems(entries) {_,index->when(index) {
            0->{setEnabled(!enabled);if(!enabled && room==null)Toast.makeText(context,status,Toast.LENGTH_LONG).show()}
            1->AlertDialog.Builder(activity).setTitle("弹幕密度").setSingleChoiceItems(DanmakuDensity.entries.map {it.title}.toTypedArray(),density.ordinal) {dialog,which->configure(DanmakuDensity.entries[which],area);dialog.dismiss()}.setNegativeButton("取消",null).show()
            2->AlertDialog.Builder(activity).setTitle("弹幕位置").setSingleChoiceItems(DanmakuArea.entries.map {it.title}.toTypedArray(),area.ordinal) {dialog,which->configure(density,DanmakuArea.entries[which]);dialog.dismiss()}.setNegativeButton("取消",null).show()
        }}.setNegativeButton("关闭",null).show()
    }
    override fun close() {pause()}
}
