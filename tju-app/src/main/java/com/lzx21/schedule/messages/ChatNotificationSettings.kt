package com.lzx21.schedule.messages

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.lzx21.schedule.domain.messageimport.MessageSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class ChatCaptureState(
    val permission: Boolean,
    val sources: Map<MessageSource, Long>,
    val cloud: Boolean,
    val autoAdd: Boolean,
)

internal class ChatNotificationSettings(private val context: Context) {
    private val store = context.getSharedPreferences("chat-notification-schedule", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(read())
    val state = current.asStateFlow()

    fun refresh() { current.value = read() }
    fun setSource(source: MessageSource, enabled: Boolean) {
        store.edit().apply { if (enabled) putLong(source.name, System.currentTimeMillis()) else remove(source.name) }.apply()
        refresh()
    }
    fun setCloud(enabled: Boolean) {
        store.edit().putBoolean("cloud", enabled).apply()
        refresh()
    }
    fun setAutoAdd(enabled: Boolean) {
        store.edit().putBoolean("autoAdd", enabled).apply()
        refresh()
    }
    fun canCapture(source: MessageSource, time: Long): Boolean {
        val since = state.value.sources[source] ?: return false
        return time >= since && hasPermission()
    }
    fun canSend(source: MessageSource, capturedAt: Long) = state.value.cloud && canCapture(source, capturedAt)
    fun systemSettings() = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    private fun hasPermission() = if (Build.VERSION.SDK_INT >= 27) {
        context.getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(context, ChatNotificationListener::class.java))
    } else context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    private fun read() = ChatCaptureState(hasPermission(), MessageSource.entries.filter { it != MessageSource.PASTE }
        .mapNotNull { source -> store.getLong(source.name, 0L).takeIf { it > 0 }?.let { source to it } }.toMap(),
        store.getBoolean("cloud", false), store.getBoolean("autoAdd", false))
}
