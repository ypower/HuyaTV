package io.github.huyatv.firetv

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Intent
import io.github.huyatv.firetv.updates.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class) @Config(sdk=[28])
class UpdateJobsTest {
    @Test fun openingTheAppSchedulesASupplementalCheckWithoutLaunchingAnInstaller() {
        val context=RuntimeEnvironment.getApplication()
        val activity=org.robolectric.Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        try {
            assertNotNull(context.getSystemService(JobScheduler::class.java).getPendingJob(UpdateScheduler.JOB_ID))
            assertNull(org.robolectric.Shadows.shadowOf(activity.get()).nextStartedActivity)
            activity.pause()
            val field=MainActivity::class.java.getDeclaredField("updater").apply {isAccessible=true}
            val updater=field.get(activity.get())
            val eligible=updater.javaClass.getDeclaredField("active").apply {isAccessible=true}
            assertFalse(eligible.getBoolean(updater))
        } finally {activity.stop().destroy()}
    }
    @Test fun bootAndPackageReplacementScheduleOnePersistedNetworkJob() {
        val context=RuntimeEnvironment.getApplication()
        val scheduler=context.getSystemService(JobScheduler::class.java)
        UpdateBootReceiver().onReceive(context,Intent("unrelated"))
        assertNull(scheduler.getPendingJob(UpdateScheduler.JOB_ID))
        UpdateBootReceiver().onReceive(context,Intent(Intent.ACTION_BOOT_COMPLETED))
        val job=scheduler.getPendingJob(UpdateScheduler.JOB_ID)!!
        assertEquals(JobInfo.NETWORK_TYPE_ANY,job.networkType);assertTrue(job.isPersisted)
        assertEquals(UpdateJobService::class.java.name,job.service.className)
        UpdateBootReceiver().onReceive(context,Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertEquals(1,scheduler.allPendingJobs.size)
    }
    @Test fun manualCheckBypassesThrottleAndStartupCannotReplaceThatIntent() {
        val context=RuntimeEnvironment.getApplication();val scheduler=context.getSystemService(JobScheduler::class.java)
        UpdateScheduler.schedule(context,true);UpdateScheduler.schedule(context)
        assertTrue(scheduler.getPendingJob(UpdateScheduler.JOB_ID)!!.extras.getBoolean("force"))
    }
    @Test fun onlyTrackedDownloadCompletionSchedulesVerificationWithoutOpeningInstaller() {
        val context=RuntimeEnvironment.getApplication();val scheduler=context.getSystemService(JobScheduler::class.java)
        val receiver=UpdateDownloadReceiver()
        val complete=Intent(android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE).putExtra(android.app.DownloadManager.EXTRA_DOWNLOAD_ID,42L)
        receiver.onReceive(context,complete)
        assertNull(scheduler.getPendingJob(UpdateScheduler.JOB_ID))
        context.getSharedPreferences("apk_updates",0).edit().putLong("download",42L).commit()
        receiver.onReceive(context,complete)
        assertNotNull(scheduler.getPendingJob(UpdateScheduler.JOB_ID))
        assertNull(org.robolectric.Shadows.shadowOf(context).nextStartedActivity)
    }
}
