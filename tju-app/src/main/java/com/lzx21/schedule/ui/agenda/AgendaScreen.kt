package com.lzx21.schedule.ui.agenda

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lzx21.schedule.domain.model.PersonalEvent
import com.lzx21.schedule.domain.model.DeadlineTask
import com.lzx21.schedule.domain.repository.EventRead
import com.lzx21.schedule.domain.repository.EventRepository
import com.lzx21.schedule.domain.time.BitAcademicCalendar
import com.lzx21.schedule.ui.common.DisplayTime
import com.lzx21.schedule.ui.home.TimetableUiState
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class AgendaPage { TODAY, WEEK, DEADLINES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgendaScreen(state: TimetableUiState, repository: EventRepository, now: LocalDateTime,
    onCreate: (LocalDateTime) -> Unit, onEdit: (PersonalEvent) -> Unit, onInbox: () -> Unit, onBack: () -> Unit,
    savedDate: LocalDate?, onDateShown: () -> Unit, deadlines: DeadlineEditorViewModel) {
    var page by rememberSaveable { mutableStateOf(AgendaPage.TODAY) }
    val weekly = page == AgendaPage.WEEK
    val today = now.toLocalDate()
    LaunchedEffect(savedDate) {
        if (savedDate != null) {
            if (savedDate != today) page = AgendaPage.WEEK
            onDateShown()
        }
    }
    val monday = BitAcademicCalendar.monday(state.week, state.settings.semester)
    val firstDate = if (weekly) monday else today
    val end = firstDate.plusDays(if (weekly) 7 else 1)
    val flow = remember(repository, firstDate, end) { repository.observeRange(firstDate.atStartOfDay(), end.atStartOfDay()) }
    val read by flow.collectAsStateWithLifecycle(initialValue = EventRead.Loading)
    val events = (read as? EventRead.Ready)?.events.orEmpty().sortedBy { it.start }
    val newEvent = {
        val start = if (today >= firstDate && today < end) {
            now.withSecond(0).withNano(0).plusMinutes(15L - now.minute % 15)
        } else firstDate.atTime(9, 0)
        onCreate(start)
    }
    val days = events.groupBy { maxOf(it.start.toLocalDate(), firstDate) }
    Scaffold(topBar = {
        Column {
            TopAppBar(title = { Text("日程") }, navigationIcon = {
                TextButton(onClick = onBack) { Text("返回") }
            }, actions = {
                TextButton(onClick = onInbox) { Text("消息收件箱") }
            })
            PrimaryTabRow(selectedTabIndex = page.ordinal) {
                Tab(selected = page == AgendaPage.TODAY, onClick = { page = AgendaPage.TODAY }, text = { Text("今天") })
                Tab(selected = weekly, onClick = { page = AgendaPage.WEEK }, text = {
                    Text(if (today >= monday && today < monday.plusDays(7)) "本周" else "第 ${state.week} 周")
                })
                Tab(selected = page == AgendaPage.DEADLINES, onClick = { page = AgendaPage.DEADLINES },
                    text = { Text("截止待办") })
            }
        }
    }) { padding ->
        if (page == AgendaPage.DEADLINES) {
            DeadlineList(deadlines, now, Modifier.fillMaxSize().padding(padding))
        } else LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (weekly) "${DisplayTime.date(monday)}—${DisplayTime.date(end.minusDays(1))}" else DisplayTime.date(today),
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Button(onClick = newEvent) { Text("＋ 新建") }
                }
            }
            when (read) {
                EventRead.Loading -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                EventRead.Unavailable -> item { Text("暂时无法读取日程", color = MaterialTheme.colorScheme.error) }
                is EventRead.Ready -> {
                    if (events.isEmpty()) item {
                        Text(if (weekly) "这周还没有日程" else "今天还没有日程",
                            Modifier.padding(top = 28.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                    days.forEach { (date, daily) ->
                        if (weekly) item(key = date.toString()) {
                            Text(date.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE)),
                                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary)
                        }
                        items(daily, key = { it.occurrenceId }) { event -> AgendaItem(event, now, onEdit = { onEdit(event) }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgendaItem(event: PersonalEvent, now: LocalDateTime, onEdit: () -> Unit) {
    val active = now >= event.start && now < event.end
    val elapsed = now >= event.end
    Surface(shape = MaterialTheme.shapes.medium,
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().clickable(onClickLabel = "修改日程", onClick = onEdit).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(event.title, style = MaterialTheme.typography.titleMedium)
                Text(DisplayTime.range(event.start, event.end), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (event.repeat.active) Text(event.repeat.frequency.label, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                if (event.location.isNotEmpty()) Text(event.location, style = MaterialTheme.typography.bodySmall)
            }
            if (active || elapsed) Text(if (active) "进行中" else "已结束", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun DeadlineList(model: DeadlineEditorViewModel, now: LocalDateTime, modifier: Modifier) {
    val read by model.tasks.collectAsStateWithLifecycle()
    var showDone by rememberSaveable { mutableStateOf(false) }
    LazyColumn(modifier, contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("按截止时间排序", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { model.create(now.toLocalDate()) }) { Text("＋ 新建待办") }
            }
        }
        when (val state = read) {
            DeadlineRead.Loading -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            DeadlineRead.Failed -> item { Text("暂时无法读取待办", color = MaterialTheme.colorScheme.error) }
            is DeadlineRead.Ready -> {
                val (done, pending) = state.tasks.partition { it.done }
                if (pending.isEmpty()) item {
                    Text(if (done.isEmpty()) "还没有截止待办" else "待办都已完成", Modifier.padding(top = 20.dp))
                }
                items(pending, key = { it.id }) { task -> DeadlineItem(task, now, model) }
                if (done.isNotEmpty()) item {
                    TextButton(onClick = { showDone = !showDone }) {
                        Text(if (showDone) "收起已完成（${done.size}）" else "查看已完成（${done.size}）")
                    }
                }
                if (showDone) items(done, key = { it.id }) { task -> DeadlineItem(task, now, model) }
            }
        }
    }
}

@Composable
private fun DeadlineItem(task: DeadlineTask, now: LocalDateTime, model: DeadlineEditorViewModel) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = task.done, onCheckedChange = { model.toggle(task, it) },
                modifier = Modifier.semantics { contentDescription = if (task.done) "重新打开${task.title}" else "完成${task.title}" })
            Column(Modifier.weight(1f).clickable(onClickLabel = "修改待办") { model.edit(task) }
                .padding(vertical = 12.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(task.title, style = MaterialTheme.typography.titleMedium)
                val overdue = !task.done && task.due.hasPassed(now)
                Text((if (overdue) "已逾期 · " else "截止 · ") + task.due.display(), style = MaterialTheme.typography.bodyMedium,
                    color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
