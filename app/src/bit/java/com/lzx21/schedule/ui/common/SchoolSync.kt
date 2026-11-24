package com.lzx21.schedule.ui.common

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.lzx21.schedule.ScheduleApplication
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.ui.importer.BitImportActivity
import com.lzx21.schedule.ui.importer.SchoolVerificationActivity
import kotlinx.coroutines.launch

/** Background work never opens a page; only a visible foreground request may do so. */
suspend fun ComponentActivity.syncSchool(automatic: Boolean = false) {
    val refresher = (application as ScheduleApplication).container.refresher
    val outcome = refresher.run(automatic = automatic)
    showSyncSuccess(outcome)
    if (!automatic && (outcome == RefreshOutcome.LOGIN_REQUIRED || outcome == RefreshOutcome.FAILED)) {
        if (!isFinishing && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) openSchoolPage()
    }
}

fun ComponentActivity.openSchoolPage(review: Boolean = false) {
    lifecycleScope.launch {
        (application as ScheduleApplication).container.refresher.cancelAndJoin()
        if (!isFinishing && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            startActivity(Intent(this@openSchoolPage,
                if (review) BitImportActivity::class.java else SchoolVerificationActivity::class.java))
        }
    }
}
