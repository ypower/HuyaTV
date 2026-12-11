package io.github.huyatv.firetv.updates

import android.app.Activity
import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.Toast
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Owned only by the home activity: downloads never open an installer over playback. */
class UpdateUi(private val activity:Activity) {
    private val repository=UpdateRepository.create(activity.applicationContext)
    private val installer=UpdateInstaller()
    private val handler=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private var future:Future<*>?=null
    private var active=false
    private var generation=0
    private var offered:String?=null
    private var pendingPermission=false
    private var dialog:AlertDialog?=null
    private var button:Button?=null
    private val poll=object:Runnable {
        override fun run() {
            if(!active)return
            val status=repository.status()
            button?.text=if(status.asset!=null)"安装更新" else "检查更新"
            button?.contentDescription=status.message
            if(status.asset!=null && offered!=status.asset.version && dialog?.isShowing!=true && future?.isDone!=false) offer(status)
            handler.postDelayed(this,5000)
        }
    }
    fun bind(value:Button) {button=value;value.text=if(repository.status().asset!=null)"安装更新" else "检查更新"}
    fun start() {
        active=true;UpdateScheduler.schedule(activity)
        handler.removeCallbacks(poll);handler.post(poll)
        if(pendingPermission) {
            pendingPermission=false
            if(installer.canInstall(activity)) requestInstall(repository.status()) else toast("尚未允许安装。请到 Fire TV 设置中允许 HuyaTV 安装未知应用，再点安装更新。")
        }
    }
    fun stop() {active=false;generation++;handler.removeCallbacks(poll);future?.cancel(true);dialog?.dismiss();dialog=null}
    fun close() {stop();worker.shutdownNow();button=null}
    fun show() {
        val status=repository.status()
        if(status.asset!=null) {offer(status);return}
        dialog?.dismiss()
        dialog=AlertDialog.Builder(activity).setTitle("软件更新").setMessage("当前版本 ${UpdateRepository.currentVersion(activity)}\n${status.message}\n\n开机联网后自动检查并下载，安装由你确认。")
            .setPositiveButton("检查更新") {_,_->UpdateScheduler.schedule(activity,force=true);toast("已安排检查，发现新版会自动下载。")}
            .setNegativeButton("关闭",null).show()
    }
    private fun offer(status:UpdateStatus) {
        val asset=status.asset ?: return
        offered=asset.version;dialog?.dismiss()
        dialog=AlertDialog.Builder(activity).setTitle("更新已就绪")
            .setMessage("HuyaTV ${asset.version} 已下载并通过校验。现在打开系统安装界面？收藏和登录数据会保留。")
            .setPositiveButton("安装") {_,_->requestInstall(status)}.setNegativeButton("稍后",null).show()
    }
    private fun requestInstall(status:UpdateStatus) {
        val asset=status.asset ?: return;val file=status.file ?: return
        if(!active || future?.isDone==false)return
        val token=++generation
        toast("正在校验安装包…")
        future=worker.submit {
            val prepared=installer.prepare(activity.applicationContext,file,asset)
            handler.post {
                if(!active || token!=generation || activity.isFinishing || activity.isDestroyed)return@post
                if(prepared==null) {toast("安装包校验失败，已安排重新检查。");UpdateScheduler.schedule(activity,replace=true);return@post}
                val allowed=installer.canInstall(activity)
                pendingPermission=!allowed
                if(!installer.launchPrepared(activity,prepared)) {
                    toast(if(!allowed)"请在系统设置中允许 HuyaTV 安装未知应用；若未打开设置，请手动到 Fire TV 开发者选项中启用。" else "无法打开系统安装器，请稍后重试或从 GitHub 手动安装。")
                }
            }
        }
    }
    private fun toast(text:String) {Toast.makeText(activity,text,Toast.LENGTH_LONG).show()}
}
