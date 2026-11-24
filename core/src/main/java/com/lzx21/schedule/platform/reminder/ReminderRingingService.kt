package com.lzx21.schedule.platform.reminder

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.lzx21.schedule.CoreAppHost
import com.lzx21.schedule.domain.reminder.ReceiptState
import com.lzx21.schedule.domain.reminder.ReminderRules
import com.lzx21.schedule.domain.repository.ReminderStore
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

open class ReminderRingingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val operations = Mutex()
    private var autoStop: Job? = null
    private lateinit var sound: AlarmPlayback
    protected open fun currentTime(): Instant = Instant.now()
    protected open fun createSound(): AlarmPlayback = AlarmSound(this)
    protected open fun reminderStore(): ReminderStore = (application as CoreAppHost).coreContainer.reminderStore
    protected open fun enterForeground() { startForeground(RingingNotification.ID, RingingNotification.build(this)) }
    override fun onCreate() { super.onCreate(); running = true; sound = createSound() }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        autoStop?.cancel()
        // The foreground deadline precedes any database work, including sticky restart.
        try { enterForeground() }
        catch (_: IllegalStateException) {
            // Android 15+ can reject a sticky media-service restore during boot.
            // Keep durable receipts for the coordinator's exact alarm or foreground retry.
            sound.stop()
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val stopping = intent?.action == RingingNotification.STOP
        if (stopping) sound.stop()
        scope.launch {
            operations.withLock {
                // An earlier command may have finished loading after this command arrived.
                autoStop?.cancel()
                try {
                    val store = reminderStore()
                    val source = store.snapshot()
                    if (stopping) {
                        store.dismiss(source.receipts.filter { it.state == ReceiptState.RINGING }.map { it.key })
                        finishCommand(startId)
                    } else {
                        val now = currentTime()
                        val items = ReminderRules.ringing(source, now = now)
                        if (items.isEmpty() || !AndroidReminders(this@ReminderRingingService).access().notifications) finishCommand(startId)
                        else {
                            val playing = sound.start()
                            getSystemService(android.app.NotificationManager::class.java).notify(RingingNotification.ID,
                                RingingNotification.build(this@ReminderRingingService, items, failed = !playing))
                            if (playing) {
                                val maxTimeoutAt = minOf(now.plusMillis(ReminderRules.MAX_RINGING_MILLIS), items.maxOf { it.end })
                                autoStop = scope.launch {
                                    delay(Duration.between(now, maxTimeoutAt).toMillis())
                                    operations.withLock {
                                        try {
                                            store.dismiss(store.snapshot().receipts.filter { it.state == ReceiptState.RINGING }.map { it.key })
                                        } catch (cancelled: CancellationException) { throw cancelled }
                                        catch (_: Exception) { /* Stop playback even if persisting dismissal fails. */ }
                                        finishCommand(startId)
                                    }
                                }
                            }
                        }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { finishCommand(startId) }
            }
        }
        return if (stopping) START_NOT_STICKY else START_STICKY
    }
    private fun finishCommand(startId: Int) {
        sound.stop()
        if (stopSelfResult(startId)) stopForeground(STOP_FOREGROUND_REMOVE)
    }
    override fun onDestroy() { running = false; sound.stop(); scope.cancel(); super.onDestroy() }
    companion object { @Volatile var running = false; private set }
}
