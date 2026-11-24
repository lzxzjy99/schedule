package com.lzx21.schedule.messages

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.lzx21.schedule.ScheduleApplication

class ChatNotificationListener : NotificationListenerService() {
    private val automation get() = (application as ScheduleApplication).container.chatNotifications

    override fun onListenerConnected() = automation.refresh()
    override fun onListenerDisconnected() = automation.refresh()

    override fun onNotificationPosted(posted: StatusBarNotification) {
        val source = NotificationScheduleRules.source(posted.packageName) ?: return
        if (!automation.settings.canCapture(source, posted.postTime)) return
        val notification = posted.notification
        if (notification.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT) != 0) return
        val messages = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)?.messages.orEmpty()
        val parts = if (messages.isNotEmpty()) messages.takeLast(10).map {
            val time = it.timestamp.takeIf { value -> value in 1..posted.postTime } ?: posted.postTime
            it.text to time
        } else {
            val extras = notification.extras ?: return
            val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.takeIf { it.isNotBlank() }
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            listOf(text to posted.postTime)
        }
        parts.forEach { (text, time) ->
            val candidate = NotificationScheduleRules.candidate(text) ?: return@forEach
            if (automation.settings.canCapture(source, time)) automation.capture(source, candidate, time)
        }
    }
}
