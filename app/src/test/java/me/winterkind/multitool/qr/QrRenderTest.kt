package me.winterkind.multitool.qr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Renders real QR codes with every style through Android's Canvas (layoutlib) and reads them
 * back with ZXing: every design option must produce a scannable code.
 */
class QrRenderTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6)

    private val text = "https://www.winterkind.me/multitool?q=Grüße"

    private fun logo(): Bitmap {
        val b = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFFFF9900.toInt())
        c.drawCircle(60f, 40f, 30f, Paint().apply { color = 0xFF000000.toInt() })
        return b
    }

    private fun check(name: String, s: QrSettings, logo: Bitmap? = null) {
        assertTrue("$name not readable", QrRenderer.isReadable(text, s, logo))
    }

    @Test
    fun allDotStylesAreReadable() {
        for (d in DotStyle.entries) check("dots $d", QrSettings(dots = d))
    }

    @Test
    fun allCornerStylesAreReadable() {
        for (cs in CornerSquareStyle.entries) for (cd in CornerDotStyle.entries) {
            check("corners $cs/$cd", QrSettings(cornerSquare = cs, cornerDot = cd))
        }
    }

    @Test
    fun coloursGradientsAndShapes() {
        check("preset violet", QrSettings().applyPreset(COLOR_PRESETS[7]))
        check("radial", QrSettings().applyPreset(COLOR_PRESETS[8]).copy(gradientType = GradientType.RADIAL))
        check("corner colour", QrSettings(cornerColorOn = true, cornerColor = 0xFF881337.toInt()))
        check("transparent", QrSettings(transparent = true))
        check("circle", QrSettings(shape = QrShape.CIRCLE))
        check("rounded bg, no margin", QrSettings(round = 0.5f, margin = 0))
        for (e in listOf(Ecl.L, Ecl.Q, Ecl.H)) check("ecl $e", QrSettings(ecl = e))
    }

    @Test
    fun logoKeepsCodeReadable() {
        check("logo", QrSettings(hasLogo = true), logo())
        check("logo big", QrSettings(hasLogo = true, logoSize = 0.5f, dots = DotStyle.DOTS), logo())
        check("logo, dots visible", QrSettings(hasLogo = true, hideDots = false), logo())
    }

    @Test
    fun exportsAllFormats() {
        for (f in ExportFormat.entries) {
            val bytes = QrRenderer.export(text, QrSettings(exportFormat = f, exportSize = 512, hasLogo = true), logo())
            assertTrue("$f empty", bytes.size > 500)
            when (f) {
                ExportFormat.PNG -> assertTrue(bytes[1] == 'P'.code.toByte())
                ExportFormat.JPG -> assertTrue(bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte())
                ExportFormat.SVG -> assertTrue(String(bytes).contains("<image"))
            }
        }
    }

    @Test(expected = QrTooLongException::class)
    fun tooLongText() {
        QrMatrix.encode("x".repeat(5000), Ecl.H)
    }
}
