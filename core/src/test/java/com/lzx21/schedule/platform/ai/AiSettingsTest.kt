package com.lzx21.schedule.platform.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AiSettingsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `corrupted secret reports unavailable and can be cleared back to empty`() = runBlocking {
        val file = File(context.noBackupFilesDir, "message-ai-v1.enc")
        file.writeText("{invalid-json")
        val settings = AiSettings(context)
        assertEquals(AiKeyState.UNAVAILABLE, settings.keyState())
        assertFalse(settings.configured())
        assertTrue(settings.clearKey())
        assertEquals(AiKeyState.EMPTY, settings.keyState())
    }
}
