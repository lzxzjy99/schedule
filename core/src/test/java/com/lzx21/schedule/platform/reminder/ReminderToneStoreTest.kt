package com.lzx21.schedule.platform.reminder

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.RandomAccessFile
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class ReminderToneStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = ReminderToneStore(context)
    private lateinit var source: File

    @Before fun setup() {
        store.reset()
        source = File.createTempFile("test-tone", ".wav", context.cacheDir).apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(4000, 0) }
    }
    @After fun cleanup() { store.reset(); source.delete() }

    @Test fun `private copy persists after source deletion and replacements and reset clean up`() {
        assertNull(store.selected())
        val first = store.importAudio(Uri.fromFile(source))
        assertArrayEquals(source.readBytes(), first.file.readBytes())
        source.delete()
        assertEquals(first, ReminderToneStore(context).selected())
        source.writeText("replacement")
        val next = store.importAudio(Uri.fromFile(source))
        assertFalse(first.file.exists())
        assertTrue(next.file.exists())
        store.reset()
        assertNull(ReminderToneStore(context).selected())
        assertFalse(next.file.exists())
    }

    @Test fun `invalid unreadable empty or oversized audio leaves previous selection and no temporary files`() {
        val first = store.importAudio(Uri.fromFile(source))
        ShadowMediaPlayer.setMediaInfoProvider { throw IllegalArgumentException("unsupported codec") }
        assertThrows(IllegalArgumentException::class.java) { store.importAudio(Uri.fromFile(source)) }
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(0, 0) }
        assertThrows(IllegalArgumentException::class.java) { store.importAudio(Uri.fromFile(source)) }
        source.delete()
        assertThrows(java.io.FileNotFoundException::class.java) { store.importAudio(Uri.fromFile(source)) }
        RandomAccessFile(source, "rw").use { it.setLength(ReminderToneStore.MAX_BYTES + 1) }
        assertThrows(ToneTooLargeException::class.java) { store.importAudio(Uri.fromFile(source)) }
        assertEquals(first, store.selected())
        assertEquals(listOf(first.file.name), first.file.parentFile!!.list()!!.toList())
    }
}
