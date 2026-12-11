package io.github.huyatv.firetv.updates

import android.content.Context
import java.io.File
import com.google.gson.Gson

enum class DownloadPhase { ACTIVE, COMPLETE, MISSING, FAILED }
data class UpdateDownload(val phase:DownloadPhase,val file:File?=null)
interface UpdateDownloads {
    fun enqueue(asset:UpdateAsset):Long
    fun query(id:Long):UpdateDownload
    fun remove(id:Long)
}
data class UpdateStatus(val message:String,val asset:UpdateAsset?=null,val file:File?=null)
class UpdateRepository(context:Context,private val latest:()->String,private val downloads:UpdateDownloads,private val verify:(File,UpdateAsset)->Boolean,private val version:String,private val clock:()->Long) {
    private val prefs=context.applicationContext.getSharedPreferences("apk_updates",0)
    private fun asset():UpdateAsset?=runCatching {Gson().fromJson(prefs.getString("asset",null),UpdateAsset::class.java)?.takeIf {
        UpdateRelease.newer(it.version,"0.0.0") && it.url=="https://github.com/ypower/HuyaTV/releases/download/v${it.version}/HuyaTV-${it.version}.apk" && it.sha256.matches(Regex("[0-9a-fA-F]{64}")) && it.size in 1..100_000_000
    }}.getOrNull()
    fun status():UpdateStatus {
        val offered=asset()?.takeIf {prefs.getBoolean("ready",false) && UpdateRelease.newer(it.version,version)}
        val file=prefs.getString("file",null)?.let(::File)?.takeIf {it.isFile}
        return UpdateStatus(prefs.getString("message","开机后自动检查更新").orEmpty(),offered?.takeIf {file!=null},file?.takeIf {offered!=null})
    }
    fun check(force:Boolean=false):Boolean=synchronized(lock) {
        try {
            ensureActive()
            var ready:UpdateAsset?=null
            val old=asset();val id=prefs.getLong("download",-1)
            if(old!=null && id>=0) {
                ensureActive()
                if(!UpdateRelease.newer(old.version,version)) {downloads.remove(id);clear()}
                else when(val result=downloads.query(id)) {
                    else -> when(result.phase) {
                        DownloadPhase.ACTIVE -> {message("正在下载 ${old.version}，联网后会自动继续");return@synchronized true}
                        DownloadPhase.COMPLETE -> {
                            val file=result.file
                            if(file!=null && verify(file,old)) {
                                ensureActive()
                                prefs.edit().putBoolean("ready",true).putString("file",file.absolutePath).putString("message","${old.version} 已下载并校验，等待安装").commit()
                                ready=old
                            } else {
                                ensureActive()
                                downloads.remove(id);clear();message("更新文件校验失败，已移除，将稍后重试")
                                return@synchronized false
                            }
                        }
                        DownloadPhase.FAILED,DownloadPhase.MISSING -> {downloads.remove(id);clear()}
                    }
                }
            }
            val now=clock();val checked=prefs.getLong("checked",0)
            if(!force && checked>0 && now>=checked && now-checked<6*60*60*1000) return@synchronized true
            message("正在检查更新…")
            val json=latest()
            ensureActive()
            val root=com.google.gson.JsonParser.parseString(json).asJsonObject
            val offered=root["tag_name"].asString.removePrefix("v")
            require(offered.matches(Regex("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}"))) {"无效的版本信息"}
            val update=UpdateRelease.parse(json,version)
            if(update==null && UpdateRelease.newer(offered,version)) throw java.io.IOException("新版安装包或校验信息暂不可用")
            if(ready!=null && (update==null || !UpdateRelease.newer(update.version,ready.version))) {
                ensureActive()
                prefs.edit().putLong("checked",now).putString("message","${ready.version} 已下载并校验，等待安装").commit()
            } else if(update!=null) {
                ensureActive()
                val newId=downloads.enqueue(update)
                check(newId>=0) {"无法创建更新下载"}
                if(Thread.currentThread().isInterrupted) {runCatching {downloads.remove(newId)};ensureActive()}
                prefs.edit().putString("asset",Gson().toJson(update)).putLong("download",newId).putBoolean("ready",false).remove("file").putString("message","正在下载 ${update.version}…").putLong("checked",now).commit()
                if(ready!=null)runCatching {downloads.remove(id)}
            } else prefs.edit().putLong("checked",now).putString("message","当前已是最新正式版（$version）").commit()
            true
        } catch(_:Exception) {if(!Thread.currentThread().isInterrupted)message("暂时无法检查或下载更新，请确认可访问 GitHub，稍后将重试");false}
    }
    private fun ensureActive() {if(Thread.currentThread().isInterrupted)throw java.io.InterruptedIOException("更新任务已取消")}
    private fun message(value:String) {ensureActive();prefs.edit().putString("message",value).commit()}
    private fun clear() {ensureActive();prefs.edit().remove("asset").remove("download").remove("file").remove("checked").putBoolean("ready",false).commit()}
    companion object {
        private val lock=Any()
        fun currentVersion(context:Context)=context.packageManager.getPackageInfo(context.packageName,0).versionName ?: "0.0.0"
        fun create(context:Context,onCall:(okhttp3.Call?)->Unit={})=UpdateRepository(context,{UpdateNetwork.latest(onCall)},AndroidUpdateDownloads(context),{file,asset->UpdateInstaller().verify(context,file,asset)},currentVersion(context),System::currentTimeMillis)
    }
}
