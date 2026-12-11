package io.github.huyatv.firetv.updates

import android.app.DownloadManager
import java.io.File
import java.io.IOException
import okhttp3.Call
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[25,28])
class AndroidUpdateDownloadsTest {
    @Test fun trustedApkDownloadUsesAppExternalUpdateDirectoryAndRemovalBecomesMissing() {
        val context=RuntimeEnvironment.getApplication()
        val manager=context.getSystemService(DownloadManager::class.java)
        val downloads=AndroidUpdateDownloads(context)
        val asset=UpdateAsset("1.2.3","https://github.com/ypower/HuyaTV/releases/download/v1.2.3/HuyaTV-1.2.3.apk","a".repeat(64),1024)
        val id=downloads.enqueue(asset)
        val request=shadowOf(manager).getRequest(id)
        assertNotNull(request)
        val queued=shadowOf(request)
        assertEquals(asset.url,queued.uri.toString())
        assertEquals("application/vnd.android.package-archive",queued.mimeType.toString())
        assertEquals("file",queued.destination.scheme)
        assertEquals(File(context.getExternalFilesDir(null),"updates/huya-1.2.3.apk").canonicalFile,File(queued.destination.path!!).canonicalFile)
        assertFalse(queued.allowedOverRoaming)
        queued.status=DownloadManager.STATUS_RUNNING
        assertEquals(DownloadPhase.ACTIVE,downloads.query(id).phase)
        downloads.remove(id)
        assertEquals(DownloadPhase.MISSING,downloads.query(id).phase)
    }

    @Test fun cancellationBeforeExecutionFailsWithoutSendingRequestAndClearsCallCallback() {
        val callbacks=mutableListOf<Call?>()
        assertThrows(IOException::class.java) {
            UpdateNetwork.latest {call ->
                callbacks.add(call)
                call?.cancel()
            }
        }
        assertEquals(2,callbacks.size)
        val call=callbacks.first()
        assertNotNull(call)
        assertTrue("The call is cancelled before execute can start network work",call!!.isCanceled())
        assertEquals(UpdateNetwork.MANIFEST_URL,call.request().url.toString())
        assertNull("A failed execution must release the job's active call",callbacks.last())
    }
    @Test fun releaseManifestAvoidsAnonymousApiQuotaAndFallsBackOnlyWhenUnavailable() {
        val requests=mutableListOf<String>()
        assertEquals("manifest",UpdateNetwork.resolve {url->requests.add(url);"manifest"})
        assertEquals(listOf(UpdateNetwork.MANIFEST_URL),requests)
        requests.clear()
        assertEquals("api",UpdateNetwork.resolve {url->requests.add(url);if(url==UpdateNetwork.MANIFEST_URL)throw IOException("404");"api"})
        assertEquals(listOf(UpdateNetwork.MANIFEST_URL,UpdateNetwork.API_URL),requests)
        requests.clear()
        assertThrows(IOException::class.java) {UpdateNetwork.resolve {url->requests.add(url);throw UpdateNetwork.Cancelled()}}
        assertEquals(listOf(UpdateNetwork.MANIFEST_URL),requests)
    }
}
