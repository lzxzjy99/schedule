package com.lzx21.schedule.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.R
import com.lzx21.schedule.platform.reminder.ReminderToneStore
import com.lzx21.schedule.platform.reminder.ToneTooLargeException
import kotlinx.coroutines.*

@Composable
internal fun RingtoneSettings(enabled: Boolean) {
    val context = LocalContext.current
    val store = remember { ReminderToneStore(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(store.selected()) }
    var importing by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch(Dispatchers.Main.immediate) {
            importing = true
            try {
                selected = withContext(Dispatchers.IO) { store.importAudio(uri) }
                Toast.makeText(context, R.string.ringtone_saved, Toast.LENGTH_SHORT).show()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                Toast.makeText(context, if (error is ToneTooLargeException) R.string.ringtone_too_large else R.string.ringtone_failed, Toast.LENGTH_LONG).show()
            } finally { importing = false }
        }
    }
    Text(stringResource(R.string.ringtone_title), style = MaterialTheme.typography.titleSmall)
    Text(selected?.name ?: stringResource(R.string.ringtone_default), modifier = Modifier.testTag("ringtone-name"))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { picker.launch(arrayOf("audio/*", "application/ogg", "application/x-flac")) },
            enabled = enabled && !importing, modifier = Modifier.testTag("ringtone-select")) {
            Text(stringResource(if (importing) R.string.ringtone_importing else R.string.ringtone_select))
        }
        TextButton(onClick = { scope.launch(Dispatchers.Main.immediate) {
            importing = true
            try {
                withContext(Dispatchers.IO) { store.reset() }
                selected = null
                Toast.makeText(context, R.string.ringtone_reset_done, Toast.LENGTH_SHORT).show()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { Toast.makeText(context, R.string.ringtone_reset_failed, Toast.LENGTH_LONG).show() }
            finally { importing = false }
        } }, enabled = enabled && !importing && selected != null, modifier = Modifier.testTag("ringtone-reset")) {
            Text(stringResource(R.string.ringtone_reset))
        }
    }
    Text(stringResource(R.string.ringtone_help), style = MaterialTheme.typography.bodySmall)
}
