package com.lzx21.schedule.ui.events

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.domain.model.EventRepeat
import com.lzx21.schedule.domain.model.RepeatFrequency

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventRepeatDialog(initial: EventRepeat, onConfirm: (EventRepeat) -> Unit, onDismiss: () -> Unit) {
    var frequency by remember(initial) { mutableStateOf(initial.frequency) }
    var countText by remember(initial) { mutableStateOf(if (initial.active) initial.count.toString() else "10") }
    val active = frequency != RepeatFrequency.NONE
    val value = EventRepeat(frequency, if (active) countText.toIntOrNull() ?: 0 else 1)
    AlertDialog(onDismissRequest = onDismiss, title = { Text("重复日程") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RepeatFrequency.entries.forEach { option ->
                        FilterChip(selected = frequency == option, onClick = { frequency = option }, label = { Text(option.label) })
                    }
                }
                if (active) OutlinedTextField(countText, { countText = it.filter(Char::isDigit).take(3) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text("总次数") }, supportingText = { Text("2–365 次，包含第一次") },
                    isError = !value.isValid(), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(value) }, enabled = value.isValid()) { Text("确定") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
