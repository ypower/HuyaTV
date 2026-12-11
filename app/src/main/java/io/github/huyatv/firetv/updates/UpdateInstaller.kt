package io.github.huyatv.firetv.updates

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest

@Suppress("DEPRECATION")
class UpdateInstaller(private val archiveInfo:(PackageManager,String,Int)->PackageInfo?={ manager,path,flags->manager.getPackageArchiveInfo(path,flags) }) {
    fun verify(context:Context,file:File,asset:UpdateAsset):Boolean=runCatching {
        if(!file.isFile || !file.canRead() || asset.size<=0 || file.length()!=asset.size || !asset.sha256.matches(Regex("[0-9a-fA-F]{64}"))) return@runCatching false
        val digest=MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use {input ->
            val buffer=ByteArray(32*1024)
            while(true) {val count=input.read(buffer);if(count<0) break;digest.update(buffer,0,count)}
        }
        if(!hex(digest.digest()).equals(asset.sha256,ignoreCase=true)) return@runCatching false
        val flags=PackageManager.GET_SIGNATURES or if(Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else 0
        val manager=context.packageManager
        val installed=manager.getPackageInfo(context.packageName,flags)
        val candidate=archiveInfo(manager,file.absolutePath,flags) ?: return@runCatching false
        if(candidate.packageName!=context.packageName || candidate.versionName!=asset.version) return@runCatching false
        val oldCode=if(Build.VERSION.SDK_INT>=28) installed.longVersionCode else installed.versionCode.toLong()
        val newCode=if(Build.VERSION.SDK_INT>=28) candidate.longVersionCode else candidate.versionCode.toLong()
        if(newCode<=oldCode) return@runCatching false
        val oldSigners=signers(installed)
        oldSigners.isNotEmpty() && oldSigners==signers(candidate)
    }.getOrDefault(false)

    class PreparedUpdate private constructor(private val file:File,private val size:Long,private val modified:Long,private val packageName:String) {
        internal fun unchangedFile(context:Context):File?=if(context.packageName==packageName && file.isFile && file.canRead() && file.length()==size && file.lastModified()==modified) file else null
        companion object {
            internal fun from(installer:UpdateInstaller,context:Context,file:File,asset:UpdateAsset):PreparedUpdate?=runCatching {
                val apk=file.canonicalFile
                val size=apk.length();val modified=apk.lastModified()
                if(!installer.verify(context,apk,asset) || apk.length()!=size || apk.lastModified()!=modified) return@runCatching null
                PreparedUpdate(apk,size,modified,context.packageName)
            }.getOrNull()
        }
    }
    fun prepare(context:Context,file:File,asset:UpdateAsset):PreparedUpdate?=PreparedUpdate.from(this,context,file,asset)
    fun launchPrepared(activity:Activity,prepared:PreparedUpdate):Boolean=runCatching {
        val file=prepared.unchangedFile(activity) ?: return@runCatching false
        launchVerified(activity,file)
    }.getOrDefault(false)
    fun canInstall(context:Context):Boolean=Build.VERSION.SDK_INT<26 || runCatching {context.packageManager.canRequestPackageInstalls()}.getOrDefault(false)

    fun launch(activity:Activity,file:File,asset:UpdateAsset):Boolean=prepare(activity,file,asset)?.let {launchPrepared(activity,it)} ?: false

    private fun launchVerified(activity:Activity,file:File):Boolean {
        return runCatching {
            if(Build.VERSION.SDK_INT>=26 && !canInstall(activity)) {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:${activity.packageName}")))
                false
            } else {
                val uri=FileProvider.getUriForFile(activity.applicationContext,activity.packageName+".updates",file)
                activity.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply {clipData=ClipData.newRawUri("APK update",uri)})
                true
            }
        }.getOrDefault(false)
    }

    private fun signers(info:PackageInfo):Set<String> {
        val signatures=if(Build.VERSION.SDK_INT>=28 && info.signingInfo!=null) info.signingInfo!!.apkContentsSigners else info.signatures
        return signatures.orEmpty().map {hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray()))}.toSet()
    }
    private fun hex(bytes:ByteArray)=bytes.joinToString(""){"%02x".format(it.toInt() and 255)}
}
