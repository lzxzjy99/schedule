package com.lzx21.schedule.platform.reminder

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.util.UUID

data class ReminderTone(val file: File, val name: String)
class ToneTooLargeException : IOException()

/** Keeps a private, validated copy; playback needs neither the source nor a document grant. */
class ReminderToneStore(private val context: Context) {
    private val preferences = context.getSharedPreferences("reminder_tone", Context.MODE_PRIVATE)
    private val directory get() = File(context.filesDir, "reminder-tones").apply { mkdirs() }

    fun selected(): ReminderTone? = synchronized(lock) {
        preferences.getString("file", null)?.let { name ->
            File(directory, name).takeIf { it.isFile }?.let { ReminderTone(it, preferences.getString("name", null) ?: name) }
        }
    }

    /** Called on IO; a failed replacement leaves the previous tone intact. */
    fun importAudio(uri: Uri): ReminderTone {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }?.takeIf { it.isNotBlank() } ?: "本地音频"
        val target = File(directory, UUID.randomUUID().toString())
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open audio")
            input.use { source -> target.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_BYTES) throw ToneTooLargeException()
                    output.write(buffer, 0, count)
                }
            } }
            val player = MediaPlayer()
            try {
                player.setDataSource(target.absolutePath)
                player.prepare()
                require(player.duration > 0) { "Empty audio" }
            } finally { player.release() }
            return synchronized(lock) {
                val previous = selected()
                if (!preferences.edit().putString("file", target.name).putString("name", name).commit()) {
                    preferences.edit().putString("file", previous?.file?.name).putString("name", previous?.name).commit()
                    throw IOException("Cannot save tone selection")
                }
                previous?.file?.delete()
                ReminderTone(target, name)
            }
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    fun reset() = synchronized(lock) {
        val previous = selected()
        if (!preferences.edit().clear().commit()) {
            preferences.edit().putString("file", previous?.file?.name).putString("name", previous?.name).commit()
            throw IOException("Cannot reset tone selection")
        }
        previous?.file?.delete()
        Unit
    }

    companion object {
        const val MAX_BYTES = 50L * 1024 * 1024
        private val lock = Any()
    }
}
