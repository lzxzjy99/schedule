package com.lzx21.schedule.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import com.lzx21.schedule.core.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrandAssetsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun `monochrome artwork retains transparent book spine and timetable cutouts`() {
        val mask = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
        context.getDrawable(R.drawable.ic_launcher_monochrome)!!.apply { setBounds(0, 0, 432, 432); draw(Canvas(mask)) }
        fun alpha(x: Int, y: Int) = Color.alpha(mask.getPixel(x * 4, y * 4))
        assertEquals(255, alpha(38, 60))
        assertEquals(0, alpha(54, 50))
        assertEquals(0, alpha(43, 47))
        assertEquals(0, alpha(67, 53))
        assertEquals(0, alpha(20, 20))

        val output = File("build/brand-preview").apply { mkdirs() }
        val normal = icon(circle = false, monochrome = false)
        File(output, "qingke-icon.png").outputStream().use { normal.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val variants = Bitmap.createBitmap(768, 256, Bitmap.Config.ARGB_8888)
        Canvas(variants).apply {
            drawColor(Color.rgb(247, 248, 243))
            drawBitmap(normal, 0f, 0f, null)
            drawBitmap(icon(circle = true, monochrome = false), 256f, 0f, null)
            drawBitmap(icon(circle = false, monochrome = true), 512f, 0f, null)
        }
        File(output, "qingke-icon-variants.png").outputStream().use { variants.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertEquals("轻课", context.getString(R.string.app_name))
    }

    private fun icon(circle: Boolean, monochrome: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val shape = Path().apply {
            if (circle) addCircle(128f, 128f, 120f, Path.Direction.CW)
            else addRoundRect(RectF(8f, 8f, 248f, 248f), 56f, 56f, Path.Direction.CW)
        }
        canvas.clipPath(shape)
        canvas.drawColor(if (monochrome) Color.rgb(218, 232, 220) else context.getColor(R.color.launcher_background))
        // Adaptive icons show the central 72dp of their 108dp foreground artwork.
        canvas.translate(8f, 8f)
        canvas.scale(240f / 72f, 240f / 72f)
        canvas.translate(-18f, -18f)
        context.getDrawable(if (monochrome) R.drawable.ic_launcher_monochrome else R.drawable.ic_launcher_foreground)!!.mutate().apply {
            if (monochrome) setTint(Color.rgb(36, 76, 65))
            setBounds(0, 0, 108, 108)
            draw(canvas)
        }
        return bitmap
    }
}
