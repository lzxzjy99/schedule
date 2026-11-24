package com.lzx21.schedule.platform.refresh

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.app.job.JobService
import android.app.job.JobParameters
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.lzx21.schedule.ScheduleApplication
import com.lzx21.schedule.domain.model.AppSettings
import kotlinx.coroutines.*

class RefreshScheduler(private val context: Context) {
    private val jobs = context.getSystemService(JobScheduler::class.java)
    fun reconcile(config: AppSettings): Boolean {
        if (!config.isValid()) return false
        if (config.refreshMinutes == 0) { jobs.cancel(JOB_ID); return true }
        val interval = config.refreshMinutes * 60_000L
        val existing = jobs.getPendingJob(JOB_ID)
        if (existing?.intervalMillis == interval && existing.isPersisted) return true
        return jobs.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, TimetableRefreshJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(interval).build()) == JobScheduler.RESULT_SUCCESS
    }
    companion object { const val JOB_ID = 2713 }
}

class TimetableRefreshJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null
    override fun onStartJob(params: JobParameters): Boolean {
        work = scope.launch {
            try { (application as ScheduleApplication).container.refresher.run(periodic = true) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* A storage failure must not crash the app or overwrite its timetable. */ }
            finally { if (isActive) jobFinished(params, false) }
        }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return false }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

class RefreshRestoreReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try {
                val container = (context.applicationContext as ScheduleApplication).container
                container.scheduler.reconcile(container.settings.current())
            } catch (_: Exception) { /* App launch/settings save can retry scheduling. */ }
            finally { pending.finish() }
        }
    }
}
