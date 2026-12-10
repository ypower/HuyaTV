package io.github.huyatv.firetv

import android.app.Activity
import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import io.github.huyatv.firetv.data.*
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService

class AccountPanel internal constructor(private val activity:Activity,private val cloud:CloudFavorites,private val vault:AccountStore,
    private val client:AccountService,private val executor:ExecutorService,private val changed:()->Unit):Closeable {
    private data class Dependencies(val vault:AccountStore,val client:AccountService)
    private constructor(activity:Activity,cloud:CloudFavorites,deps:Dependencies,changed:()->Unit):this(activity,cloud,deps.vault,deps.client,Executors.newSingleThreadExecutor(),changed)
    constructor(activity:Activity,cloud:CloudFavorites,changed:()->Unit):this(activity,cloud,dependencies(activity),changed)
    companion object {
        private fun dependencies(activity:Activity):Dependencies {
            val vault=AccountVault(activity)
            return Dependencies(vault,HuyaAccountClient(runCatching {vault.readCookies()}.getOrDefault(""),vault::writeCookies))
        }
    }
    private class SessionExpired:IllegalStateException("登录已过期，请重新扫码")
    private val stored=runCatching {vault.readCookies()}.getOrDefault("")
    private val local=RoomStore(activity)
    private val changes=FavoriteChanges(activity)
    private val synchronizer=FavoritesSynchronizer(client,local,cloud,changes)
    private val handler=Handler(Looper.getMainLooper())
    private val qrHandler=Handler(Looper.getMainLooper())
    private var hasLogin=stored.isNotBlank() && vault.uid().isNotBlank()
    private var account:HuyaAccount?=null
    @Volatile private var ticket=0
    private var qrTicket=0
    private var busy=false
    @Volatile private var closed=false
    private var retriesLeft=0
    private var lastSync=-60_000L
    private var syncText=if(hasLogin) "已登录，正在准备同步收藏" else "扫码登录，自动同步你的虎牙收藏"
    private var qrDialog:AlertDialog?=null
    private fun displayName(value:String)=value.takeUnless {it.isBlank() || it.matches(Regex("(?i)hy_\\d+")) || it.all(Char::isDigit)} ?: "虎牙用户"
    fun label()=if(hasLogin) displayName(account?.nickname ?: vault.nickname()) else "扫码登录"
    fun syncStatus()=syncText
    fun isSignedIn()=hasLogin
    fun isSynchronizing()=busy
    private fun owner()=account?.uid ?: vault.uid()
    private fun displayOwner()=cloud.owner().ifBlank {owner()}
    fun visibleRooms()=changes.visible(displayOwner(),cloud.rooms()+local.rooms())
    fun isFollowed(roomId:String):Boolean {
        val id=changes.canonical(owner(),roomId)
        return changes.pending(owner()).lastOrNull {changes.canonical(owner(),it.room.id)==id}?.following ?: cloud.rooms().any {it.id==id}
    }
    fun onForeground() {if(hasLogin && (SystemClock.elapsedRealtime()-lastSync>60_000 || changes.pending(owner()).isNotEmpty())) {retriesLeft=3;synchronize(true)}}
    fun addFavorite(id:String,name:String="",onlyLocal:Boolean=false) {
        local.add(id,name);val scope=if(hasLogin)owner()else displayOwner()
        changes.show(scope,id)
        changes.setPrivate(scope,id,onlyLocal)
        if(onlyLocal) {changes.cancelAddition(scope,id);changes.link(scope,id,false)}
        else if(hasLogin)changes.enqueue(scope,local.rooms().first {it.id==id},true)
        syncText=if(hasLogin && !onlyLocal)"收藏已保存在本机，正在同步虎牙…"else"已保存在本机"
        changed()
        if(hasLogin && !onlyLocal) {retriesLeft=3;synchronize(true)}
    }
    fun deleteLocal(room:SavedRoom) {
        val scope=displayOwner()
        local.remove(room.id);changes.hide(scope,room.id);changes.cancelAddition(scope,room.id);changes.link(scope,room.id,false)
        syncText="已从本机删除，虎牙账号关注保持不变";changed()
    }
    fun removeFollowing(room:SavedRoom) {
        if(!hasLogin) {showQr();return}
        local.remove(room.id);changes.setPrivate(owner(),room.id,false);changes.link(owner(),room.id,false)
        changes.enqueue(owner(),room,false)
        syncText="正在取消虎牙关注…";changed();retriesLeft=3;synchronize(true)
    }
    fun onBackground() {ticket++;qrTicket++;busy=false;handler.removeCallbacksAndMessages(null);qrHandler.removeCallbacksAndMessages(null);qrDialog?.dismiss();client.cancelRequests()}
    fun show() {
        if(!hasLogin) {showQr();return}
        AlertDialog.Builder(activity).setTitle(label()).setItems(arrayOf("双向同步收藏","恢复本机隐藏的关注","重新扫码登录","退出账号")) { _,which ->
            when(which) {0->synchronize();1->{changes.clearHidden(displayOwner());changed()};2->showQr();3->{
                ticket++;busy=false;client.cancelRequests();hasLogin=false;account=null;vault.clear();cloud.clear();syncText="已退出账号，本地收藏仍然保留";changed()
                executor.submit {runCatching {client.logout()}}
            }}
        }.setNegativeButton("关闭",null).show()
    }
    private fun notify(text:String) {if(!closed && !activity.isFinishing)Toast.makeText(activity,text,Toast.LENGTH_LONG).show()}
    fun synchronize(quiet:Boolean=false) {
        if(!hasLogin) {showQr();return};if(busy || closed)return
        if(!quiet) {retriesLeft=3;changes.enqueueLocal(owner(),local.rooms())}
        busy=true;val token=++ticket
        syncText="正在同步虎牙收藏…";changed()
        if(!quiet)notify("正在同步虎牙关注…")
        executor.submit {
            val result=runCatching {
                val user=client.checkAccount() ?: throw SessionExpired()
                user to synchronizer.load(user.uid) {closed || token!=ticket}
            }
            handler.post {
                if(closed || token!=ticket)return@post
                busy=false
                result.fold(onSuccess={ (user,snapshot) ->
                    account=user
                    hasLogin=true
                    vault.rememberAccount(user.uid,user.nickname)
                    synchronizer.commit(snapshot)
                    lastSync=SystemClock.elapsedRealtime()
                    val pending=changes.pending(user.uid).size
                    syncText=if(pending==0)"已双向同步 ${snapshot.follows.size} 个虎牙关注"else"$pending 项更改等待同步，本机操作已保留"
                    changed();if(!quiet)notify(syncText)
                    retryPending()
                },onFailure={error->
                    syncText=if(error is SessionExpired) "登录已过期，请重新扫码" else "同步未完成，可点击“同步收藏”重试"
                    if(error is SessionExpired) {hasLogin=false;account=null;vault.clear()}
                    changed()
                    if(!quiet)notify(error.message ?: "同步失败，请稍后重试")
                    retryPending()
                })
            }
        }
    }
    private fun retryPending() {
        if(!hasLogin || closed || changes.pending(owner()).isEmpty() || retriesLeft<=0)return
        retriesLeft--
        handler.postDelayed({if(!closed && hasLogin)synchronize(true)},(3-retriesLeft)*5000L)
    }
    private fun showQr() {
        qrDialog?.dismiss();busy=false;ticket++
        val token=++qrTicket
        val content=TvUi.column(activity).apply {gravity=Gravity.CENTER;setPadding(28,20,28,20)}
        val image=ImageView(activity).apply {scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="虎牙扫码登录二维码"}
        content.addView(image,LinearLayout.LayoutParams(TvUi.dp(activity,240),TvUi.dp(activity,240)))
        val status=TvUi.label(activity,"正在获取虎牙二维码…",16f).apply {gravity=Gravity.CENTER;maxWidth=TvUi.dp(activity,440)}
        content.addView(status)
        val dialog=AlertDialog.Builder(activity).setTitle("扫码登录虎牙").setView(content)
            .setNegativeButton("取消",null).setNeutralButton("刷新二维码",null).create()
        qrDialog=dialog
        dialog.setOnDismissListener {if(qrDialog===dialog) {qrDialog=null;qrTicket++;qrHandler.removeCallbacksAndMessages(null)}}
        dialog.show();dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {showQr()}
        executor.submit {
            val challenge=runCatching {client.createQrLogin()}
            qrHandler.post {
                if(closed || token!=qrTicket || !dialog.isShowing)return@post
                challenge.fold(onSuccess={qr->
                    image.setImageBitmap(BitmapFactory.decodeByteArray(qr.imageBytes,0,qr.imageBytes.size))
                    status.text="请用虎牙 APP 扫一扫，并在手机上确认登录。"
                    poll(qr.id,token,dialog,status,0)
                },onFailure={status.text=it.message ?: "二维码获取失败，请刷新重试"})
            }
        }
    }
    private fun poll(id:String,token:Int,dialog:AlertDialog,status:android.widget.TextView,count:Int) {
        if(count>=200) {status.text="二维码已超时，请刷新二维码。";return}
        qrHandler.postDelayed({
            if(closed || token!=qrTicket || !dialog.isShowing)return@postDelayed
            executor.submit {
                val result=runCatching {client.pollQrLogin(id)}
                qrHandler.post {
                    if(closed || token!=qrTicket || !dialog.isShowing)return@post
                    result.fold(onSuccess={response->
                        val user=response.account
                        if(user!=null) {
                            if(cloud.owner().isNotBlank() && cloud.owner()!=user.uid)cloud.clear()
                            account=user
                            hasLogin=true
                            vault.rememberAccount(user.uid,user.nickname)
                            qrDialog=null;qrTicket++;qrHandler.removeCallbacksAndMessages(null)
                            lastSync=-60_000L
                            dialog.dismiss();changed();notify("登录成功，正在同步关注…");retriesLeft=3;synchronize(true)
                        } else {
                            status.text=response.message
                            if(response.stage in listOf(0,1,2,3,4))poll(id,token,dialog,status,count+1)
                        }
                    },onFailure={status.text=it.message ?: "登录连接失败，请刷新二维码"})
                }
            }
        },1500)
    }
    override fun close() {closed=true;onBackground();client.close();executor.shutdownNow()}
}
