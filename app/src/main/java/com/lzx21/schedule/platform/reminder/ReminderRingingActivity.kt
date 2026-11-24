package com.lzx21.schedule.platform.reminder

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.R
import com.lzx21.schedule.ScheduleApplication
import com.lzx21.schedule.domain.reminder.ReminderRules
import com.lzx21.schedule.ui.theme.ScheduleTheme

class ReminderRingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var detail by remember { mutableStateOf("") }
            LaunchedEffect(Unit) {
                val store = (application as ScheduleApplication).container.reminderStore
                store.changes.collect {
                    detail = RingingNotification.text(this@ReminderRingingActivity, ReminderRules.ringing(store.snapshot()))
                }
            }
            ScheduleTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.statusBarsPadding().navigationBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
                        Text(stringResource(R.string.ringing_title), style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(20.dp))
                        Text(detail.ifEmpty { getString(R.string.ringing_none) })
                        Spacer(Modifier.height(24.dp))
                        Button(onClick = {
                            startService(Intent(this@ReminderRingingActivity, ReminderRingingService::class.java).setAction(RingingNotification.STOP))
                            finish()
                        }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.ringing_stop)) }
                        TextButton(onClick = { startActivity(Intent(this@ReminderRingingActivity, com.lzx21.schedule.ui.settings.SettingsActivity::class.java)) }) {
                            Text(stringResource(R.string.ringing_sound_settings))
                        }
                        TextButton(onClick = ::finish) { Text(stringResource(R.string.action_back)) }
                    }
                }
            }
        }
    }
}
