package io.github.huyatv.firetv.updates

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.app.DownloadManager
import android.os.PersistableBundle
import java.util.concurrent.Executors
import java.util.concurrent.Future

object UpdateScheduler {
    const val JOB_ID=8241
    fun schedule(context:Context,force:Boolean=false,replace:Boolean=false) {
        val scheduler=context.getSystemService(JobScheduler::class.java)
        val pending=scheduler.getPendingJob(JOB_ID)
        if(!force && !replace && pending!=null) return
        scheduler.schedule(JobInfo.Builder(JOB_ID,ComponentName(context,UpdateJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
            .setBackoffCriteria(300_000,JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setExtras(PersistableBundle().apply {putBoolean("force",force || pending?.extras?.getBoolean("force",false)==true)}).build())
    }
}
class UpdateBootReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_MY_PACKAGE_REPLACED) UpdateScheduler.schedule(context,force=true)
    }
}
class UpdateDownloadReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val tracked=context.getSharedPreferences("apk_updates",0).getLong("download",-1)
        if(intent.action==DownloadManager.ACTION_DOWNLOAD_COMPLETE && tracked>=0 && intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID,-2)==tracked) UpdateScheduler.schedule(context,replace=true)
    }
}
class UpdateJobService:JobService() {
    private val executor=Executors.newSingleThreadExecutor()
    private var future:Future<*>?=null
    @Volatile private var generation=0
    @Volatile private var call:okhttp3.Call?=null
    override fun onStartJob(params:JobParameters):Boolean {
        val token=++generation
        future=executor.submit {
            val success=UpdateRepository.create(this) {active->if(token==generation)call=active else active?.cancel()}.check(params.extras.getBoolean("force",false))
            android.os.Handler(mainLooper).post {if(token==generation)jobFinished(params,!success)}
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean {generation++;call?.cancel();call=null;future?.cancel(true);return true}
    override fun onDestroy() {generation++;call?.cancel();call=null;future?.cancel(true);executor.shutdownNow();super.onDestroy()}
}
