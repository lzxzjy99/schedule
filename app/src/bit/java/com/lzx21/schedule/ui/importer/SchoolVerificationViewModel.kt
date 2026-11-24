package com.lzx21.schedule.ui.importer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lzx21.schedule.domain.login.CredentialStore
import com.lzx21.schedule.domain.login.CredentialsRead
import com.lzx21.schedule.domain.login.LoginCredentials
import com.lzx21.schedule.domain.login.LoginInputRules
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.platform.bit.BitPendingCaptcha
import com.lzx21.schedule.platform.bit.BitPendingSms
import com.lzx21.schedule.platform.bit.BitRoute
import com.lzx21.schedule.platform.bit.BitSyncStep
import com.lzx21.schedule.platform.bit.BitTeachingCenterClient
import com.lzx21.schedule.platform.refresh.SchoolFetch
import com.lzx21.schedule.platform.refresh.SyncProgress
import com.lzx21.schedule.platform.refresh.SyncStage
import com.lzx21.schedule.platform.refresh.TimetableRefresher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Retains BIT pure-HTTP login, CAPTCHA/SMS challenges, and save progress across configuration changes. */
internal class SchoolVerificationViewModel(
    private val settings: SettingsRepository,
    private val credentials: CredentialStore,
    private val refresher: TimetableRefresher,
    private val client: BitTeachingCenterClient = BitTeachingCenterClient(),
) : ViewModel() {
    var ready by mutableStateOf(false)
        private set
    var initializationFailed by mutableStateOf(false)
        private set
    var expected by mutableStateOf<AppSettings?>(null)
        private set
    var hasSavedLogin by mutableStateOf(false)
        private set
    var savedAccount by mutableStateOf("")
        private set
    var savedLoginUnavailable by mutableStateOf(false)
        private set
    var route by mutableStateOf(BitRoute.AUTO)
    var busy by mutableStateOf(false)
        private set
    var progress by mutableStateOf(SyncProgress())
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var result by mutableStateOf<RefreshOutcome?>(null)
        private set
    var captchaImage by mutableStateOf<ByteArray?>(null)
        private set
    var smsMaskedPhone by mutableStateOf<String?>(null)
        private set

    private var pendingCaptcha: BitPendingCaptcha? = null
    private var pendingSms: BitPendingSms? = null
    private var rememberOnSuccess = false
    private var activeCredentials: LoginCredentials? = null
    private var runningJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                expected = settings.current()
                when (val read = credentials.load()) {
                    is CredentialsRead.Saved -> {
                        hasSavedLogin = true
                        savedAccount = read.credentials.account
                        savedLoginUnavailable = false
                    }
                    CredentialsRead.Unavailable -> {
                        hasSavedLogin = false
                        savedAccount = ""
                        savedLoginUnavailable = true
                    }
                    CredentialsRead.Empty -> {
                        hasSavedLogin = false
                        savedAccount = ""
                        savedLoginUnavailable = false
                    }
                }
                ready = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                initializationFailed = true
            }
        }
    }

    fun loginWithInput(account: String, password: String, rememberLogin: Boolean) {
        val cleanAccount = account.trim()
        if (LoginInputRules.validate(cleanAccount, password) != null) {
            errorMessage = "请输入有效的学号和密码"
            return
        }
        startLogin(LoginCredentials(cleanAccount, password), rememberLogin)
    }

    fun loginWithSaved() {
        if (!ready || busy) return
        runningJob = viewModelScope.launch {
            val saved = (credentials.load() as? CredentialsRead.Saved)?.credentials
            if (saved == null) {
                hasSavedLogin = false
                errorMessage = "未能读取已保存的登录信息，请手动输入"
                return@launch
            }
            executeLogin(saved, rememberLogin = false)
        }
    }

    fun forgetSavedLogin() {
        if (busy) return
        viewModelScope.launch {
            if (credentials.clear()) {
                client.clearSession()
                hasSavedLogin = false
                savedAccount = ""
                savedLoginUnavailable = false
                errorMessage = null
            } else {
                errorMessage = "清除已保存登录信息失败，请重试"
            }
        }
    }

    fun submitCaptcha(code: String) {
        val challenge = pendingCaptcha ?: return
        if (busy) return
        val trimmed = code.trim()
        if (trimmed.isEmpty()) {
            errorMessage = "请输入图形验证码"
            return
        }
        runningJob = viewModelScope.launch {
            busy = true
            errorMessage = null
            try {
                val step = client.continueWithCaptcha(challenge, trimmed) { advance(it) }
                handleStep(step)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorMessage = "提交验证码失败，请重试"
            } finally {
                busy = false
            }
        }
    }

    fun refreshCaptcha() {
        val challenge = pendingCaptcha ?: return
        if (busy) return
        runningJob = viewModelScope.launch {
            busy = true
            errorMessage = null
            try {
                val refreshed = client.refreshCaptcha(challenge)
                if (refreshed != null) {
                    pendingCaptcha = refreshed
                    captchaImage = refreshed.challenge.imageBytes
                } else {
                    errorMessage = "未能刷新验证码，请重新发起登录"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorMessage = "刷新验证码失败，请检查网络"
            } finally {
                busy = false
            }
        }
    }

    fun submitSmsCode(code: String, trustDevice: Boolean) {
        val challenge = pendingSms ?: return
        if (busy) return
        val trimmed = code.trim()
        if (trimmed.isEmpty()) {
            errorMessage = "请输入短信验证码"
            return
        }
        runningJob = viewModelScope.launch {
            busy = true
            errorMessage = null
            try {
                val step = client.continueWithSms(challenge, trimmed, trustDevice) { advance(it) }
                handleStep(step)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                errorMessage = "提交短信验证码失败，请重试"
            } finally {
                busy = false
            }
        }
    }

    fun cancelChallenge() {
        if (busy) return
        pendingCaptcha = null
        pendingSms = null
        captchaImage = null
        smsMaskedPhone = null
        errorMessage = null
        progress = SyncProgress()
    }

    private fun startLogin(login: LoginCredentials, rememberLogin: Boolean) {
        if (!ready || busy) return
        runningJob = viewModelScope.launch {
            executeLogin(login, rememberLogin)
        }
    }

    private suspend fun executeLogin(login: LoginCredentials, rememberLogin: Boolean) {
        val config = expected ?: return
        busy = true
        errorMessage = null
        result = null
        pendingCaptcha = null
        pendingSms = null
        captchaImage = null
        smsMaskedPhone = null
        activeCredentials = login
        rememberOnSuccess = rememberLogin
        progress = SyncProgress().advance(SyncStage.PREPARING)
        try {
            val step = client.loginAndFetch(
                username = login.account,
                password = login.password,
                settings = config,
                route = route,
                allowInteractiveChallenge = true,
                onStage = ::advance,
            )
            handleStep(step)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            errorMessage = "同步过程异常，请重试"
        } finally {
            busy = false
        }
    }

    private suspend fun handleStep(step: BitSyncStep) {
        when (step) {
            is BitSyncStep.CaptchaRequired -> {
                pendingCaptcha = step.pending
                pendingSms = null
                captchaImage = step.pending.challenge.imageBytes
                smsMaskedPhone = null
                errorMessage = null
            }
            is BitSyncStep.SmsRequired -> {
                pendingSms = step.pending
                pendingCaptcha = null
                captchaImage = null
                smsMaskedPhone = step.pending.challenge.maskedPhone
                errorMessage = null
            }
            is BitSyncStep.Failed -> {
                errorMessage = step.message
                progress = progress.copy(failedAt = progress.stage)
            }
            is BitSyncStep.Success -> {
                pendingCaptcha = null
                pendingSms = null
                captchaImage = null
                smsMaskedPhone = null
                if (rememberOnSuccess) {
                    activeCredentials?.let { creds ->
                        if (credentials.save(creds)) {
                            hasSavedLogin = true
                            savedAccount = creds.account
                            savedLoginUnavailable = false
                        }
                    }
                }
                advance(SyncStage.SAVING)
                val outcome = refresher.run(
                    captured = SchoolFetch.Captured(step.plan.snapshot, step.semesterLabels, step.plan),
                    expectedSettings = expected,
                ) ?: RefreshOutcome.FAILED
                result = outcome
                if (outcome in setOf(RefreshOutcome.UPDATED, RefreshOutcome.UNCHANGED)) {
                    progress = progress.copy(stage = null, percent = 100, failedAt = null)
                } else if (outcome == RefreshOutcome.FAILED) {
                    errorMessage = "保存课表失败，请重试"
                    progress = progress.copy(failedAt = SyncStage.SAVING)
                }
            }
        }
    }

    private fun advance(stage: SyncStage) {
        progress = progress.advance(stage)
    }

    override fun onCleared() {
        runningJob?.cancel()
        super.onCleared()
    }
}
