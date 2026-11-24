package com.lzx21.schedule.platform.refresh

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.domain.model.AppSettings
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class RefreshSchedulerTest {
    @Test fun `periodic updates require network persist across reboot and replace or cancel one job`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val jobs = context.getSystemService(JobScheduler::class.java)
        val scheduler = RefreshScheduler(context)
        assertTrue(scheduler.reconcile(AppSettings(refreshMinutes = 60)))
        val first = jobs.getPendingJob(RefreshScheduler.JOB_ID)!!
        assertEquals(60 * 60_000L, first.intervalMillis)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, first.networkType)
        assertTrue(first.isPersisted)
        scheduler.reconcile(AppSettings(refreshMinutes = 120))
        assertEquals(120 * 60_000L, jobs.getPendingJob(RefreshScheduler.JOB_ID)!!.intervalMillis)
        assertEquals(1, jobs.allPendingJobs.size)
        scheduler.reconcile(AppSettings())
        assertNull(jobs.getPendingJob(RefreshScheduler.JOB_ID))
    }
}
