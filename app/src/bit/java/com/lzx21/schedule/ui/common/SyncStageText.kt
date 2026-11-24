package com.lzx21.schedule.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.lzx21.schedule.core.R
import com.lzx21.schedule.platform.refresh.SyncStage

@Composable
fun syncStageText(stage: SyncStage): String = stringResource(when (stage) {
    SyncStage.PREPARING -> R.string.sync_preparing
    SyncStage.LOGIN -> R.string.sync_login
    SyncStage.CONNECTING -> R.string.sync_connecting
    SyncStage.OPENING -> R.string.sync_opening
    SyncStage.READING -> R.string.sync_reading
    SyncStage.SAVING -> R.string.sync_saving
})

