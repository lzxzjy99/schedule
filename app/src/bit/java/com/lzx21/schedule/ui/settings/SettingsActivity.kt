package com.lzx21.schedule.ui.settings

import android.content.Intent
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.lifecycleScope
import com.lzx21.schedule.ScheduleApplication
import com.lzx21.schedule.core.R
import com.lzx21.schedule.ui.theme.ScheduleTheme
import com.lzx21.schedule.ui.common.syncSchool
import com.lzx21.schedule.ui.common.openSchoolPage
import kotlinx.coroutines.launch

class SettingsActivity : ComponentActivity() {
    private var permissionAsked = false
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Toast.makeText(this, R.string.reminder_permission_denied, Toast.LENGTH_LONG).show()
        reconcileReminders()
    }

    override fun onResume() { super.onResume(); reconcileReminders() }
    private fun reconcileReminders() { lifecycleScope.launch { (application as ScheduleApplication).container.reminders.reconcile(allowStart = true) } }

    private fun openNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            (!permissionAsked || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            permissionAsked = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else openSystemSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }

    private fun openSystemSettings(intent: Intent) {
        try { startActivity(intent) }
        catch (_: android.content.ActivityNotFoundException) { Toast.makeText(this,
            getString(R.string.reminder_system_settings, getString(R.string.app_name)), Toast.LENGTH_LONG).show() }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ScheduleApplication).container
        val model = ViewModelProvider(this, viewModelFactory {
            initializer { SettingsViewModel(container.settings, container.scheduler::reconcile) }
        })[SettingsViewModel::class.java]
        setContent {
            androidx.compose.runtime.LaunchedEffect(model) {
                model.refreshRequests.collect {
                    try {
                        syncSchool()
                        model.finishCheck()
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        model.finishCheck()
                        throw cancelled
                    } catch (_: Exception) {
                        model.finishCheck(failed = true)
                    }
                }
            }
            val state by model.state.collectAsStateWithLifecycle()
            val reminders by container.reminders.status.collectAsStateWithLifecycle()
            val sync by container.refresher.progress.collectAsStateWithLifecycle()
            ScheduleTheme {
                SettingsScreen(state, model::change, model::save, model::reload, model::checkNow,
                    onSchool = { openSchoolPage(review = true) }, onClose = ::finish,
                    reminderStatus = reminders, onNotifications = ::openNotifications,
                    onExact = { if (Build.VERSION.SDK_INT >= 31) openSystemSettings(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:$packageName".toUri())) },
                    onRetryReminders = ::reconcileReminders, onTestReminder = { testReminder(0) },
                    onDelayedTest = { testReminder(30) },
                    onStop = { startService(Intent(this, com.lzx21.schedule.platform.reminder.ReminderRingingService::class.java)
                        .setAction(com.lzx21.schedule.platform.reminder.RingingNotification.STOP)) },
                    onSound = { openSystemSettings(Intent(Settings.ACTION_SOUND_SETTINGS)) },
                    onBattery = { openSystemSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
                    onApp = { openSystemSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())) },
                    syncPercent = sync.percent, syncMessage = sync.stage?.let { "${sync.percent}% · ${com.lzx21.schedule.ui.common.syncStageText(it)}" },
                    onCancelSync = { container.refresher.cancel() })
            }
        }
    }
    private fun testReminder(seconds: Long) { lifecycleScope.launch {
        val container = (application as ScheduleApplication).container
        val result = runCatching { container.reminders.test(seconds); container.reminders.status.value.mode }
        val failed = result.getOrNull() in setOf(null, com.lzx21.schedule.platform.reminder.ReminderMode.FAILED,
            com.lzx21.schedule.platform.reminder.ReminderMode.BLOCKED, com.lzx21.schedule.platform.reminder.ReminderMode.EXACT_REQUIRED)
        Toast.makeText(this@SettingsActivity, if (failed) R.string.reminder_test_failed else if (seconds > 0)
            R.string.ringing_test_scheduled else R.string.reminder_test_sent, Toast.LENGTH_LONG).show()
    } }
}
