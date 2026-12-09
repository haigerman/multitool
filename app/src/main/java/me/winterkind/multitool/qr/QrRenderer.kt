package me.winterkind.multitool.qr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

class QrTooLongException : Exception("Text zu lang")

/** QR matrix from ZXing (UTF-8, automatic version and mode). */
class QrMatrix(private val m: ByteMatrix) {
    val count: Int get() = m.width
    fun dark(row: Int, col: Int) = m.get(col, row).toInt() == 1

    companion object {
        fun encode(text: String, ecl: Ecl, version: Int? = null): QrMatrix {
            val level = when (ecl) {
                Ecl.L -> ErrorCorrectionLevel.L
                Ecl.Q -> ErrorCorrectionLevel.Q
                Ecl.H -> ErrorCorrectionLevel.H
                else -> ErrorCorrectionLevel.M
            }
            val hints = buildMap<EncodeHintType, Any> {
                put(EncodeHintType.CHARACTER_SET, "UTF-8")
                if (version != null) put(EncodeHintType.QR_VERSION, version)
            }
            return try {
                QrMatrix(Encoder.encode(text, level, hints).matrix)
            } catch (e: com.google.zxing.WriterException) {
                throw QrTooLongException()
            }
        }
    }
}

object QrRenderer {
    fun scene(matrix: QrMatrix, s: QrSettings, size: Int, logo: Bitmap?): QrScene =
        QrLayout.build(matrix::dark, matrix.count, s, size, logo?.width, logo?.height)

    fun toPath(fig: Figure): Path {
        val p = Path()
        if (fig.evenOdd) p.fillType = Path.FillType.EVEN_ODD
        for (c in fig.cmds) when (c) {
            is Cmd.Move -> p.moveTo(c.x.toFloat(), c.y.toFloat())
            is Cmd.Line -> p.lineTo(c.x.toFloat(), c.y.toFloat())
            is Cmd.Arc -> p.arcTo(
                RectF((c.cx - c.r).toFloat(), (c.cy - c.r).toFloat(), (c.cx + c.r).toFloat(), (c.cy + c.r).toFloat()),
                c.startDeg.toFloat(), c.sweepDeg.toFloat(), false,
            )
            Cmd.Close -> p.close()
        }
        if (fig.rotationDeg != 0.0) {
            p.transform(Matrix().apply { setRotate(fig.rotationDeg.toFloat(), fig.cx.toFloat(), fig.cy.toFloat()) })
        }
        return p
    }

    private fun paintFor(fill: Fill) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        when (fill) {
            is Fill.Solid -> color = fill.color
            is Fill.Linear -> shader = LinearGradient(
                fill.x0.toFloat(), fill.y0.toFloat(), fill.x1.toFloat(), fill.y1.toFloat(), fill.c0, fill.c1, Shader.TileMode.CLAMP,
            )
            is Fill.Radial -> shader = RadialGradient(
                fill.cx.toFloat(), fill.cy.toFloat(), fill.r.toFloat().coerceAtLeast(1f), fill.c0, fill.c1, Shader.TileMode.CLAMP,
            )
        }
    }

    /** Draws the scene; [opaqueBg] fills a transparent background (for JPG and the scan test). */
    fun draw(canvas: Canvas, scene: QrScene, logo: Bitmap?, opaqueBg: Int? = null) {
        if (opaqueBg != null) canvas.drawColor(opaqueBg)
        scene.background?.let { (p, c) ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c }
            val r = p.rx.toFloat()
            canvas.drawRoundRect(RectF(p.x.toFloat(), p.y.toFloat(), (p.x + p.w).toFloat(), (p.y + p.h).toFloat()), r, r, paint)
        }
        for (g in scene.groups) {
            if (g.figures.isEmpty()) continue
            // One combined path per group, so a gradient runs across all modules seamlessly and
            // touching modules show no anti-aliasing seams. Rings (even-odd) are drawn alone,
            // their fill rule would be lost in the combined path.
            val paint = paintFor(g.fill)
            val combined = Path()
            for (f in g.figures) {
                if (f.evenOdd) canvas.drawPath(toPath(f), paint) else combined.addPath(toPath(f))
            }
            if (!combined.isEmpty) canvas.drawPath(combined, paint)
        }
        val l = scene.logo
        if (l != null && logo != null && l.w > 0 && l.h > 0) {
            // Keep the aspect ratio inside the reserved area.
            val scale = minOf(l.w / logo.width, l.h / logo.height)
            val w = logo.width * scale; val h = logo.height * scale
            val x = l.x + (l.w - w) / 2; val y = l.y + (l.h - h) / 2
            canvas.drawBitmap(logo, null, RectF(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
        }
    }

    fun bitmap(text: String, s: QrSettings, size: Int, logo: Bitmap?, opaque: Boolean = false): Bitmap {
        val matrix = QrMatrix.encode(text, s.effectiveEcl())
        val scene = scene(matrix, s, size, logo)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), scene, logo, if (opaque && s.transparent) 0xFFFFFFFF.toInt() else null)
        return bmp
    }

    /**
     * Readability test like the web app: render at 480 px, add a quiet zone, put it on the
     * background colour (white if transparent) and decode it again.
     */
    fun isReadable(text: String, s: QrSettings, logo: Bitmap?): Boolean {
        val scanSize = 480
        val pad = (scanSize * 0.08).roundToInt()
        val code = bitmap(text, s, scanSize, logo)
        val full = Bitmap.createBitmap(scanSize + 2 * pad, scanSize + 2 * pad, Bitmap.Config.ARGB_8888)
        val c = Canvas(full)
        c.drawColor(if (s.transparent) 0xFFFFFFFF.toInt() else s.bg)
        c.drawBitmap(code, pad.toFloat(), pad.toFloat(), null)
        val px = IntArray(full.width * full.height)
        full.getPixels(px, 0, full.width, 0, 0, full.width, full.height)
        return decode(px, full.width, full.height) == text
    }

    fun decode(pixels: IntArray, w: Int, h: Int): String? = runCatching {
        val src = RGBLuminanceSource(w, h, pixels)
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.CHARACTER_SET to "UTF-8",
        )
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(src)), hints).text
    }.getOrNull()

    /** Encodes the code in the chosen export format. */
    fun export(text: String, s: QrSettings, logo: Bitmap?): ByteArray {
        val size = s.exportSize
        return when (s.exportFormat) {
            ExportFormat.SVG -> {
                val scene = scene(QrMatrix.encode(text, s.effectiveEcl()), s, size, logo)
                val logoB64 = logo?.let {
                    val o = ByteArrayOutputStream(); it.compress(Bitmap.CompressFormat.PNG, 100, o)
                    Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP)
                }
                QrSvg.render(scene, logoB64).toByteArray()
            }
            ExportFormat.PNG, ExportFormat.JPG -> {
                val jpg = s.exportFormat == ExportFormat.JPG
                val bmp = bitmap(text, s, size, logo, opaque = jpg)
                val out = ByteArrayOutputStream()
                bmp.compress(if (jpg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, if (jpg) 95 else 100, out)
                out.toByteArray()
            }
        }
    }
}
