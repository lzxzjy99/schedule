package com.lzx21.schedule.ui.messageimport

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lzx21.schedule.domain.messageimport.*
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.platform.ai.AiSettings
import com.lzx21.schedule.ui.events.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

@Composable
fun MessageImportScreen(model: MessageImportViewModel, editor: EventEditorViewModel, settings: SettingsRepository, onBack: () -> Unit) {
    val inbox by model.inbox.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val editing by editor.state.collectAsStateWithLifecycle()
    val appSettings by settings.state.collectAsStateWithLifecycle(initialValue = com.lzx21.schedule.domain.model.AppSettings())
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var date by rememberSaveable { mutableStateOf(LocalDate.now(ZoneId.of("Asia/Shanghai")).toString()) }
    var aiSettings by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val validDate = runCatching { LocalDate.parse(date) }.getOrNull()
    LaunchedEffect(editor, model) { editor.savedDates.collect { model.saved() } }
    Scaffold(modifier = Modifier.imePadding(), topBar = {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text("返回") }
            Text("消息识别", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
            TextButton(onClick = { aiSettings = true }, enabled = !busy && editing == null) { Text("AI 设置") }
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).navigationBarsPadding(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("把消息变成日程", style = MaterialTheme.typography.headlineSmall)
                    Text("粘贴一条或多条通知。识别仅生成草稿，核对后再加入课表。", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(text, { if (it.text.length <= MessageInput.MAX_CHARS) text = it },
                        label = { Text("消息内容") }, minLines = 4, maxLines = 9, enabled = !busy && editing == null,
                        supportingText = { Text("${text.text.length} / 8000") }, modifier = Modifier.fillMaxWidth().testTag("message-input"))
                    OutlinedTextField(date, { date = it.take(10) }, label = { Text("消息日期（年-月-日）") },
                        supportingText = { Text("“明天”“本周五”等按此日期和北京时间理解，请核对原消息日期。") },
                        singleLine = true, isError = validDate == null, enabled = !busy && editing == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), modifier = Modifier.fillMaxWidth())
                    Text("点击识别会将上面的文字和消息日期发送给 DeepSeek，使用你自己的 API 额度。", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Row { Text("正在识别…", modifier = Modifier.weight(1f).padding(top = 12.dp)); TextButton(onClick = model::cancel) { Text("取消") } }
                    } else Button(onClick = { validDate?.let { model.recognize(MessageInput(text.text, it)) } },
                        enabled = text.text.isNotBlank() && validDate != null && editing == null, modifier = Modifier.fillMaxWidth()) { Text("识别为日程草稿") }
                    notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    if (!inbox.available) Text("本地识别记录读取失败，请重新进入", color = MaterialTheme.colorScheme.error)
                }
            }
            if (inbox.batches.isNotEmpty()) item {
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("识别记录", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                    TextButton(onClick = { clear = true }, enabled = !busy && editing == null) { Text("清除记录") }
                }
            }
            inbox.batches.forEach { batch ->
                item(key = batch.id) {
                    Column {
                        Text("消息日期 ${batch.date}", style = MaterialTheme.typography.titleSmall)
                        var source by remember(batch.id) { mutableStateOf(false) }
                        TextButton(onClick = { source = !source }) { Text(if (source) "收起消息原文" else "查看消息原文") }
                        if (source) Text(batch.text, style = MaterialTheme.typography.bodySmall)
                        if (batch.phase != AnalysisPhase.READY) {
                            Text(if (busy && batch.phase == AnalysisPhase.PROCESSING) "识别中" else batch.error?.let(::aiMessage) ?: "上次识别已中断，可重试")
                            TextButton(onClick = { text = TextFieldValue(batch.text); date = batch.date.toString(); model.recognize(MessageInput(batch.text, batch.date)) },
                                enabled = !busy && editing == null) { Text("重新识别") }
                        } else if (inbox.drafts.none { it.batchId == batch.id }) Text("未识别到可安排的事项，可补充文字后重新识别")
                    }
                }
                items(inbox.drafts.filter { it.batchId == batch.id }, key = { it.id }) { draft ->
                    DraftCard(draft, enabled = !busy && editing == null, onOpen = { model.open(draft, it, editor) }, onIgnore = { model.ignore(draft) })
                }
            }
        }
    }
    editing?.let { value ->
        EventEditorDialog(value, editor::title, editor::location, editor::duration, editor::save, editor::delete, editor::dismiss,
            onStart = editor::start, semester = appSettings.semester,
            dialogTitle = when (model.mode) { DraftEditMode.DRAFT -> "修改识别草稿"; DraftEditMode.CONFIRM -> "核对并加入日程"; else -> "修改日程" },
            saveLabel = if (model.mode == DraftEditMode.DRAFT) "保存草稿" else "保存日程",
            allowDelete = model.mode == DraftEditMode.SAVED,
            note = if (model.mode == DraftEditMode.DRAFT) "草稿不会触发提醒，确认加入后才出现在课表。" else "请核对日期、时刻和时长；提醒沿用日程设置。")
    }
    if (aiSettings) AiSettingsDialog(model.settings) { aiSettings = false }
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("清除识别记录？") },
        text = { Text("将删除本地消息原文和识别草稿，已加入课表的日程保留。") },
        confirmButton = { TextButton(onClick = { clear = false; model.clear() }) { Text("清除") } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text("取消") } })
}

@Composable
private fun DraftCard(draft: MessageDraft, enabled: Boolean, onOpen: (DraftEditMode) -> Unit, onIgnore: () -> Unit) {
    var source by remember(draft.id) { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (draft.savedEventId == null) draft.title else "原识别：${draft.title}", style = MaterialTheme.typography.titleMedium)
            Text(when { draft.savedEventId != null -> "已加入日程"; draft.ignored -> "已忽略"; else -> "待确认" }, color = MaterialTheme.colorScheme.primary)
            if (draft.savedEventId == null) {
            Text(draft.start?.format(DateTimeFormatter.ofPattern("M月d日 E HH:mm")) ?: "开始时间待补充")
            if (draft.location.isNotBlank()) Text(draft.location)
            Text("时长 ${draft.duration} 分钟" + if (DraftIssue.DEFAULT_DURATION in draft.issues) "（预设，可修改）" else "")
            if (DraftIssue.DEADLINE in draft.issues) Text("原文为截止要求，请自行安排实际执行时间。", style = MaterialTheme.typography.bodySmall)
            if (DraftIssue.UNSUPPORTED_DURATION in draft.issues) Text("原时长超过支持范围，当前仅为预设，请核对修改。", color = MaterialTheme.colorScheme.error)
            }
            TextButton(onClick = { source = !source }) { Text(if (source) "收起依据" else "查看原文依据") }
            if (source) Text(draft.evidence, style = MaterialTheme.typography.bodySmall)
            if (draft.savedEventId != null) TextButton(onClick = { onOpen(DraftEditMode.SAVED) }, enabled = enabled) { Text("修改日程") }
            else if (!draft.ignored) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onIgnore, enabled = enabled) { Text("忽略") }
                    TextButton(onClick = { onOpen(DraftEditMode.DRAFT) }, enabled = enabled) { Text("修改草稿") }
                    FilledTonalButton(onClick = { onOpen(DraftEditMode.CONFIRM) }, enabled = enabled) { Text("加入日程") }
                }
            }
        }
    }
}

@Composable
fun AiSettingsDialog(settings: AiSettings, onSaved: () -> Unit = {}, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(TextFieldValue()) }
    var duration by remember { mutableStateOf(settings.defaultDuration.toString()) }
    var configured by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val state = settings.keyState()
        configured = state == com.lzx21.schedule.platform.ai.AiKeyState.SAVED
        unavailable = state == com.lzx21.schedule.platform.ai.AiKeyState.UNAVAILABLE
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("AI 设置") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("DeepSeek · deepseek-flash", style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    unavailable -> "已保存的 API 密钥暂时无法读取（系统密钥已失效或文件损坏），请重新填写或删除后重置。"
                    configured -> "API 密钥已加密保存。留空保留，输入可替换。"
                    else -> "请填写你自己的 DeepSeek API 密钥，仅在本机加密保存。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (unavailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            OutlinedTextField(key, { if (it.text.length <= 512) key = it }, label = { Text("API 密钥") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), enabled = !busy)
            OutlinedTextField(duration, { duration = it.filter(Char::isDigit).take(4) }, label = { Text("未注明时长时的预设（分钟）") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, enabled = !busy)
            Text("支持 1–1439 分钟。使用预设时长的草稿需手动确认。", style = MaterialTheme.typography.bodySmall)
            if (configured || unavailable) TextButton(onClick = { busy = true; scope.launch {
                if (settings.clearKey()) { configured = false; unavailable = false; key = TextFieldValue(); error = null } else error = "清除失败"
                busy = false
            } }, enabled = !busy) { Text("删除已保存密钥") }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(onClick = {
        val nextKey = key.text.trim().takeIf { it.isNotEmpty() }
        if (unavailable && nextKey == null) {
            error = "密钥已失效，请重新输入新密钥或先删除"
            return@TextButton
        }
        busy = true
        scope.launch {
            val saved = settings.save(nextKey, duration.toIntOrNull() ?: 0)
            busy = false
            if (saved) { key = TextFieldValue(); unavailable = false; configured = true; onSaved(); onDismiss() }
            else error = "保存失败，请检查密钥和时长"
        }
    }, enabled = !busy) { Text("保存") } }, dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } })
}
