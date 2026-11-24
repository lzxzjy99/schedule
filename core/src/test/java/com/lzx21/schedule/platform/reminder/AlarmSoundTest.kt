package com.lzx21.schedule.platform.reminder

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import java.io.File
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AlarmSoundTest {
    @Test fun `permanent focus loss releases player and subsequent start reacquires focus with a fresh player`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val audio = shadowOf(context.getSystemService(AudioManager::class.java))
        val players = mutableListOf<MediaPlayer>()
        ShadowMediaPlayer.setCreateListener { player, _ -> players += player }
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(4000, 0) }
        val sound = AlarmSound(context)
        try {
            assertTrue(sound.start())
            val oldPlayer = players.single()
            val request = audio.lastAudioFocusRequest
            request.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
            assertFalse(oldPlayer.isPlaying)
            request.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
            assertTrue(oldPlayer.isPlaying)
            request.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
            assertEquals(ShadowMediaPlayer.State.END, shadowOf(oldPlayer).state)
            assertSame(request.audioFocusRequest, audio.lastAbandonedAudioFocusRequest)
            request.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
            assertEquals(ShadowMediaPlayer.State.END, shadowOf(oldPlayer).state)
            audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
            assertFalse(sound.start())
            assertEquals(1, players.size)
            audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
            assertTrue(sound.start())
            assertNotSame(request, audio.lastAudioFocusRequest)
            assertEquals(2, players.size)
            assertTrue(players.last().isPlaying)
        } finally { sound.stop() }
    }
    @Test fun `custom audio is used and failed custom decoding falls back to bundled alarm`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tones = ReminderToneStore(context)
        tones.reset()
        val source = File.createTempFile("tone", ".mp3", context.cacheDir).apply { writeText("sample") }
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(4000, 0) }
        val tone = tones.importAudio(Uri.fromFile(source))
        val customData = DataSource.toDataSource(tone.file.absolutePath)
        val loaded = mutableListOf<DataSource>()
        val sound = AlarmSound(context)
        try {
            ShadowMediaPlayer.setMediaInfoProvider { data -> loaded += data; ShadowMediaPlayer.MediaInfo(4000, 0) }
            assertTrue(sound.start())
            assertEquals(listOf(customData), loaded)
            sound.stop()
            loaded.clear()
            ShadowMediaPlayer.setMediaInfoProvider { data ->
                loaded += data
                if (data == customData) throw IllegalArgumentException("unsupported")
                ShadowMediaPlayer.MediaInfo(4000, 0)
            }
            assertTrue(sound.start())
            assertEquals(2, loaded.size)
            assertEquals(customData, loaded.first())
            assertNotEquals(customData, loaded.last())
            sound.stop()
            tone.file.delete()
            loaded.clear()
            assertTrue(sound.start())
            assertNotEquals(customData, loaded.single())
        } finally { sound.stop(); tones.reset(); source.delete() }
    }
    @Test fun `player uses alarm audio loops without duplicate instances and releases on stop`() {
        val players = mutableListOf<MediaPlayer>()
        ShadowMediaPlayer.setCreateListener { player, _ -> players += player }
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(4000, 0) }
        val sound = AlarmSound(ApplicationProvider.getApplicationContext<Context>())
        try {
            assertTrue(sound.start())
            assertTrue(sound.start())
            val player = players.single()
            assertTrue(player.isPlaying)
            assertTrue(player.isLooping)
            assertEquals(AudioAttributes.USAGE_ALARM, shadowOf(player).audioAttributes.usage)
            sound.stop()
            assertEquals(ShadowMediaPlayer.State.END, shadowOf(player).state)
            sound.stop()
        } finally { sound.stop() }
    }
    @Test fun `decoder failure reports failure releases partial player and can retry`() {
        val players = mutableListOf<MediaPlayer>()
        ShadowMediaPlayer.setCreateListener { player, _ -> players += player }
        ShadowMediaPlayer.setMediaInfoProvider { throw IllegalStateException("decoder") }
        val sound = AlarmSound(ApplicationProvider.getApplicationContext<Context>())
        try {
            assertFalse(sound.start())
            assertEquals(ShadowMediaPlayer.State.END, shadowOf(players.single()).state)
            ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(4000, 0) }
            assertTrue(sound.start())
            assertEquals(2, players.size)
        } finally { sound.stop() }
    }
}
