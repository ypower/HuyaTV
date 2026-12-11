package io.github.huyatv.firetv.updates

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

object UpdateNetwork {
    const val MANIFEST_URL="https://github.com/ypower/HuyaTV/releases/latest/download/update.json"
    const val API_URL="https://api.github.com/repos/ypower/HuyaTV/releases/latest"
    internal class Cancelled:IOException("更新任务已取消")
    private val client=OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS).callTimeout(25,TimeUnit.SECONDS).followSslRedirects(false).build()
    internal fun resolve(fetch:(String)->String):String=try {fetch(MANIFEST_URL)}catch(error:IOException) {
        if(error is Cancelled || Thread.currentThread().isInterrupted) throw error
        fetch(API_URL)
    }
    fun latest(onCall:(okhttp3.Call?)->Unit={}):String=resolve {url->request(url,onCall)}
    private fun request(url:String,onCall:(okhttp3.Call?)->Unit):String {
        val call=client.newCall(Request.Builder().url(url)
            .header("Accept","application/vnd.github+json").header("User-Agent","HuyaTV-Android-Updater").build())
        onCall(call)
        try {return call.execute().use {response ->
        if(!response.isSuccessful) throw IOException("更新服务暂不可用")
        val body=response.body ?: throw IOException("更新信息为空")
        body.byteStream().use {input ->
            val output=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
            while(true) {val n=input.read(buffer);if(n<0)break;if(output.size()+n>1024*1024) throw IOException("更新信息过大");output.write(buffer,0,n)}
            output.toString("UTF-8")
        }
        }} catch(error:IOException) {if(call.isCanceled())throw Cancelled() else throw error} finally {onCall(null)}
    }
}
class AndroidUpdateDownloads(private val context:Context):UpdateDownloads {
    private val manager=context.getSystemService(DownloadManager::class.java)
    private fun directory()=File(context.getExternalFilesDir(null) ?: throw IOException("更新存储暂不可用"),"updates")
    override fun enqueue(asset:UpdateAsset):Long {
        require(asset.version.matches(Regex("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}")))
        val directory=directory();if(!directory.isDirectory && !directory.mkdirs()) throw IOException("无法创建更新目录")
        val name="huya-${asset.version}.apk";val target=File(directory,name)
        if(target.exists() && !target.delete()) throw IOException("无法清理旧下载")
        return manager.enqueue(DownloadManager.Request(Uri.parse(asset.url)).setTitle("HuyaTV ${asset.version}")
            .setDescription("更新下载中，完成后打开虎牙 TV 确认安装")
            .setMimeType("application/vnd.android.package-archive").setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context,"updates",name))
    }
    override fun query(id:Long):UpdateDownload {
        manager.query(DownloadManager.Query().setFilterById(id))?.use {cursor ->
            if(!cursor.moveToFirst()) return UpdateDownload(DownloadPhase.MISSING)
            return when(cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    val uri=Uri.parse(cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)).orEmpty())
                    val file=if(uri.scheme=="file") uri.path?.let(::File) else null
                    if(file?.canonicalFile?.parentFile!=directory().canonicalFile) UpdateDownload(DownloadPhase.FAILED) else UpdateDownload(DownloadPhase.COMPLETE,file)
                }
                DownloadManager.STATUS_FAILED -> UpdateDownload(DownloadPhase.FAILED)
                else -> UpdateDownload(DownloadPhase.ACTIVE)
            }
        }
        return UpdateDownload(DownloadPhase.MISSING)
    }
    override fun remove(id:Long) {manager.remove(id)}
}
