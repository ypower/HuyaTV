package io.github.huyatv.firetv.updates

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.provider.Settings
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[25,28])
class UpdateInstallerTest {
    private val context get()=RuntimeEnvironment.getApplication()
    private lateinit var file:File
    private lateinit var asset:UpdateAsset
    private lateinit var installed:PackageInfo
    private lateinit var archive:PackageInfo
    private lateinit var installer:UpdateInstaller
    private var archiveReads=0
    @Before fun setup() {
        // Robolectric gives every test a new external directory; AndroidX caches roots by authority.
        val providerCache=androidx.core.content.FileProvider::class.java.getDeclaredField("sCache").apply {isAccessible=true}.get(null) as MutableMap<*,*>
        providerCache.clear()
        file=File(context.getExternalFilesDir(null),"updates/huya-9.9.9.apk").apply {parentFile!!.mkdirs();writeBytes("fake signed APK test bytes".toByteArray())}
        asset=UpdateAsset("9.9.9","https://example.invalid/huya.apk",sha256(file.readBytes()),file.length())
        installed=context.packageManager.getPackageInfo(context.packageName,PackageManager.GET_PROVIDERS or PackageManager.GET_META_DATA).apply {
            versionName="1.0.0";versionCode=10;signatures=arrayOf(Signature("installed signing cert".toByteArray()))
        }
        archive=info(context.packageName,asset.version,11,"installed signing cert")
        shadowOf(context.packageManager).installPackage(installed)
        installer=UpdateInstaller {_,_,_->archiveReads++;archive}
    }
    @Test fun validSizeHashPackageVersionAndSignerAreAccepted() {
        assertTrue(installer.verify(context,file,asset))
        assertEquals(1,archiveReads)
    }
    @Test fun sizeAndHashAreCheckedBeforeParsingUntrustedApk() {
        assertFalse(installer.verify(context,file,asset.copy(size=asset.size+1)))
        assertFalse(installer.verify(context,file,asset.copy(sha256="0".repeat(64))))
        assertFalse(installer.verify(context,file,asset.copy(sha256="invalid")))
        assertEquals(0,archiveReads)
    }
    @Test fun foreignPackageWrongReleaseAndNonNewerCodeAreRejected() {
        archive.packageName="another.package"
        assertFalse(installer.verify(context,file,asset))
        archive.packageName=context.packageName;archive.versionName="9.9.8"
        assertFalse(installer.verify(context,file,asset))
        archive.versionName=asset.version;archive.versionCode=10
        assertFalse(installer.verify(context,file,asset))
        archive.versionCode=9
        assertFalse(installer.verify(context,file,asset))
    }
    @Test fun mismatchedOrMissingSigningCertificatesAreRejected() {
        archive.signatures=arrayOf(Signature("different signer".toByteArray()))
        assertFalse(installer.verify(context,file,asset))
        archive.signatures=emptyArray()
        assertFalse(installer.verify(context,file,asset))
        archive.signatures=null
        assertFalse(installer.verify(context,file,asset))
    }
    @Test fun unparseableApkAndUnreadablePathsAreRejected() {
        assertFalse(UpdateInstaller {_,_,_->null}.verify(context,file,asset))
        assertFalse(installer.verify(context,file.parentFile!!,asset))
        file.delete()
        assertFalse(installer.verify(context,file,asset))
    }
    @Test fun installPermissionRoutesToSettingsOnlyAfterVerification() {
        if(Build.VERSION.SDK_INT<26) {assertTrue(installer.canInstall(context));return}
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        val controller=Robolectric.buildActivity(Activity::class.java).setup()
        try {
            assertFalse(installer.launch(controller.get(),file,asset))
            val intent=shadowOf(controller.get()).nextStartedActivity
            assertNotNull(intent)
            assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,intent.action)
            assertEquals("package:${context.packageName}",intent.data.toString())
            assertFalse(installer.canInstall(context))
        } finally {controller.pause().stop().destroy()}
    }
    @Test fun verifiedApkUsesFileProviderReadGrantAndLaunchRevalidatesBytes() {
        if(Build.VERSION.SDK_INT>=26) shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        val controller=Robolectric.buildActivity(Activity::class.java).setup()
        try {
            assertTrue("Activity context must validate the same package",installer.verify(controller.get(),file,asset))
            assertTrue("Install permission must be available",installer.canInstall(controller.get()))
            assertNotNull(androidx.core.content.FileProvider.getUriForFile(controller.get().applicationContext,context.packageName+".updates",file))
            assertTrue(installer.launch(controller.get(),file,asset))
            val intent=shadowOf(controller.get()).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW,intent.action)
            assertEquals("application/vnd.android.package-archive",intent.type)
            assertEquals("content",intent.data!!.scheme)
            assertEquals(context.packageName+".updates",intent.data!!.authority)
            assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION!=0)
            file.appendText("tampered")
            assertFalse(installer.launch(controller.get(),file,asset))
            assertNull(shadowOf(controller.get()).nextStartedActivity)
        } finally {controller.pause().stop().destroy()}
    }
    @Test fun modernSigningInfoUsesCurrentCertificatesRatherThanLegacyOrHistoricalSigners() {
        if(Build.VERSION.SDK_INT<28) return
        installed.signingInfo=android.content.pm.SigningInfo().also {shadowOf(it).setSignatures(installed.signatures)}
        shadowOf(context.packageManager).installPackage(installed)
        archive.signingInfo=android.content.pm.SigningInfo().also {
            shadowOf(it).setSignatures(arrayOf(Signature("other current signer".toByteArray())))
            shadowOf(it).setPastSigningCertificates(installed.signatures)
        }
        assertFalse(installer.verify(context,file,asset))
        shadowOf(archive.signingInfo).setSignatures(installed.signatures)
        assertTrue(installer.verify(context,file,asset))
    }
    @Test fun newerVersionCodeIncludesTheMajorComponentOnModernAndroid() {
        if(Build.VERSION.SDK_INT<28) return
        installed.longVersionCode=(1L shl 32)+10
        shadowOf(context.packageManager).installPackage(installed)
        assertFalse(installer.verify(context,file,asset))
        archive.longVersionCode=installed.longVersionCode+1
        assertTrue(installer.verify(context,file,asset))
    }
    @Test fun fileProviderExposesOnlyTheUpdateDownloadDirectory() {
        val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".updates",file)
        assertEquals("content",uri.scheme)
        val outside=File(context.getExternalFilesDir(null),"unrelated.txt").apply {writeText("private")}
        assertThrows(IllegalArgumentException::class.java) {androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".updates",outside)}
    }
    @Test fun preparationVerifiesOnceAndUiLaunchRejectsChangedFileWithoutRehashing() {
        if(Build.VERSION.SDK_INT>=26) shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        val prepared=installer.prepare(context,file,asset)
        assertNotNull("Only verified APKs may produce a prepared installation",prepared)
        assertEquals(1,archiveReads)
        val controller=Robolectric.buildActivity(Activity::class.java).setup()
        try {
            file.appendText("changed after worker verification")
            assertFalse(installer.launchPrepared(controller.get(),prepared!!))
            assertEquals("UI launch must not parse or hash the APK again",1,archiveReads)
            assertNull(shadowOf(controller.get()).nextStartedActivity)
        } finally {controller.pause().stop().destroy()}
        assertTrue(UpdateInstaller.PreparedUpdate::class.java.declaredConstructors.filterNot {it.isSynthetic}.all {java.lang.reflect.Modifier.isPrivate(it.modifiers)})
    }
    @Test fun unchangedPreparedApkLaunchesWithoutRepeatingArchiveVerification() {
        if(Build.VERSION.SDK_INT>=26) shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        val prepared=installer.prepare(context,file,asset)
        assertNotNull(prepared)
        val controller=Robolectric.buildActivity(Activity::class.java).setup()
        try {
            assertTrue(installer.launchPrepared(controller.get(),prepared!!))
            assertEquals(1,archiveReads)
            assertNotNull(shadowOf(controller.get()).nextStartedActivity)
        } finally {controller.pause().stop().destroy()}
    }
    private fun info(name:String,version:String,code:Int,signer:String)=PackageInfo().apply {
        packageName=name;versionName=version;versionCode=code;signatures=arrayOf(Signature(signer.toByteArray()))
    }
    private fun sha256(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
}
