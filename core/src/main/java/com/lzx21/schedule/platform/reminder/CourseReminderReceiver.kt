package com.lzx21.schedule.platform.reminder

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lzx21.schedule.CoreAppHost
import com.lzx21.schedule.domain.reminder.ReceiptState
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

class CourseReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val fire = intent.action == AndroidReminders.ACTION_FIRE
        val stopping = intent.action == RingingNotification.STOP
        if (!fire && !stopping && intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
                Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) return
        if (fire && !intent.hasExtra(AndroidReminders.EXTRA_TRIGGER)) return
        val firedAt = if (fire) Instant.ofEpochMilli(intent.getLongExtra(AndroidReminders.EXTRA_TRIGGER, 0)) else null
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            try { withTimeout(8_000) {
                val coreContainer = (context.applicationContext as CoreAppHost).coreContainer
                if (stopping) {
                    val store = coreContainer.reminderStore
                    store.dismiss(store.snapshot().receipts.filter { it.state == ReceiptState.RINGING }.map { it.key })
                    coreContainer.reminders.reconcile(allowStart = false)
                } else coreContainer.reminders.reconcile(firedAt)
            } }
            catch (_: Exception) { /* A later app launch or restore event retries after an interrupted read. */ }
            finally {
                if (stopping) runCatching { context.applicationContext.stopService(Intent(context, ReminderRingingService::class.java)) }
                pending.finish()
            }
        }
    }
}
