package com.lzx21.schedule.platform.reminder

import android.content.Context
import android.media.*
import android.os.PowerManager
import com.lzx21.schedule.core.R
import java.io.File

/** Owns one alarm-volume loop. Never changes the user's volume or do-not-disturb settings. */
interface AlarmPlayback { fun start(): Boolean; fun stop() }

class AlarmSound(private val context: Context) : AlarmPlayback {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var player: MediaPlayer? = null
    private var focusHeld = false
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { change ->
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> player?.pause()
                AudioManager.AUDIOFOCUS_GAIN -> player?.start()
            }
        }.build()
    override fun start(): Boolean {
        if (player != null) return true
        return runCatching {
            focusHeld = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            check(focusHeld)
            val custom = ReminderToneStore(context).selected()
            val created = custom?.let { runCatching { prepare(it.file) }.getOrNull() } ?: prepare(null)
            player = created
            created.start()
            true
        }.getOrElse { stop(); false }
    }
    private fun prepare(file: File?): MediaPlayer {
        val created = MediaPlayer()
        try {
            created.setAudioAttributes(attributes)
            if (file != null) created.setDataSource(file.absolutePath)
            else context.resources.openRawResourceFd(R.raw.reminder_chime).use { fd ->
                created.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            created.isLooping = true
            created.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            created.prepare()
            return created
        } catch (error: Exception) { created.release(); throw error }
    }
    override fun stop() {
        player?.release(); player = null
        if (focusHeld) audio.abandonAudioFocusRequest(focus)
        focusHeld = false
    }
}
