package com.lzx21.schedule.ui.common

import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import com.lzx21.schedule.core.R
import com.lzx21.schedule.domain.model.RefreshOutcome

/** Only a completed foreground sync produces feedback; skipped runs and old stored status do not. */
fun ComponentActivity.showSyncSuccess(outcome: RefreshOutcome?) {
    val text = when (outcome) {
        RefreshOutcome.UPDATED -> R.string.refresh_updated
        RefreshOutcome.UNCHANGED -> R.string.refresh_unchanged
        else -> return
    }
    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
