package com.lzx21.schedule.messages

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.lzx21.schedule.CoreAppHost

class ChatNotificationListener : NotificationListenerService() {
    private val automation get() = (application as CoreAppHost).coreContainer.chatNotifications

    override fun onListenerConnected() = automation.refresh()
    override fun onListenerDisconnected() = automation.refresh()

    override fun onNotificationPosted(posted: StatusBarNotification) {
        val source = NotificationScheduleRules.source(posted.packageName) ?: return
        if (!automation.settings.canCapture(source, posted.postTime)) return
        val notification = posted.notification
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        NotificationMessageReader.read(notification, posted.postTime).forEach { message ->
            if (automation.settings.canCapture(source, message.time)) {
                automation.capture(source, message.text, message.time)
            }
        }
    }
}
