package com.lzx21.schedule.tju

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lzx21.schedule.ScheduleApplication
import com.lzx21.schedule.domain.importer.WeekPatternParser
import com.lzx21.schedule.domain.time.TjuAcademicCalendar
import java.time.LocalDate
import com.lzx21.schedule.ui.home.CourseDisplay
import com.lzx21.schedule.ui.theme.ScheduleTheme

class TjuImportActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val container = (application as ScheduleApplication).container
        val model = ViewModelProvider(this, viewModelFactory {
            initializer { TjuImportViewModel(container.settings, container.timetables, container.tjuImportProgress::record) }
        })[TjuImportViewModel::class.java]
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            ScheduleTheme {
                TjuImportScreen(state, model, onExit = ::finish, onShowDate = { date ->
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_WEEK_DATE, date.toString()))
                    finish()
                })
            }
        }
    }

    internal companion object {
        const val EXTRA_WEEK_DATE = "com.lzx21.schedule.tju.WEEK_DATE"
    }
}

@Composable
internal fun TjuImportScreen(state: TjuImportState, model: TjuImportViewModel,
    onExit: () -> Unit, onShowDate: (LocalDate) -> Unit) {
    var confirmExit by remember { mutableStateOf(false) }
    val preview = state.preview
    fun close() {
        if (state.saving) return
        if (!state.saved && (state.stage in setOf(TjuStage.SIGNING_IN, TjuStage.READING) || preview != null)) {
            confirmExit = true
        } else onExit()
    }
    BackHandler { close() }
    Scaffold(modifier = Modifier.statusBarsPadding().navigationBarsPadding().imePadding(), topBar = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = ::close, enabled = !state.saving) { Text("返回") }
            Text("天津大学课表导入", style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 12.dp, end = 12.dp))
        }
    }) { inset ->
        val modifier = Modifier.padding(inset)
        when {
            state.saved && preview != null -> Saved(preview, onShowDate, modifier)
            preview != null -> Preview(preview, state, model::save, modifier)
            else -> Login(state, model, modifier)
        }
    }
    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("结束本次导入？") },
        text = { Text("本次读取的课程还没有保存到课表。") },
        confirmButton = { TextButton(onClick = {
            model.abandon()
            onExit()
        }) { Text("结束导入") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("继续导入") } },
    )
}

@Composable
private fun Saved(preview: TjuPreview, onShowDate: (LocalDate) -> Unit, modifier: Modifier) {
    val week = preview.weekToShow(LocalDate.now(TjuAcademicCalendar.zone))
    Column(modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("课表已保存", style = MaterialTheme.typography.headlineSmall)
        Text("已保存 " + preview.plan.courses.size + " 门课程，" + preview.plan.meetings.size + " 条排课。")
        Button(onClick = { onShowDate(TjuAcademicCalendar.monday(week, preview.plan.semester)) },
            modifier = Modifier.fillMaxWidth()) { Text("查看第 " + week + " 周课表") }
    }
}

@Composable
private fun Login(state: TjuImportState, model: TjuImportViewModel, modifier: Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var account by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var password by remember { mutableStateOf(TextFieldValue()) }
    var code by rememberSaveable(state.image, stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    val image = remember(state.image) {
        state.image?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(state.settings?.semester?.name.orEmpty(), style = MaterialTheme.typography.titleMedium)
            Text("使用天津大学统一认证，读取本科主修课表。请核对学期和第 1 周日期。",
                style = MaterialTheme.typography.bodyMedium)
            state.settings?.let { Text("第 1 周周一  " + it.weekOneMonday, style = MaterialTheme.typography.bodySmall) }
        }
        if (state.stage != null) item {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(when (state.stage) {
                TjuStage.CONNECTING -> "正在向学校获取验证码…"
                TjuStage.SIGNING_IN -> "正在登录天津大学…"
                TjuStage.READING -> "正在读取课程与排课…"
            }, modifier = Modifier.padding(top = 8.dp))
        }
        state.issue?.let { issue ->
            item { Text(problemText(issue, state.formatPart), color = MaterialTheme.colorScheme.error) }
        }
        if (image != null) {
            item {
                OutlinedTextField(account, { if (it.text.length <= 64) account = it }, label = { Text("统一认证账号") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
            item {
                OutlinedTextField(password, { if (it.text.length <= 128) password = it }, label = { Text("统一认证密码") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Image(image, contentDescription = "学校图形验证码", modifier = Modifier.size(124.dp, 48.dp), contentScale = ContentScale.Fit)
                    TextButton(onClick = model::refreshCode) { Text("换一张") }
                }
                OutlinedTextField(code, { if (it.text.length <= 12) code = it }, label = { Text("验证码") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
            item {
                Button(onClick = {
                    focus.clearFocus()
                    keyboard?.hide()
                    model.submit(account.text, password.text, code.text)
                    password = TextFieldValue()
                }, enabled = account.text.isNotBlank() && password.text.isNotBlank() && code.text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()) { Text("登录并读取课表") }
            }
        } else if (state.stage == null) {
            item {
                if (state.image != null) Text("验证码图片无法显示。", color = MaterialTheme.colorScheme.error)
                Button(onClick = model::connect, modifier = Modifier.fillMaxWidth()) { Text("重新获取验证码") }
            }
        }
    }
}

@Composable
private fun Preview(preview: TjuPreview, state: TjuImportState, onSave: (Boolean) -> Unit, modifier: Modifier) {
    val plan = preview.plan
    var reviewed by remember(preview) { mutableStateOf(false) }
    var confirm by remember(preview) { mutableStateOf(false) }
    val meetingsByCourse = remember(plan) { plan.meetings.groupBy { it.courseId } }
    val removed = remember(preview) {
        val ids = plan.meetings.map { it.id }.toSet()
        preview.previous?.meetings.orEmpty().count { it.id !in ids }
    }
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("核对课表", style = MaterialTheme.typography.headlineSmall)
            Text(plan.semester.name + " · 第 1 周周一 " + plan.semester.weekOneMonday)
            Text("读取到 " + plan.courses.size + " 门课程，" + plan.meetings.size + " 条排课")
            state.issue?.let { Text(problemText(it), color = MaterialTheme.colorScheme.error) }
            if (plan.conflicts.isNotEmpty()) {
                Text("发现 " + plan.conflicts.size + " 处排课重叠，请与教务课表核对。", color = MaterialTheme.colorScheme.error)
                Row {
                    Checkbox(checked = reviewed, onCheckedChange = { reviewed = it }, enabled = !state.saving)
                    Text("我已核对重叠排课", modifier = Modifier.padding(top = 14.dp))
                }
            }
            Button(onClick = {
                if (preview.previous == null) onSave(reviewed) else confirm = true
            }, enabled = !state.saving && (plan.conflicts.isEmpty() || reviewed),
                modifier = Modifier.fillMaxWidth()) { Text(if (state.saving) "正在保存…" else "保存到课表") }
        }
        items(plan.courses, key = { it.id }) { course ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(course.name, style = MaterialTheme.typography.titleMedium)
                    meetingsByCourse[course.id].orEmpty().forEach { rule ->
                        Text(CourseDisplay.weekdays[rule.weekday - 1] + "  " + CourseDisplay.time(rule) + "  " + rule.location)
                        Text(WeekPatternParser.format(rule.weeks), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("替换本学期课表？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("本次读取的排课会替换当前学期的学校课程。个人日程会保留。")
                if (removed > 0) Text("原课表中有 " + removed + " 条排课会移除，请确认新课表完整。")
            }
        },
        confirmButton = { TextButton(onClick = { confirm = false; onSave(reviewed) }) { Text("确认保存") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("返回核对") } })
}

private fun problemText(issue: TjuProblem, formatPart: TjuFormatPart? = null) = when (issue) {
    TjuProblem.NETWORK -> "连接学校失败或超时。请检查网络后重试。"
    TjuProblem.LOGIN_PAGE -> "学校认证页面暂不兼容。请稍后重新获取验证码。"
    TjuProblem.CAPTCHA -> "未能读取验证码。请重新获取。"
    TjuProblem.REJECTED -> "学校未完成认证。请核对账号、密码和验证码，或在学校网页检查额外验证。"
    TjuProblem.ACCESS -> "学校拒绝访问。请确认设备能访问天津大学教务系统。"
    TjuProblem.SESSION -> "教务登录已失效。请重新获取验证码并登录。"
    TjuProblem.SEMESTER -> "教务系统未找到当前选择的学期。请返回设置核对学年和学期。"
    TjuProblem.FORMAT -> formatPart?.let { "未能读取" + it.label + "（" + it.code + "）。原课表已保留。" }
        ?: "未识别到完整的本科主修排课。原课表已保留。"
    TjuProblem.STORAGE -> "保存前课表或设置状态有变化，或本地存储不可用。请重新导入。"
}
