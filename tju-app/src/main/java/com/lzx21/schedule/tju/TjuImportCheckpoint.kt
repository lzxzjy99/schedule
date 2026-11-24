package com.lzx21.schedule.tju

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class TjuImportCheckpoint(val lastStep: String?) {
    AUTHENTICATING("正在登录学校"),
    READING("正在读取学校排课"),
    REVIEW("等待核对和保存"),
    SAVING("正在保存课表"),
    SAVED(null),
    FAILED("导入失败"),
    CANCELLED("已结束导入"),
}

/** Stores only the last step so the home screen can explain an interrupted import. */
internal class TjuImportProgress(context: Context) {
    private val prefs = context.getSharedPreferences("tju-import-progress", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(prefs.getString("checkpoint", null)?.let { name ->
        TjuImportCheckpoint.entries.firstOrNull { it.name == name }
    })
    val checkpoint = state.asStateFlow()

    fun record(step: TjuImportCheckpoint) {
        prefs.edit { putString("checkpoint", step.name) }
        state.value = step
    }
}
