package com.lzx21.schedule.ui.agenda

import android.app.DatePickerDialog
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lzx21.schedule.domain.model.DeadlineAt
import com.lzx21.schedule.ui.common.DisplayTime
import com.lzx21.schedule.ui.events.StartTimeWheel
import java.time.LocalDate
import java.time.LocalTime

internal fun DeadlineAt.display() = time?.let { DisplayTime.dateTime(date.atTime(it), includeYear = true) }
    ?: DisplayTime.date(date, includeYear = true)

@Composable
internal fun DeadlineEditorDialog(model: DeadlineEditorViewModel) {
    val value by model.editor.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(notice) {
        notice?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); model.consumeNotice() }
    }
    val state = value ?: return
    val task = state.task
    val date = task.due.date
    var adjustTime by remember(task.id) { mutableStateOf(false) }
    var confirmDelete by remember(task.id) { mutableStateOf(false) }
    AlertDialog(onDismissRequest = model::dismiss,
        title = { Text(if (task.revision > 0) "修改截止待办" else "新建截止待办") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(task.title, model::title, label = { Text("待办标题") }, singleLine = true,
                    enabled = !state.busy, modifier = Modifier.fillMaxWidth())
                FilledTonalButton(onClick = {
                    DatePickerDialog(context, { _, year, month, day -> model.date(LocalDate.of(year, month + 1, day)) },
                        date.year, date.monthValue - 1, date.dayOfMonth).show()
                }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.dateChosen) "截止日期 · ${DisplayTime.date(date, includeYear = true)}" else "选择截止日期")
                }
                OutlinedButton(onClick = { adjustTime = true }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                    Text(task.due.time?.let { "截止时刻 · $it" } ?: "添加截止时刻（可选）")
                }
                if (task.revision > 0) TextButton(onClick = { confirmDelete = true }, enabled = !state.busy) {
                    Text("删除待办", color = MaterialTheme.colorScheme.error)
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton(onClick = model::save,
            enabled = !state.busy && task.title.isNotBlank() && state.dateChosen) {
            Text(if (state.message != null) "加入待办" else "保存待办")
        } },
        dismissButton = { TextButton(onClick = model::dismiss, enabled = !state.busy) { Text("取消") } },
    )
    if (adjustTime) {
        var time by remember(task.due.time) { mutableStateOf(task.due.time ?: LocalTime.of(18, 0)) }
        AlertDialog(onDismissRequest = { adjustTime = false }, title = { Text("截止时刻") },
            text = { StartTimeWheel(time, true) { time = it } },
            confirmButton = { TextButton(onClick = { model.time(time); adjustTime = false }) { Text("确定") } },
            dismissButton = { TextButton(onClick = { model.time(null); adjustTime = false }) { Text("只选日期") } })
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("删除这条待办？") },
        text = { Text(task.title) }, confirmButton = {
            TextButton(onClick = { confirmDelete = false; model.delete() }) { Text("删除") }
        }, dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } })
}
