package io.github.huyatv.firetv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.view.Gravity
import android.view.View
import android.view.KeyEvent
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
    private val executor=Executors.newFixedThreadPool(2)
    private val pending=mutableListOf<Future<*>>()
    private val images=CoverImages()
    private val metadata=mutableMapOf<String,Pair<Long,RoomPresentation>>()
    private lateinit var cloud:CloudFavorites
    private lateinit var account:AccountPanel
    private var homePage=0
    private var entryExpanded=false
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
    private lateinit var updater:io.github.huyatv.firetv.updates.UpdateUi

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        updater=io.github.huyatv.firetv.updates.UpdateUi(this)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        store=RoomStore(this)
        cloud=CloudFavorites(this)
        account=AccountPanel(this,cloud) { if(catalogueRoom==null && !isFinishing) { lastInput=findViewById<EditText>(R.id.room_input)?.text?.toString() ?: lastInput;showHome() } }
        lastInput=savedInstanceState?.getString("input") ?: "29385237"
        showHome()
    }
    private fun screen(title:String):LinearLayout {
        val scroll=ScrollView(this).apply {isFillViewport=true;clipToPadding=false;background=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,intArrayOf(0xff101c30.toInt(),0xff080f1c.toInt()))}
        body=TvUi.column(this).apply {val p=TvUi.dp(this@MainActivity,30);setPadding(p,TvUi.dp(this@MainActivity,20),p,TvUi.dp(this@MainActivity,20))}
        scroll.addView(body);setContentView(scroll)
        val brand=TvUi.row(this)
        brand.addView(ImageView(this).apply {setImageResource(R.mipmap.ic_launcher)},LinearLayout.LayoutParams(TvUi.dp(this,48),TvUi.dp(this,48)).apply {marginEnd=TvUi.dp(this@MainActivity,12)})
        val identity=TvUi.column(this)
        identity.addView(TvUi.label(this,title,25f).apply {setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL))})
        identity.addView(TvUi.label(this,"直播与回放，回到喜欢的频道",12f).apply {setTextColor(0xff8295b3.toInt())})
        brand.addView(identity,LinearLayout.LayoutParams(0,-2,1f))
        brand.addView(TvUi.button(this,account.label()) {account.show()}.apply {maxWidth=TvUi.dp(this@MainActivity,210);maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END;contentDescription="虎牙账号，${account.label()}"})
        body.addView(brand);return body
    }
    private fun cancelLoad() { generation++; future?.cancel(true);pending.forEach {it.cancel(true)};pending.clear();session.cancelRequests();loading=false }
    private fun showHome() {
        cancelLoad(); catalogueRoom=null; screen("虎牙 TV")
        val search=TvUi.row(this).apply {setPadding(TvUi.dp(this@MainActivity,12),TvUi.dp(this@MainActivity,8),TvUi.dp(this@MainActivity,6),TvUi.dp(this@MainActivity,8));background=TvUi.rounded(this@MainActivity,0xff142137.toInt());visibility=if(entryExpanded) View.VISIBLE else View.GONE}
        val input=EditText(this).apply {
            id=R.id.room_input; isSingleLine=true; textSize=17f; setTextColor(Color.WHITE); setHintTextColor(0xff8192ac.toInt())
            hint="房间号 / 虎牙房间链接"; inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions=EditorInfo.IME_ACTION_GO; setText(lastInput); selectAll()
            background=TvUi.rounded(this@MainActivity,0xff101b30.toInt())
            setPadding(TvUi.dp(this@MainActivity,16),TvUi.dp(this@MainActivity,10),TvUi.dp(this@MainActivity,16),TvUi.dp(this@MainActivity,10))
        }
        search.addView(input,LinearLayout.LayoutParams(0,TvUi.dp(this,48),1f).apply {marginEnd=TvUi.dp(this@MainActivity,12)})
        status=TvUi.label(this,"",16f).apply {id=R.id.home_status;setTextColor(Color.rgb(255,190,120));visibility=View.GONE}
        val actions=TvUi.row(this)
        val open=TvUi.button(this,"进入房间") { validate { openRoom(input.text.toString()) } }.apply { id=R.id.open_room }
        actions.addView(open)
        actions.addView(TvUi.button(this,"回放") { validate { val id=Inputs.room(input.text.toString());lastInput=id;showCatalogue(id,1) } })
        actions.addView(TvUi.button(this,if(account.isSignedIn())"收藏并同步"else"收藏") {validate {val id=Inputs.room(input.text.toString());lastInput=id;account.addFavorite(id)}})
        actions.addView(TvUi.button(this,"更多") { AlertDialog.Builder(this).setItems(arrayOf("打开视频链接","刷新房间封面","同步虎牙关注")) { _,which -> when(which) {0->videoDialog();1->{metadata.clear();showHome()};2->account.synchronize()} }.show() })
        search.addView(actions)
        val rooms=account.visibleRooms()
        body.addView(TvUi.spacer(this,20))
        val heading=TvUi.row(this)
        val section=TvUi.row(this)
        section.addView(TvUi.label(this,"我的收藏",24f).apply {setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL))})
        section.addView(TvUi.label(this,"${rooms.size}",12f).apply {setTextColor(0xffffbc68.toInt());gravity=Gravity.CENTER;background=TvUi.rounded(this@MainActivity,0xff283044.toInt());setPadding(TvUi.dp(this@MainActivity,9),TvUi.dp(this@MainActivity,3),TvUi.dp(this@MainActivity,9),TvUi.dp(this@MainActivity,3))},LinearLayout.LayoutParams(-2,-2).apply {marginStart=TvUi.dp(this@MainActivity,10)})
        heading.addView(section,LinearLayout.LayoutParams(0,-2,1f))
        heading.addView(TvUi.button(this,"添加房间") {entryExpanded=!entryExpanded;search.visibility=if(entryExpanded) View.VISIBLE else View.GONE;if(entryExpanded)input.requestFocus()})
        heading.addView(TvUi.button(this,"同步收藏") {account.synchronize()}.apply {id=R.id.sync_favorites;isEnabled=!account.isSynchronizing();contentDescription="手动同步虎牙收藏"})
        heading.addView(TvUi.button(this,"检查更新") {updater.show()}.apply {updater.bind(this)})
        body.addView(heading)
        body.addView(TvUi.label(this,account.syncStatus(),12f).apply {setTextColor(if(account.isSynchronizing())0xffffbc68.toInt()else 0xff91a3bc.toInt())})
        body.addView(TvUi.spacer(this,8));body.addView(search);body.addView(status)
        if(rooms.isEmpty()) body.addView(TvUi.label(this,"还没有收藏，先添加一个喜欢的房间。"))
        val pages=((rooms.size+17)/18).coerceAtLeast(1);homePage=homePage.coerceIn(0,pages-1)
        val cards=rooms.drop(homePage*18).take(18).map { room ->
            CoverCard(this,room.name,"房间 ${room.id}") { openRoom(room.id) }.apply {
                setOnLongClickListener { roomMenu(room);true }
                setOnKeyListener { _,key,event -> if(key==KeyEvent.KEYCODE_MENU && event.action==KeyEvent.ACTION_UP) {roomMenu(room);true}else key==KeyEvent.KEYCODE_MENU }
                hydrate(this,room,generation)
            }
        }
        matrix(body,cards)
        if(pages>1) {
            val pager=TvUi.row(this)
            pager.addView(TvUi.button(this,"上一页") {homePage--;showHome()}.apply {isEnabled=homePage>0})
            pager.addView(TvUi.label(this,"${homePage+1} / $pages",14f))
            pager.addView(TvUi.button(this,"下一页") {homePage++;showHome()}.apply {isEnabled=homePage+1<pages});body.addView(pager)
        }
        body.addView(TvUi.spacer(this,14));body.addView(TvUi.label(this,"方向键选择    确定播放    长按或菜单键：回放、删除与同步",11f).apply {setTextColor(0xff7186a5.toInt())})
        input.setOnEditorActionListener { _,action,_->if(action==EditorInfo.IME_ACTION_GO || action==EditorInfo.IME_ACTION_DONE) { validate { openRoom(input.text.toString()) }; true } else false }
        (cards.firstOrNull() ?: open).requestFocus()
    }
    private fun matrix(target:LinearLayout,cards:List<CoverCard>) {
        val columns=if(resources.configuration.screenWidthDp>=720)3 else 2
        cards.chunked(columns).forEach { chunk ->
            val row=TvUi.row(this)
            chunk.forEach { card -> row.addView(card,LinearLayout.LayoutParams(0,-2,1f).apply {setMargins(TvUi.dp(this@MainActivity,5),TvUi.dp(this@MainActivity,10),TvUi.dp(this@MainActivity,5),TvUi.dp(this@MainActivity,4))}) }
            repeat(columns-chunk.size) {row.addView(View(this),LinearLayout.LayoutParams(0,1,1f))};target.addView(row)
        }
    }
    private fun roomMenu(room:SavedRoom) {
        val choices=mutableListOf<Pair<String,()->Unit>>()
        choices+="进入直播间" to {openRoom(room.id)}
        choices+="查看历史回放" to {showCatalogue(room.id,1)}
        choices+="从本机删除" to {account.deleteLocal(room)}
        if(account.isSignedIn()) {
            if(account.isFollowed(room.id))choices+="取消虎牙关注并删除" to {
                AlertDialog.Builder(this).setTitle("取消关注 ${room.name}？").setMessage("将同步取消虎牙账号中的关注，并从本机移除。网络失败时保留待同步操作。")
                    .setNegativeButton("取消",null).setPositiveButton("取消关注并删除") {_,_->account.removeFollowing(room)}.show()
            }
            choices+="收藏并同步虎牙" to {account.addFavorite(room.id,room.name)}
            choices+="仅保存在本机" to {account.addFavorite(room.id,room.name,true)}
        }
        AlertDialog.Builder(this).setTitle(room.name).setItems(choices.map {it.first}.toTypedArray()) {_,which->choices[which].second()}.show()
    }
    private fun hydrate(card:CoverCard,room:SavedRoom,token:Int) {
        fun present(data:RoomPresentation) {card.update(data.name,data.title.ifBlank {"房间 ${room.id}"},data.state);images.load(card.image,data.cover);store.updateSavedName(room.id,data.name)}
        metadata[room.id]?.takeIf {android.os.SystemClock.elapsedRealtime()-it.first<60_000}?.let {present(it.second);return}
        pending+=executor.submit {
            if(token!=generation)return@submit
            val result=runCatching {RoomPresentation.parse(room.id,session.get("https://mp.huya.com/cache.php?m=Live&do=profileRoom&roomid=${room.id}"))}
            runOnUiThread {if(token==generation && !isDestroyed)result.onSuccess {metadata[room.id]=android.os.SystemClock.elapsedRealtime() to it;present(it)}}
        }
    }
    private fun validate(action:()->Unit) {try {action()}catch(e:Exception) {status?.text=e.message ?: "输入无效，请重试";status?.visibility=View.VISIBLE}}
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
                    val cards=videos.map { video -> CoverCard(this,video.title,video.date.ifBlank {"历史回放"}) {startActivity(Intent(this,PlayerActivity::class.java).putExtra("video",video.id))}.apply {images.load(image,video.cover)} }
                    matrix(results,cards)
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
    override fun onResume() { super.onResume(); if(firstResume) firstResume=false else if(catalogueRoom==null) showHome() else if(loading) showCatalogue(catalogueRoom!!,cataloguePage);account.onForeground();updater.start() }
    override fun onPause() {updater.stop();super.onPause()}
    override fun onStop() {val interrupted=loading;cancelLoad();loading=interrupted;account.onBackground();super.onStop() }
    override fun onSaveInstanceState(outState:Bundle) { if(catalogueRoom==null) lastInput=findViewById<EditText>(R.id.room_input)?.text?.toString() ?: lastInput; outState.putString("input",lastInput); super.onSaveInstanceState(outState) }
    @Deprecated("Legacy TV remote back dispatch") override fun onBackPressed() {if(catalogueRoom!=null)showHome()else if(entryExpanded){entryExpanded=false;showHome()}else super.onBackPressed()}
    override fun onDestroy() {updater.close();cancelLoad();account.close();images.close();session.close();executor.shutdownNow();super.onDestroy() }
}
