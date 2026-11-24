package com.lzx21.schedule.platform.refresh

import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.importer.TimetableSnapshot
import com.lzx21.schedule.domain.login.CredentialStore
import com.lzx21.schedule.domain.login.CredentialsRead
import com.lzx21.schedule.domain.repository.SettingsRepository
import com.lzx21.schedule.platform.bit.BitAuthFailure
import com.lzx21.schedule.platform.bit.BitRoute
import com.lzx21.schedule.platform.bit.BitSyncStep
import com.lzx21.schedule.platform.bit.BitTeachingCenterClient
import kotlinx.coroutines.CancellationException

sealed interface SchoolFetch {
    data class Captured(
        val snapshot: TimetableSnapshot,
        val semesterLabels: List<String> = emptyList(),
        val plan: CourseImportPlan? = null,
    ) : SchoolFetch

    data object LoginRequired : SchoolFetch
    data object Failed : SchoolFetch
}

/**
 * Pure-HTTP BIT teaching center fetcher: reuses in-memory session cookies first,
 * then performs at most one silent CAS/WebVPN login using encrypted local credentials.
 * Any CAPTCHA, SMS 2FA, or credential rejection immediately yields LoginRequired.
 */
internal class SchoolSnapshotFetcher(
    private val settings: SettingsRepository,
    private val credentials: CredentialStore,
    private val client: BitTeachingCenterClient = BitTeachingCenterClient(),
) {
    suspend fun fetch(onStage: (SyncStage) -> Unit = {}): SchoolFetch {
        return try {
            onStage(SyncStage.PREPARING)
            val config = settings.current()

            val cached = client.tryFetchWithSession(config, onStage)
            if (cached is BitSyncStep.Success) {
                return SchoolFetch.Captured(cached.plan.snapshot, cached.semesterLabels, cached.plan)
            }

            val saved = (credentials.load() as? CredentialsRead.Saved)?.credentials
                ?: return SchoolFetch.LoginRequired

            val step = client.loginAndFetch(
                username = saved.account,
                password = saved.password,
                settings = config,
                route = BitRoute.AUTO,
                allowInteractiveChallenge = false,
                onStage = onStage,
            )
            when (step) {
                is BitSyncStep.Success -> SchoolFetch.Captured(step.plan.snapshot, step.semesterLabels, step.plan)
                is BitSyncStep.CaptchaRequired, is BitSyncStep.SmsRequired -> SchoolFetch.LoginRequired
                is BitSyncStep.Failed -> when (step.reason) {
                    BitAuthFailure.INVALID_CREDENTIALS,
                    BitAuthFailure.CAPTCHA_INVALID,
                    BitAuthFailure.SMS_INVALID,
                    -> SchoolFetch.LoginRequired
                    BitAuthFailure.NETWORK,
                    BitAuthFailure.PROTOCOL,
                    BitAuthFailure.ACCESS_DENIED,
                    -> SchoolFetch.Failed
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            SchoolFetch.Failed
        }
    }
}
