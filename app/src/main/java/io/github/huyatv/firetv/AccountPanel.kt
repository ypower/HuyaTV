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

class AccountPanel(private val activity:Activity,private val cloud:CloudFavorites,private val changed:()->Unit):Closeable {
    private class SessionExpired:IllegalStateException("登录已过期，请重新扫码")
    private val vault=AccountVault(activity)
    private val stored=runCatching {vault.readCookies()}.getOrDefault("")
    private val client=HuyaAccountClient(stored,vault::writeCookies)
    private val executor=Executors.newSingleThreadExecutor()
    private val handler=Handler(Looper.getMainLooper())
    private var hasLogin=stored.isNotBlank() && vault.uid().isNotBlank()
    private var account:HuyaAccount?=null
    private var ticket=0
    private var busy=false
    private var closed=false
    private var lastSync=-60_000L
    private var qrDialog:AlertDialog?=null
    fun label()=if(hasLogin) account?.nickname?.ifBlank {"虎牙账号"} ?: vault.nickname().ifBlank {"虎牙账号"} else "扫码登录"
    fun onForeground() {if(hasLogin && SystemClock.elapsedRealtime()-lastSync>60_000)synchronize(true)}
    fun onBackground() {ticket++;busy=false;handler.removeCallbacksAndMessages(null);qrDialog?.dismiss();client.cancelRequests()}
    fun show() {
        if(!hasLogin) {showQr();return}
        AlertDialog.Builder(activity).setTitle(label()).setItems(arrayOf("同步虎牙关注","重新扫码登录","退出账号")) { _,which ->
            when(which) {0->synchronize();1->showQr();2->{
                ticket++;busy=false;client.cancelRequests();hasLogin=false;account=null;vault.clear();cloud.clear();changed()
                executor.submit {runCatching {client.logout()}}
            }}
        }.setNegativeButton("关闭",null).show()
    }
    private fun notify(text:String) {if(!closed && !activity.isFinishing)Toast.makeText(activity,text,Toast.LENGTH_LONG).show()}
    fun synchronize(quiet:Boolean=false) {
        if(!hasLogin) {showQr();return};if(busy || closed)return
        busy=true;val token=++ticket;lastSync=SystemClock.elapsedRealtime()
        if(!quiet)notify("正在同步虎牙关注…")
        executor.submit {
            val result=runCatching {
                val user=client.checkAccount() ?: throw SessionExpired()
                user to client.fetchFollowing()
            }
            handler.post {
                if(closed || token!=ticket)return@post
                busy=false
                result.fold(onSuccess={ (user,follows) ->
                    account=user
                    hasLogin=true
                    vault.rememberAccount(user.uid,user.nickname)
                    cloud.replace(user.uid,follows.map {SavedRoom(it.roomId,it.nickname.ifBlank {it.title}.ifBlank {it.roomId})})
                    changed();if(!quiet)notify("已同步 ${follows.size} 个虎牙关注")
                },onFailure={error->
                    if(error is SessionExpired) {hasLogin=false;account=null;vault.clear();changed()}
                    if(!quiet)notify(error.message ?: "同步失败，请稍后重试")
                })
            }
        }
    }
    private fun showQr() {
        qrDialog?.dismiss();busy=false
        val token=++ticket
        val content=TvUi.column(activity).apply {gravity=Gravity.CENTER;setPadding(28,20,28,20)}
        val image=ImageView(activity).apply {scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription="虎牙扫码登录二维码"}
        content.addView(image,LinearLayout.LayoutParams(TvUi.dp(activity,240),TvUi.dp(activity,240)))
        val status=TvUi.label(activity,"正在获取虎牙二维码…",16f).apply {gravity=Gravity.CENTER;maxWidth=TvUi.dp(activity,440)}
        content.addView(status)
        val dialog=AlertDialog.Builder(activity).setTitle("扫码登录虎牙").setView(content)
            .setNegativeButton("取消",null).setNeutralButton("刷新二维码",null).create()
        qrDialog=dialog
        dialog.setOnDismissListener {if(qrDialog===dialog) {qrDialog=null;ticket++;handler.removeCallbacksAndMessages(null);client.cancelRequests()}}
        dialog.show();dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {showQr()}
        executor.submit {
            val challenge=runCatching {client.createQrLogin()}
            handler.post {
                if(closed || token!=ticket || !dialog.isShowing)return@post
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
        handler.postDelayed({
            if(closed || token!=ticket || !dialog.isShowing)return@postDelayed
            executor.submit {
                val result=runCatching {client.pollQrLogin(id)}
                handler.post {
                    if(closed || token!=ticket || !dialog.isShowing)return@post
                    result.fold(onSuccess={response->
                        val user=response.account
                        if(user!=null) {
                            if(cloud.owner().isNotBlank() && cloud.owner()!=user.uid)cloud.clear()
                            account=user
                            hasLogin=true
                            vault.rememberAccount(user.uid,user.nickname)
                            dialog.dismiss();changed();notify("登录成功，正在同步关注…");synchronize()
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
