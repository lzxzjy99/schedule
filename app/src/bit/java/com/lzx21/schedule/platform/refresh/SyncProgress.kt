package com.lzx21.schedule.platform.refresh

enum class SyncStage(val percent: Int) { PREPARING(5), CONNECTING(15), LOGIN(35), OPENING(65), READING(85), SAVING(95) }

/** Stage completion, never an estimate of the school's network transfer. */
data class SyncProgress(val stage: SyncStage? = null, val failedAt: SyncStage? = null, val percent: Int = 0) {
    fun advance(next: SyncStage) = copy(stage = next, percent = maxOf(percent, next.percent), failedAt = null)
}
