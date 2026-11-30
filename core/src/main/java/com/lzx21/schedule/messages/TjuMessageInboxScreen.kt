package com.lzx21.schedule.messages

import android.app.DatePickerDialog
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lzx21.schedule.domain.messageimport.*
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.ui.common.DisplayTime
import com.lzx21.schedule.ui.agenda.DeadlineEditorDialog
import com.lzx21.schedule.ui.agenda.DeadlineEditorViewModel
import com.lzx21.schedule.ui.agenda.display
import com.lzx21.schedule.ui.events.EventEditorDialog
import com.lzx21.schedule.ui.events.EventEditorViewModel
import com.lzx21.schedule.ui.messageimport.AiSettingsDialog
import com.lzx21.schedule.ui.messageimport.DraftEditMode
import com.lzx21.schedule.ui.messageimport.MessageImportViewModel
import com.lzx21.schedule.ui.messageimport.aiMessage
import java.time.LocalDate
import java.time.ZoneId

private enum class InboxPage(val label: String) { PENDING("待处理"), PASTE("粘贴识别"), HISTORY("记录") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TjuMessageInboxScreen(
    model: MessageImportViewModel,
    editor: EventEditorViewModel,
    settings: SettingsRepository,
    automation: ChatNotificationAutomation,
    deadlines: DeadlineEditorViewModel,
    sharedText: String,
    onPermission: () -> Unit,
    onBack: () -> Unit,
) {
    val inbox by model.inbox.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val capture by automation.settings.state.collectAsStateWithLifecycle()
    val editing by editor.state.collectAsStateWithLifecycle()
    val editingDeadline by deadlines.editor.collectAsStateWithLifecycle()
    val appSettings by settings.state.collectAsStateWithLifecycle(initialValue = AppSettings())
    var page by rememberSaveable { mutableStateOf(if (sharedText.isBlank()) InboxPage.PENDING else InboxPage.PASTE) }
    var text by rememberSaveable { mutableStateOf(sharedText) }
    val today = LocalDate.now(ZoneId.of("Asia/Shanghai"))
    var dateText by rememberSaveable { mutableStateOf(today.toString()) }
    val date = LocalDate.parse(dateText)
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var pasteSubmitted by rememberSaveable { mutableStateOf(false) }
    var pasteTimestamp by rememberSaveable { mutableStateOf<Long?>(null) }
    var preferences by rememberSaveable { mutableStateOf(false) }
    var aiSettings by rememberSaveable { mutableStateOf(false) }
    var clear by rememberSaveable { mutableStateOf(false) }
    val blocked = busy || editing != null || editingDeadline != null
    val drafts = inbox.pendingDrafts
    val batches = inbox.batches.associateBy { it.id }
    val waiting = inbox.batches.filter { it.phase.pending }
    LaunchedEffect(editor, model) { editor.savedDates.collect { model.saved() } }
    val submittedBatch = if (pasteSubmitted) inbox.batches.firstOrNull {
        it.phase == AnalysisPhase.READY && it.date == date && it.text == text.trim()
    } else null
    val pasteFinished = submittedBatch?.let { pasteBatchFinished(inbox.drafts, it.id) } == true
    LaunchedEffect(pasteFinished, windowFocused, blocked) {
        if (pasteFinished && windowFocused && !blocked) {
            pasteTimestamp?.let { clipboard?.clearUsedText(it, text) }
            text = ""
            dateText = today.toString()
            pasteSubmitted = false
            pasteTimestamp = null
            if (page == InboxPage.PENDING) page = InboxPage.PASTE
        }
    }

    Scaffold(modifier = Modifier.imePadding(), topBar = {
        Column {
            TopAppBar(title = { Text("消息收件箱") }, navigationIcon = {
                TextButton(onClick = onBack) { Text("返回") }
            }, actions = { TextButton(onClick = { preferences = true }) { Text("识别设置") } })
            PrimaryTabRow(selectedTabIndex = page.ordinal) {
                InboxPage.entries.forEach { tab ->
                    val label = if (tab == InboxPage.PENDING && inbox.pendingCount > 0) "${tab.label} ${inbox.pendingCount}" else tab.label
                    Tab(selected = page == tab, onClick = { page = tab }, text = { Text(label, maxLines = 1) })
                }
            }
        }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (busy) item {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("正在识别…", Modifier.weight(1f))
                    TextButton(onClick = model::cancel) { Text("取消") }
                }
            }
            if (!inbox.available) item { Text("读取识别记录失败", color = MaterialTheme.colorScheme.error) }
            notice?.let { message -> item { Text(message, style = MaterialTheme.typography.bodyMedium) } }
            when (page) {
                InboxPage.PENDING -> {
                    if (waiting.isEmpty() && drafts.isEmpty() && !busy) item {
                        InboxEmpty(capture, onSetup = { preferences = true }, onPaste = { page = InboxPage.PASTE })
                    }
                    items(drafts.sortedByDescending { batches[it.batchId]?.createdAt }, key = { it.id }) { draft ->
                        DraftItem(draft, batches[draft.batchId], enabled = !blocked,
                            onOpen = {
                                if (draft.kind == SuggestionKind.DEADLINE) deadlines.open(draft, batches[draft.batchId]?.date ?: today)
                                else model.open(draft, DraftEditMode.CONFIRM, editor)
                            },
                            onIgnore = { model.ignore(draft) })
                    }
                    items(waiting, key = { it.id }) { batch ->
                        WaitingMessage(batch, enabled = !blocked, onRecognize = { model.recognize(MessageInput(batch.text, batch.date)) },
                            onDismiss = { model.dismiss(batch) })
                    }
                }
                InboxPage.PASTE -> item {
                    PasteMessage(text, { text = it; pasteSubmitted = false }, date,
                        { dateText = it.toString(); pasteSubmitted = false }, today, !blocked,
                        onRecognize = {
                            pasteTimestamp = clipboard?.primaryClipDescription?.timestamp
                            pasteSubmitted = true
                            model.recognize(MessageInput(text, date))
                            page = InboxPage.PENDING
                        })
                }
                InboxPage.HISTORY -> {
                    val history = inbox.drafts.filter { it.ignored || it.savedEventId != null }
                        .sortedByDescending { batches[it.batchId]?.createdAt }
                    val emptyResults = inbox.batches.filter { !it.phase.pending && inbox.drafts.none { draft -> draft.batchId == it.id } }
                    if (history.isEmpty() && emptyResults.isEmpty()) item { Text("还没有处理记录") }
                    items(history, key = { it.id }) { draft ->
                        DraftItem(draft, batches[draft.batchId], !blocked,
                            onOpen = {
                                if (draft.savedDeadline) deadlines.open(draft, today)
                                else model.open(draft, DraftEditMode.SAVED, editor)
                            })
                    }
                    items(emptyResults, key = { it.id }) { batch ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp)) {
                                Text(if (batch.phase == AnalysisPhase.DISMISSED) "已忽略" else "未识别到日程",
                                    style = MaterialTheme.typography.titleSmall)
                                SourceLine(batch)
                                MessageEvidence(batch.text)
                            }
                        }
                    }
                    if (inbox.batches.isNotEmpty()) item {
                        TextButton(onClick = { clear = true }, enabled = !blocked) { Text("清除识别记录") }
                    }
                }
            }
        }
    }
    editing?.let {
        val existing = model.mode == DraftEditMode.SAVED
        EventEditorDialog(it, editor::title, editor::location, editor::duration, editor::save,
            editor::delete, editor::dismiss, onStart = editor::start, semester = appSettings.semester,
            dialogTitle = if (existing) "修改日程" else "核对日程", saveLabel = if (existing) "保存修改" else "加入日程",
            allowDelete = existing, compact = true, onRepeat = editor::repeat)
    }
    DeadlineEditorDialog(deadlines)
    if (preferences) ChatSettingsDialog(capture, automation.settings, onPermission,
        onAiSettings = { preferences = false; aiSettings = true }, onDismiss = { preferences = false })
    if (aiSettings) AiSettingsDialog(model.settings, onSaved = automation::keyChanged) { aiSettings = false; preferences = true }
    if (clear) AlertDialog(onDismissRequest = { clear = false }, title = { Text("清除识别记录？") },
        text = { Text("会删除收件箱中的消息和草稿。已加入的日程会保留。") },
        confirmButton = { TextButton(onClick = { clear = false; model.clear() }) { Text("清除") } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text("取消") } })
}

@Composable
private fun InboxEmpty(state: ChatCaptureState, onSetup: () -> Unit, onPaste: () -> Unit) {
    val enabled = state.permission && state.sources.isNotEmpty()
    Column(Modifier.fillMaxWidth().padding(top = 38.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (enabled) "没有待处理的消息" else "把聊天通知变成日程", style = MaterialTheme.typography.headlineSmall)
        Text(if (enabled) "新的日程线索会出现在这里。" else "可接收微信、QQ 和钉钉的新通知。",
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = if (enabled) onPaste else onSetup) { Text(if (enabled) "粘贴一条消息" else "设置通知来源") }
        if (!enabled) TextButton(onClick = onPaste) { Text("粘贴识别") }
    }
}

@Composable
private fun PasteMessage(text: String, onText: (String) -> Unit, date: LocalDate, onDate: (LocalDate) -> Unit,
    today: LocalDate, enabled: Boolean, onRecognize: () -> Unit) {
    val context = LocalContext.current
    var pasteHint by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(text, { if (it.length <= MessageInput.MAX_CHARS) onText(it) }, modifier = Modifier.fillMaxWidth(),
            label = { Text("消息内容") }, placeholder = { Text("例如：明天 19:00–20:00 在图书馆开组会") },
            minLines = 5, maxLines = 9, enabled = enabled)
        TextButton(onClick = {
            val copied = context.getSystemService(ClipboardManager::class.java)?.primaryClip?.singlePlainText()
            pasteHint = when {
                copied.isNullOrBlank() -> "剪贴板里没有可粘贴的文本"
                copied.length > MessageInput.MAX_CHARS -> "剪贴板文本超过 ${MessageInput.MAX_CHARS} 字，请分段粘贴"
                else -> { onText(copied); null }
            }
        }, enabled = enabled && text.isBlank()) { Text("从剪贴板粘贴") }
        pasteHint?.takeIf { text.isBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        OutlinedButton(onClick = {
            DatePickerDialog(context, { _, year, month, day -> onDate(LocalDate.of(year, month + 1, day)) },
                date.year, date.monthValue - 1, date.dayOfMonth).show()
        }, enabled = enabled) {
            Text("消息日期 · " + if (date == today) "今天" else DisplayTime.date(date, includeYear = true))
        }
        Text("“明天”等相对时间以消息日期为准。点击识别会将文字发送给 DeepSeek。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onRecognize, enabled = enabled && text.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("识别日程") }
    }
}

@Composable
private fun SourceLine(batch: MessageBatch?) {
    batch?.let {
        Text("${it.source.label} · ${DisplayTime.date(it.date)}", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MessageEvidence(text: String, showPreview: Boolean = false) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    if (showPreview || expanded) {
        Text(text, style = MaterialTheme.typography.bodyMedium,
            maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
    }
    TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp)) {
        Text(if (expanded) "收起原文" else "查看原文")
    }
}

@Composable
private fun WaitingMessage(batch: MessageBatch, enabled: Boolean, onRecognize: () -> Unit, onDismiss: () -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            SourceLine(batch)
            if (batch.phase != AnalysisPhase.QUEUED) {
                Text(if (batch.phase == AnalysisPhase.PROCESSING) "识别中或上次未完成"
                    else batch.error?.let(::aiMessage) ?: "识别失败", style = MaterialTheme.typography.titleSmall)
            }
            MessageEvidence(batch.text, showPreview = true)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onDismiss, enabled = enabled) { Text("忽略") }
                FilledTonalButton(onClick = onRecognize, enabled = enabled) {
                    Text(if (batch.phase == AnalysisPhase.QUEUED) "发送给 AI 识别" else "重新识别")
                }
            }
        }
    }
}

@Composable
private fun DraftItem(draft: MessageDraft, batch: MessageBatch?, enabled: Boolean, onOpen: () -> Unit,
    onIgnore: (() -> Unit)? = null) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SourceLine(batch)
            Text(draft.title, style = MaterialTheme.typography.titleMedium)
            val deadline = draft.savedDeadline || draft.savedEventId == null && draft.kind == SuggestionKind.DEADLINE
            Text(if (deadline) draft.deadline?.let { "截止 · ${it.display()}" } ?: "截止日期待补充"
                else draft.start?.let { DisplayTime.range(it, it.plusMinutes(draft.duration.toLong())) } ?: "开始时间待补充")
            if (draft.location.isNotBlank()) Text(draft.location, style = MaterialTheme.typography.bodyMedium)
            val detail = when {
                draft.ignored -> "已忽略"
                draft.savedEventId != null -> if (deadline) "已加入待办" else "已加入日程"
                deadline -> null
                DraftIssue.UNSUPPORTED_DURATION in draft.issues -> "原时长超出支持范围，请调整。"
                DraftIssue.DEFAULT_DURATION in draft.issues -> "使用预设时长 ${draft.duration} 分钟"
                else -> null
            }
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            MessageEvidence(batch?.text ?: draft.evidence)
            when {
                onIgnore != null -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onIgnore, enabled = enabled) { Text("忽略") }
                    FilledTonalButton(onClick = onOpen, enabled = enabled) { Text(if (deadline) "加入待办" else "核对并加入") }
                }
                draft.savedEventId != null -> TextButton(onClick = onOpen, enabled = enabled) { Text(if (deadline) "修改待办" else "修改日程") }
            }
        }
    }
}
