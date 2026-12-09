package me.winterkind.multitool.qr

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/*
 * Settings and input handling, ported from the QR-Code-Generator web app
 * (haigerman/qr-generator, js/app.js). Style names match qr-code-styling.
 */

enum class DotStyle(val label: String) {
    SQUARE("Quadratisch"), DOTS("Punkte"), ROUNDED("Abgerundet"),
    EXTRA_ROUNDED("Stark abgerundet"), CLASSY("Elegant"), CLASSY_ROUNDED("Elegant rund"),
}

enum class CornerSquareStyle(val label: String) {
    SQUARE("Eckig"), EXTRA_ROUNDED("Abgerundet"), DOT("Kreis"), ROUNDED("Weich"), CLASSY("Elegant"),
}

enum class CornerDotStyle(val label: String) {
    SQUARE("Eckig"), DOT("Kreis"), EXTRA_ROUNDED("Abgerundet"), CLASSY("Elegant"),
}

enum class GradientType(val label: String) { LINEAR("Linear (diagonal)"), RADIAL("Kreisförmig") }

enum class QrShape(val label: String) { SQUARE("Quadratisch"), CIRCLE("Rund") }

/** Error correction; AUTO = H with logo, M without (like the web app). */
enum class Ecl(val label: String, val coverage: Double) {
    AUTO("Automatisch", 0.0), L("L – 7 %", 0.07), M("M – 15 %", 0.15), Q("Q – 25 %", 0.25), H("H – 30 %", 0.30),
}

enum class ExportFormat(val label: String, val mime: String, val ext: String) {
    PNG("PNG", "image/png", "png"), JPG("JPG", "image/jpeg", "jpg"), SVG("SVG", "image/svg+xml", "svg"),
}

data class ColorPreset(val name: String, val fg: Int, val bg: Int, val fg2: Int? = null)

val COLOR_PRESETS = listOf(
    ColorPreset("Schwarz", 0xFF111111.toInt(), 0xFFFFFFFF.toInt()),
    ColorPreset("Nachtblau", 0xFF1C1F2E.toInt(), 0xFFFFFFFF.toInt()),
    ColorPreset("Indigo", 0xFF4338CA.toInt(), 0xFFFFFFFF.toInt()),
    ColorPreset("Petrol", 0xFF0F5E66.toInt(), 0xFFFFFFFF.toInt()),
    ColorPreset("Waldgrün", 0xFF166534.toInt(), 0xFFF0FDF4.toInt()),
    ColorPreset("Bordeaux", 0xFF881337.toInt(), 0xFFFFF1F2.toInt()),
    ColorPreset("Orange", 0xFFC2410C.toInt(), 0xFFFFF7ED.toInt()),
    ColorPreset("Verlauf Violett", 0xFF4338CA.toInt(), 0xFFFFFFFF.toInt(), 0xFFBE185D.toInt()),
    ColorPreset("Verlauf Ozean", 0xFF0E7490.toInt(), 0xFFFFFFFF.toInt(), 0xFF1D4ED8.toInt()),
    ColorPreset("Verlauf Sonne", 0xFFB91C1C.toInt(), 0xFFFFFBEB.toInt(), 0xFFC2410C.toInt()),
)

data class QrSettings(
    val data: String = "",
    val dots: DotStyle = DotStyle.ROUNDED,
    val cornerSquare: CornerSquareStyle = CornerSquareStyle.EXTRA_ROUNDED,
    val cornerDot: CornerDotStyle = CornerDotStyle.DOT,
    val fg: Int = 0xFF1C1F2E.toInt(),
    val fg2: Int = 0xFF4338CA.toInt(),
    val bg: Int = 0xFFFFFFFF.toInt(),
    val gradient: Boolean = false,
    val gradientType: GradientType = GradientType.LINEAR,
    val cornerColorOn: Boolean = false,
    val cornerColor: Int = 0xFF4338CA.toInt(),
    val transparent: Boolean = false,
    val hasLogo: Boolean = false,
    val logoSize: Float = 0.3f,
    val logoMargin: Int = 6,
    val hideDots: Boolean = true,
    val shape: QrShape = QrShape.SQUARE,
    val ecl: Ecl = Ecl.AUTO,
    /** Quiet zone in % of the image size. */
    val margin: Int = 4,
    /** Background corner rounding 0 … 0.5. */
    val round: Float = 0f,
    val exportSize: Int = 1024,
    val exportFormat: ExportFormat = ExportFormat.PNG,
) {
    fun effectiveEcl(): Ecl = if (ecl != Ecl.AUTO) ecl else if (hasLogo) Ecl.H else Ecl.M

    fun applyPreset(p: ColorPreset) = copy(fg = p.fg, bg = p.bg, gradient = p.fg2 != null, fg2 = p.fg2 ?: fg2, transparent = false)
}

/** What goes into the code, plus a note for the user. */
data class EncodedInput(val value: String, val note: String)

object QrInput {
    private val scheme = Regex("^[a-z][a-z0-9+.-]*:", RegexOption.IGNORE_CASE)
    private val email = Regex("^[^\\s@]+@[^\\s@]+\\.[a-z]{2,}$", RegexOption.IGNORE_CASE)
    private val web = Regex("^(www\\.)?[a-z0-9-]+(\\.[a-z0-9-]+)*\\.[a-z]{2,}(:\\d+)?([/?#]\\S*)?$", RegexOption.IGNORE_CASE)
    private val phone = Regex("^(\\+|0)[\\d\\s/()-]{5,}\\d$")

    /**
     * Turns the input into what is actually encoded, so phones open links, e-mail addresses and
     * phone numbers directly (same rules as the web app).
     */
    fun encode(raw: String): EncodedInput {
        val text = raw.trim()
        if (text.isEmpty()) return EncodedInput("", "")
        if (phone.matches(text) && text.count { it.isDigit() } >= 6) {
            val tel = text.filter { it.isDigit() || it == '+' }
            return EncodedInput("tel:$tel", "Telefonnummer erkannt, wird als tel:$tel kodiert.")
        }
        if (text.any { it.isWhitespace() } || scheme.containsMatchIn(text)) return EncodedInput(text, "")
        if (email.matches(text)) return EncodedInput("mailto:$text", "E-Mail-Adresse erkannt, wird als mailto:-Link kodiert.")
        if (web.matches(text)) return EncodedInput("https://$text", "Webadresse erkannt, wird als https://$text kodiert.")
        return EncodedInput(text, "")
    }
}

object QrColors {
    private fun channel(v: Int): Double {
        val c = v / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    fun luminance(argb: Int): Double =
        0.2126 * channel((argb shr 16) and 255) + 0.7152 * channel((argb shr 8) and 255) + 0.0722 * channel(argb and 255)

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** Warning text like the web app, or null. */
    fun warning(s: QrSettings): String? {
        val bg = if (s.transparent) 0xFFFFFFFF.toInt() else s.bg
        val fgs = buildList {
            add(s.fg)
            if (s.gradient) add(s.fg2)
            if (s.cornerColorOn) add(s.cornerColor)
        }
        return when {
            fgs.any { luminance(it) > luminance(bg) } ->
                "Der Code ist heller als der Hintergrund. Viele Scanner erwarten einen dunklen Code auf hellem Grund."
            fgs.minOf { contrast(it, bg) } < 3 ->
                "Geringer Kontrast zwischen Code und Hintergrund – der Code ist eventuell schwer lesbar."
            else -> null
        }
    }

    fun hex(argb: Int) = "#%06X".format(argb and 0xFFFFFF)

    fun parseHex(text: String): Int? {
        val t = text.trim().removePrefix("#")
        val full = when (t.length) {
            3 -> t.map { "$it$it" }.joinToString("")
            6 -> t
            else -> return null
        }
        return full.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
    }
}
