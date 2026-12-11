package io.github.huyatv.firetv

import io.github.huyatv.firetv.updates.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class) @Config(sdk=[28])
class UpdateRepositoryTest {
    private val context=RuntimeEnvironment.getApplication()
    private var calls=0
    private val json="""{"tag_name":"v1.0.3","draft":false,"prerelease":false,"assets":[{"name":"HuyaTV-1.0.3.apk","browser_download_url":"https://github.com/ypower/HuyaTV/releases/download/v1.0.3/HuyaTV-1.0.3.apk","size":4554226,"digest":"sha256:${"a".repeat(64)}"}]}"""
    private class Downloads:UpdateDownloads {
        var enqueued=0;var removed=0;var snapshot=UpdateDownload(DownloadPhase.ACTIVE)
        override fun enqueue(asset:UpdateAsset):Long {enqueued++;return 42}
        override fun query(id:Long)=snapshot
        override fun remove(id:Long){removed++}
    }
    private fun repo(d:Downloads,valid:Boolean=true,version:String="1.0.2",fetch:()->String={calls++;json})=UpdateRepository(context,fetch,d,{_,_->valid},version,{100_000_000L})
    @Test fun pendingDownloadSurvivesNewInstancesAndDoesNotDownloadAgain() {
        val d=Downloads();assertTrue(repo(d).check());assertEquals(1,d.enqueued)
        assertTrue(repo(d).check(true));assertEquals(1,d.enqueued);assertEquals(1,calls)
        val file=File(context.cacheDir,"fake.apk").apply {writeText("test")}
        d.snapshot=UpdateDownload(DownloadPhase.COMPLETE,file)
        assertTrue(repo(d).check());assertNotNull(repo(d).status().asset)
        assertEquals(file,repo(d).status().file)
    }
    @Test fun failedValidationNeverExposesAnInstallAndDeletesTrackedDownload() {
        val d=Downloads();repo(d).check()
        d.snapshot=UpdateDownload(DownloadPhase.COMPLETE,File(context.cacheDir,"bad.apk").apply {writeText("bad")})
        assertFalse(repo(d,false).check());assertNull(repo(d).status().asset);assertEquals(1,d.removed)
    }
    @Test fun networkFailureIsRetryableAndSuccessfulNoUpdateChecksAreThrottled() {
        val d=Downloads()
        assertFalse(repo(d,fetch={throw java.io.IOException("offline")}).check())
        val r=repo(d,fetch={calls++;json.replace("1.0.3","1.0.2")})
        assertTrue(r.check());assertTrue(r.check());assertEquals(1,calls)
        assertTrue(r.check(true));assertEquals(2,calls);assertEquals(0,d.enqueued)
    }
    @Test fun alreadyInstalledUpdateIsRemovedWithoutOfferingDowngrade() {
        val d=Downloads();repo(d).check()
        val updated=repo(d,version="1.0.3",fetch={json})
        assertTrue(updated.check());assertNull(updated.status().asset);assertEquals(1,d.removed)
    }
    @Test fun manualCheckCanReplaceAnOlderReadyUpdateWithTheLatestRelease() {
        val d=Downloads();repo(d).check()
        d.snapshot=UpdateDownload(DownloadPhase.COMPLETE,File(context.cacheDir,"ready.apk").apply {writeText("ready")})
        repo(d).check()
        assertTrue(repo(d,fetch={calls++;json.replace("1.0.3","1.0.4")}).check(true))
        assertEquals(2,calls);assertEquals(2,d.enqueued);assertNull(repo(d).status().asset)
    }
    @Test fun stoppedJobCannotEnqueueAfterItsMetadataRequestReturns() {
        val d=Downloads()
        try {
            val stopped=repo(d,fetch={Thread.currentThread().interrupt();json})
            assertFalse(stopped.check());assertEquals(0,d.enqueued);assertNull(stopped.status().asset)
        } finally {Thread.interrupted()}
    }
}
