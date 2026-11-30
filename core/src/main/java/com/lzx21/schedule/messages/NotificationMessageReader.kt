package com.lzx21.schedule.messages

import android.app.Notification
import androidx.core.app.NotificationCompat

internal data class NotificationMessage(val text: String, val time: Long)

/** Prefer individual messages when Android provides them. Summary previews may contain the same messages. */
internal object NotificationMessageReader {
    fun read(notification: Notification, postedAt: Long): List<NotificationMessage> {
        val extras = notification.extras ?: return emptyList()
        if (NotificationScheduleRules.containsSecret(extras.getCharSequence(Notification.EXTRA_TITLE))) return emptyList()
        val messages = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
            ?.messages.orEmpty().takeLast(10).mapNotNull { message ->
                val time = message.timestamp.takeIf { it in 1..postedAt } ?: postedAt
                toMessage(message.text, time)
            }
        if (messages.isNotEmpty()) return messages.distinct()

        // Group summaries repeat child notifications. A summary's title or count isn't a message.
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().takeLast(10)
            .mapNotNull { toMessage(it, postedAt) }
        if (lines.isNotEmpty()) return lines.distinct()

        return sequenceOf(extras.getCharSequence(Notification.EXTRA_BIG_TEXT), extras.getCharSequence(Notification.EXTRA_TEXT))
            .firstNotNullOfOrNull { toMessage(it, postedAt) }?.let(::listOf).orEmpty()
    }

    private fun toMessage(text: CharSequence?, time: Long): NotificationMessage? =
        NotificationScheduleRules.candidate(text)?.let { NotificationMessage(it, time) }
}
