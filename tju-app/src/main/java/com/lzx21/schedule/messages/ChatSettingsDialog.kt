package com.lzx21.schedule.messages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.lzx21.schedule.R
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lzx21.schedule.domain.messageimport.MessageSource

@Composable
internal fun ChatSettingsDialog(state: ChatCaptureState, settings: ChatNotificationSettings, onPermission: () -> Unit,
    onAiSettings: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("识别设置") }, text = {
        Column(Modifier.heightIn(max = 470.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("通知来源", style = MaterialTheme.typography.titleSmall)
            Text(if (state.permission) "已授权读取通知。下方只选择需要识别的应用。"
                else "先在安卓设置中允许「${stringResource(R.string.app_name)}」读取通知。", style = MaterialTheme.typography.bodySmall)
            if (!state.permission) FilledTonalButton(onClick = onPermission) { Text("开启通知使用权") }
            for (source in listOf(MessageSource.WECHAT, MessageSource.QQ, MessageSource.DINGTALK)) {
                SettingSwitch(source.label, checked = source in state.sources) { settings.setSource(source, it) }
            }
            HorizontalDivider()
            SettingSwitch("自动 AI 识别", state.cloud, onChange = settings::setCloud)
            Text("先在手机上筛出像日程的通知。开启后，候选正文会发送给 DeepSeek，使用你的 API 额度。关闭后可以逐条选择。", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onAiSettings, contentPadding = PaddingValues(0.dp)) { Text("设置 DeepSeek 密钥") }
            SettingSwitch("明确日程自动加入", state.autoAdd && state.cloud, enabled = state.cloud, onChange = settings::setAutoAdd)
            Text("原文需写明年月日或今天、明天、后天，并给出 24 小时制起止时间。发生冲突、改期或取消时请手动核对。", style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            Text("每天接收最多 ${ChatNotificationAutomation.DAILY_LIMIT} 条候选通知，记录保留 ${ChatNotificationAutomation.RETENTION_DAYS} 天。通知需要显示文字内容。", style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } })
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.semantics { contentDescription = label })
    }
}
