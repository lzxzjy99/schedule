package com.lzx21.schedule.ui.importer

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lzx21.schedule.ScheduleApplication
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.platform.bit.BitRoute
import com.lzx21.schedule.ui.common.showSyncSuccess
import com.lzx21.schedule.ui.common.syncStageText
import com.lzx21.schedule.ui.theme.ScheduleTheme

/** Native pure-HTTP BIT CAS + WebVPN login and verification flow (no embedded browser engine). */
class SchoolVerificationActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ScheduleApplication).container
        val model = ViewModelProvider(this, viewModelFactory {
            initializer {
                SchoolVerificationViewModel(
                    container.settings,
                    container.credentials,
                    container.refresher,
                    container.bitClient,
                )
            }
        })[SchoolVerificationViewModel::class.java]
        setContent { ScheduleTheme { Screen(model) } }
    }

    @Composable
    private fun Screen(model: SchoolVerificationViewModel) {
        var account by rememberSaveable { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var rememberLogin by rememberSaveable { mutableStateOf(true) }
        var captchaCode by rememberSaveable { mutableStateOf("") }
        var smsCode by rememberSaveable { mutableStateOf("") }
        var trustDevice by rememberSaveable { mutableStateOf(true) }

        LaunchedEffect(model.ready, model.savedAccount) {
            if (model.ready && account.isEmpty() && model.savedAccount.isNotEmpty()) {
                account = model.savedAccount
            }
        }
        LaunchedEffect(model.initializationFailed) {
            if (model.initializationFailed) {
                Toast.makeText(this@SchoolVerificationActivity, R.string.verify_failed, Toast.LENGTH_LONG).show()
                finish()
            }
        }
        LaunchedEffect(model.result) {
            when (val outcome = model.result) {
                RefreshOutcome.UPDATED, RefreshOutcome.UNCHANGED -> {
                    showSyncSuccess(outcome)
                    finish()
                }
                RefreshOutcome.REVIEW_REQUIRED -> {
                    startActivity(Intent(this@SchoolVerificationActivity, BitImportActivity::class.java))
                    finish()
                }
                else -> Unit
            }
        }

        val inChallenge = model.captchaImage != null || model.smsMaskedPhone != null
        BackHandler {
            if (model.busy) return@BackHandler
            if (inChallenge) {
                captchaCode = ""
                smsCode = ""
                model.cancelChallenge()
            } else {
                finish()
            }
        }

        Scaffold(
            topBar = {
                Column(Modifier.statusBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = ::finish, enabled = !model.busy) {
                            Text(stringResource(R.string.import_close))
                        }
                        Text(
                            stringResource(R.string.verify_title),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    model.expected?.let { config ->
                        Text(
                            "${config.semester.name} · 教学中心直连同步",
                            Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .navigationBarsPadding()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    model.captchaImage != null -> {
                        val imageBytes = model.captchaImage!!
                        val bitmap = remember(imageBytes) {
                            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)?.asImageBitmap()
                        }
                        Text(stringResource(R.string.browser_captcha_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            "请输入下方学校统一认证图形验证码后继续读取课表。",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (bitmap != null) {
                            Image(
                                bitmap = bitmap,
                                contentDescription = "学校图形验证码",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().height(72.dp),
                            )
                        }
                        OutlinedTextField(
                            value = captchaCode,
                            onValueChange = { captchaCode = it.take(12) },
                            label = { Text("图形验证码") },
                            singleLine = true,
                            enabled = !model.busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { model.submitCaptcha(captchaCode) },
                                enabled = !model.busy && captchaCode.isNotBlank(),
                                modifier = Modifier.weight(1f),
                            ) { Text("提交并同步") }
                            OutlinedButton(
                                onClick = { captchaCode = ""; model.refreshCaptcha() },
                                enabled = !model.busy,
                            ) { Text("换一张") }
                        }
                        TextButton(
                            onClick = { captchaCode = ""; model.cancelChallenge() },
                            enabled = !model.busy,
                        ) { Text("返回修改账号密码") }
                    }

                    model.smsMaskedPhone != null -> {
                        Text("短信二次验证", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "学校统一认证已向 ${model.smsMaskedPhone} 发送短信验证码，请输入后继续同步课表。",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        OutlinedTextField(
                            value = smsCode,
                            onValueChange = { smsCode = it.filter(Char::isDigit).take(8) },
                            label = { Text("短信验证码") },
                            singleLine = true,
                            enabled = !model.busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = trustDevice,
                                onCheckedChange = { trustDevice = it },
                                enabled = !model.busy,
                            )
                            Text("信任此设备（减少后续短信验证）", style = MaterialTheme.typography.bodyMedium)
                        }
                        Button(
                            onClick = { model.submitSmsCode(smsCode, trustDevice) },
                            enabled = !model.busy && smsCode.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("验证并读取课表") }
                        TextButton(
                            onClick = { smsCode = ""; model.cancelChallenge() },
                            enabled = !model.busy,
                        ) { Text("返回修改账号密码") }
                    }

                    else -> {
                        Text(
                            "直接通过北理工统一身份认证与教学中心接口读取课表，无需内置浏览器，账号密码仅在本机加密保存。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text("网络线路", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                BitRoute.AUTO to "自动",
                                BitRoute.CAMPUS to "校园网",
                                BitRoute.WEBVPN to "校外 WebVPN",
                            ).forEach { (value, label) ->
                                FilterChip(
                                    selected = model.route == value,
                                    onClick = { model.route = value },
                                    enabled = !model.busy,
                                    label = { Text(label) },
                                )
                            }
                        }
                        if (model.savedLoginUnavailable) {
                            Text(
                                stringResource(R.string.browser_login_unavailable),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (model.hasSavedLogin) {
                            ElevatedCard(Modifier.fillMaxWidth()) {
                                Column(
                                    Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("已保存学号：${model.savedAccount}", style = MaterialTheme.typography.titleSmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = model::loginWithSaved,
                                            enabled = model.ready && !model.busy,
                                        ) { Text(stringResource(R.string.browser_login_use_saved)) }
                                        TextButton(
                                            onClick = model::forgetSavedLogin,
                                            enabled = !model.busy,
                                        ) { Text(stringResource(R.string.browser_login_forget)) }
                                    }
                                }
                            }
                        } else if (model.savedLoginUnavailable) {
                            TextButton(
                                onClick = model::forgetSavedLogin,
                                enabled = !model.busy,
                            ) { Text(stringResource(R.string.browser_login_forget)) }
                        }

                        OutlinedTextField(
                            value = account,
                            onValueChange = { account = it },
                            label = { Text(stringResource(R.string.browser_login_account)) },
                            singleLine = true,
                            enabled = model.ready && !model.busy,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.browser_login_password)) },
                            singleLine = true,
                            enabled = model.ready && !model.busy,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = rememberLogin,
                                onCheckedChange = { rememberLogin = it },
                                enabled = !model.busy,
                            )
                            Text("加密保存账号密码，用于后台自动同步", style = MaterialTheme.typography.bodyMedium)
                        }
                        Button(
                            onClick = { model.loginWithInput(account, password, rememberLogin) },
                            enabled = model.ready && !model.busy && account.isNotBlank() && password.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("登录并同步课表") }
                    }
                }

                model.progress.stage?.let { stage ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${model.progress.percent}% · ${syncStageText(stage)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        LinearProgressIndicator(
                            progress = { model.progress.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                model.errorMessage?.let { message ->
                    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
