package io.github.huyatv.firetv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import io.github.huyatv.firetv.core.Inputs
import io.github.huyatv.firetv.core.VideoInfo
import io.github.huyatv.firetv.data.*
import java.util.concurrent.Executors
import java.util.concurrent.Future

class MainActivity:Activity() {
    private val session=HuyaSession()
    private val repository=HuyaRepository(session::get)
    private val executor=Executors.newSingleThreadExecutor()
    private var future:Future<*>?=null
    private lateinit var store:RoomStore
    private lateinit var body:LinearLayout
    private var status:TextView?=null
    private var generation=0
    private var lastInput="29385237"
    private var catalogueRoom:String?=null
    private var cataloguePage=1
    private var loading=false
    private var firstResume=true

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        store=RoomStore(this)
        lastInput=savedInstanceState?.getString("input") ?: "29385237"
        showHome()
    }
    private fun screen(title:String):LinearLayout {
        val scroll=ScrollView(this).apply { isFillViewport=true; setBackgroundColor(TvUi.background) }
        body=TvUi.column(this).apply { val p=TvUi.dp(this@MainActivity,28); setPadding(p,p,p,p) }
        scroll.addView(body); setContentView(scroll); body.addView(TvUi.title(this,title)); return body
    }
    private fun cancelLoad() { generation++; future?.cancel(true); session.cancelRequests(); loading=false }
    private fun showHome() {
        cancelLoad(); catalogueRoom=null; screen("虎牙 TV")
        body.addView(TvUi.label(this,"直播 · 轮播 · 历史回放     /     自动模式优先流畅",16f))
        val input=EditText(this).apply {
            id=R.id.room_input; isSingleLine=true; textSize=22f; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            hint="房间号 / 虎牙房间链接"; inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions=EditorInfo.IME_ACTION_GO; setText(lastInput); selectAll()
            setPadding(0,TvUi.dp(this@MainActivity,14),0,TvUi.dp(this@MainActivity,14))
        }
        body.addView(input)
        status=TvUi.label(this,"",16f).apply { id=R.id.home_status; setTextColor(Color.rgb(255,190,120)) }
        val actions=TvUi.row(this)
        val open=TvUi.button(this,"进入房间") { validate { openRoom(input.text.toString()) } }.apply { id=R.id.open_room }
        actions.addView(open)
        actions.addView(TvUi.button(this,"查看回放") { validate { val id=Inputs.room(input.text.toString()); lastInput=id; showCatalogue(id,1) } })
        actions.addView(TvUi.button(this,"收藏房间") { validate { val id=Inputs.room(input.text.toString()); store.add(id); lastInput=id; showHome() } })
        actions.addView(TvUi.button(this,"视频链接") { videoDialog() })
        body.addView(actions); body.addView(status); body.addView(TvUi.spacer(this,18))
        body.addView(TvUi.label(this,"收藏的房间",21f))
        val rooms=store.rooms()
        if(rooms.isEmpty()) body.addView(TvUi.label(this,"输入房间号并收藏，便于下次进入。"))
        for(room in rooms) {
            val row=TvUi.row(this)
            row.addView(TvUi.label(this,"${room.name}\n${room.id}").apply { maxLines=2 },LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1f))
            row.addView(TvUi.button(this,"进入") { openRoom(room.id) })
            row.addView(TvUi.button(this,"回放") { showCatalogue(room.id,1) })
            row.addView(TvUi.button(this,"移除") { AlertDialog.Builder(this).setMessage("移除这个收藏的房间？").setNegativeButton("取消",null).setPositiveButton("移除") { _,_->store.remove(room.id); showHome() }.show() })
            body.addView(row)
        }
        body.addView(TvUi.spacer(this,16))
        body.addView(TvUi.label(this,"播放时：菜单键选清晰度；方向键操作；播放/暂停键控制播放。\n这是测试版，可在播放器内查看缓冲、速度与错误信息。",15f))
        input.setOnEditorActionListener { _,action,_->if(action==EditorInfo.IME_ACTION_GO || action==EditorInfo.IME_ACTION_DONE) { validate { openRoom(input.text.toString()) }; true } else false }
        open.requestFocus()
    }
    private fun validate(action:()->Unit) { try { action() } catch(e:Exception) { status?.text=e.message ?: "输入无效，请重试" } }
    private fun openRoom(raw:String) {
        val id=Inputs.room(raw); lastInput=id
        startActivity(Intent(this,PlayerActivity::class.java).putExtra("room",id))
    }
    private fun videoDialog() {
        val input=EditText(this).apply { isSingleLine=true; hint="虎牙视频编号 / 官方视频链接"; inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI }
        val dialog=AlertDialog.Builder(this).setTitle("打开历史回放").setView(input).setNegativeButton("取消",null).setPositiveButton("播放",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            try { val id=Inputs.videoId(input.text.toString()); dialog.dismiss(); startActivity(Intent(this,PlayerActivity::class.java).putExtra("video",id)) } catch(e:Exception) { input.error=e.message }
        } }; dialog.show()
    }
    private fun showCatalogue(id:String,page:Int) {
        cancelLoad(); catalogueRoom=id; cataloguePage=page; val token=generation
        screen("房间 $id · 历史回放")
        val actions=TvUi.row(this)
        actions.addView(TvUi.button(this,"返回收藏") { showHome() })
        actions.addView(TvUi.button(this,"进入直播间") { openRoom(id) })
        actions.addView(TvUi.button(this,"上一页") { showCatalogue(id,page-1) }.apply { isEnabled=page>1 })
        val next=TvUi.button(this,"下一页") { showCatalogue(id,page+1) }.apply { isEnabled=false }
        actions.addView(next); body.addView(actions)
        val message=TvUi.label(this,"正在加载第 $page 页…"); body.addView(message)
        val results=TvUi.column(this); body.addView(results); loading=true
        future=executor.submit {
            val result=runCatching { repository.loadVideos(id,page) }
            runOnUiThread {
                if(generation!=token || isFinishing || isDestroyed) return@runOnUiThread
                loading=false
                result.fold(onSuccess={ videos ->
                    message.text=if(videos.isEmpty()) "这一页没有回放。" else "第 $page 页 · ${videos.size} 条录像"
                    next.isEnabled=videos.isNotEmpty() && page<50
                    videos.forEach { video -> addVideo(results,video) }
                },onFailure={ error ->
                    message.text=error.message ?: "回放加载失败，请重试"
                    results.addView(TvUi.button(this,"重新加载") { showCatalogue(id,page) })
                })
            }
        }
    }
    private fun addVideo(target:LinearLayout,video:VideoInfo) {
        val title=video.title.take(160)+(if(video.date.isNotBlank()) "  ·  ${video.date}" else "")
        target.addView(TvUi.button(this,title) { startActivity(Intent(this,PlayerActivity::class.java).putExtra("video",video.id)) }.apply { maxLines=2 },LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin=TvUi.dp(this@MainActivity,8) })
    }
    override fun onResume() { super.onResume(); if(firstResume) firstResume=false else if(catalogueRoom==null) showHome() else if(loading) showCatalogue(catalogueRoom!!,cataloguePage) }
    override fun onStop() { generation++; future?.cancel(true); session.cancelRequests(); super.onStop() }
    override fun onSaveInstanceState(outState:Bundle) { if(catalogueRoom==null) lastInput=findViewById<EditText>(R.id.room_input)?.text?.toString() ?: lastInput; outState.putString("input",lastInput); super.onSaveInstanceState(outState) }
    @Deprecated("Legacy TV remote back dispatch") override fun onBackPressed() { if(catalogueRoom!=null) showHome() else super.onBackPressed() }
    override fun onDestroy() { cancelLoad(); session.close(); executor.shutdownNow(); super.onDestroy() }
}
