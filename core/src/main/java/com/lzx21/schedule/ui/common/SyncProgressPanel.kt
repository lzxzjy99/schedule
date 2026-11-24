package com.lzx21.schedule.ui.common

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.core.R

@Composable
fun SyncProgressPanel(message: String, onCancel: () -> Unit, modifier: Modifier = Modifier, percent: Int? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (percent == null) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        else CircularProgressIndicator(progress = { percent / 100f }, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Text(message, Modifier.weight(1f).padding(horizontal = 8.dp), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = onCancel) { Text(stringResource(R.string.sync_cancel)) }
    }
}
