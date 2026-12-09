package me.winterkind.multitool.qr

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sqrt
import kotlin.math.tan

/*
 * QR code layout and figure geometry, ported from qr-code-styling 1.9.2
 * (Denys Kozak, MIT licence; files QRSVG.ts, QRDot.ts, QRCornerSquare.ts, QRCornerDot.ts and
 * calculateImageSize.ts), as used by the QR-Code-Generator web app. The output is a backend
 * independent scene that is drawn on an Android Canvas or written as SVG.
 */

/** Path commands. Angles in degrees, clockwise in screen coordinates (y down), like SVG/Android. */
sealed class Cmd {
    data class Move(val x: Double, val y: Double) : Cmd()
    data class Line(val x: Double, val y: Double) : Cmd()
    data class Arc(val cx: Double, val cy: Double, val r: Double, val startDeg: Double, val sweepDeg: Double) : Cmd()
    object Close : Cmd()
}

/** One figure, optionally rotated around (cx, cy). */
data class Figure(val cmds: List<Cmd>, val rotationDeg: Double = 0.0, val cx: Double = 0.0, val cy: Double = 0.0, val evenOdd: Boolean = false)

sealed class Fill {
    data class Solid(val color: Int) : Fill()
    data class Linear(val x0: Double, val y0: Double, val x1: Double, val y1: Double, val c0: Int, val c1: Int) : Fill()
    data class Radial(val cx: Double, val cy: Double, val r: Double, val c0: Int, val c1: Int) : Fill()
}

data class FillGroup(val figures: List<Figure>, val fill: Fill)
data class Placement(val x: Double, val y: Double, val w: Double, val h: Double, val rx: Double = 0.0)

data class QrScene(
    val size: Int,
    /** null = transparent. */
    val background: Pair<Placement, Int>?,
    val groups: List<FillGroup>,
    val logo: Placement?,
)

private class PathBuilder {
    val cmds = mutableListOf<Cmd>()
    fun move(x: Double, y: Double) = apply { cmds += Cmd.Move(x, y) }
    fun line(x: Double, y: Double) = apply { cmds += Cmd.Line(x, y) }
    fun arc(cx: Double, cy: Double, r: Double, start: Double, sweep: Double) = apply { cmds += Cmd.Arc(cx, cy, r, start, sweep) }
    fun close() = apply { cmds += Cmd.Close }

    fun circle(cx: Double, cy: Double, r: Double) = apply {
        move(cx + r, cy); arc(cx, cy, r, 0.0, 180.0); arc(cx, cy, r, 180.0, 180.0); close()
    }

    fun rect(x: Double, y: Double, w: Double, h: Double) = apply {
        move(x, y); line(x + w, y); line(x + w, y + h); line(x, y + h); close()
    }

    fun roundRect(x: Double, y: Double, w: Double, h: Double, r: Double) = apply {
        move(x + r, y); line(x + w - r, y); arc(x + w - r, y + r, r, -90.0, 90.0)
        line(x + w, y + h - r); arc(x + w - r, y + h - r, r, 0.0, 90.0)
        line(x + r, y + h); arc(x + r, y + h - r, r, 90.0, 90.0)
        line(x, y + r); arc(x + r, y + r, r, 180.0, 90.0); close()
    }
}

/** Dot figures of qr-code-styling (QRDot.ts). Rotation in radians like the original. */
object DotFigures {
    private fun rot(b: PathBuilder, x: Double, y: Double, s: Double, rotation: Double) =
        Figure(b.cmds, rotation * 180 / PI, x + s / 2, y + s / 2)

    fun dot(x: Double, y: Double, s: Double) = Figure(PathBuilder().circle(x + s / 2, y + s / 2, s / 2).cmds)
    fun square(x: Double, y: Double, s: Double) = Figure(PathBuilder().rect(x, y, s, s).cmds)

    /** rotation 0: right side rounded. */
    fun sideRounded(x: Double, y: Double, s: Double, rotation: Double) = rot(
        PathBuilder().move(x, y).line(x, y + s).line(x + s / 2, y + s).arc(x + s / 2, y + s / 2, s / 2, 90.0, -180.0).close(),
        x, y, s, rotation,
    )

    /** rotation 0: top right corner rounded. */
    fun cornerRounded(x: Double, y: Double, s: Double, rotation: Double) = rot(
        PathBuilder().move(x, y).line(x, y + s).line(x + s, y + s).line(x + s, y + s / 2)
            .arc(x + s / 2, y + s / 2, s / 2, 0.0, -90.0).close(),
        x, y, s, rotation,
    )

    /** rotation 0: top right corner rounded with full radius. */
    fun cornerExtraRounded(x: Double, y: Double, s: Double, rotation: Double) = rot(
        PathBuilder().move(x, y).line(x, y + s).line(x + s, y + s).arc(x, y + s, s, 0.0, -90.0).close(),
        x, y, s, rotation,
    )

    /** rotation 0: bottom left and top right corners rounded. */
    fun cornersRounded(x: Double, y: Double, s: Double, rotation: Double) = rot(
        PathBuilder().move(x, y).line(x, y + s / 2).arc(x + s / 2, y + s / 2, s / 2, 180.0, -90.0)
            .line(x + s, y + s).line(x + s, y + s / 2).arc(x + s / 2, y + s / 2, s / 2, 0.0, -90.0).close(),
        x, y, s, rotation,
    )

    fun draw(style: DotStyle, x: Double, y: Double, s: Double, n: (Int, Int) -> Boolean): Figure {
        val l = n(-1, 0); val r = n(1, 0); val t = n(0, -1); val b = n(0, 1)
        val count = listOf(l, r, t, b).count { it }
        return when (style) {
            DotStyle.DOTS -> dot(x, y, s)
            DotStyle.SQUARE -> square(x, y, s)
            DotStyle.ROUNDED, DotStyle.EXTRA_ROUNDED -> when {
                count == 0 -> dot(x, y, s)
                count > 2 || (l && r) || (t && b) -> square(x, y, s)
                count == 2 -> {
                    val rot = when { l && t -> PI / 2; t && r -> PI; r && b -> -PI / 2; else -> 0.0 }
                    if (style == DotStyle.ROUNDED) cornerRounded(x, y, s, rot) else cornerExtraRounded(x, y, s, rot)
                }
                else -> {
                    val rot = when { t -> PI / 2; r -> PI; b -> -PI / 2; else -> 0.0 }
                    sideRounded(x, y, s, rot)
                }
            }
            DotStyle.CLASSY, DotStyle.CLASSY_ROUNDED -> when {
                count == 0 -> cornersRounded(x, y, s, PI / 2)
                !l && !t -> if (style == DotStyle.CLASSY) cornerRounded(x, y, s, -PI / 2) else cornerExtraRounded(x, y, s, -PI / 2)
                !r && !b -> if (style == DotStyle.CLASSY) cornerRounded(x, y, s, PI / 2) else cornerExtraRounded(x, y, s, PI / 2)
                else -> square(x, y, s)
            }
        }
    }
}

/** 7×7 finder-pattern masks (QRSVG.ts). */
private val SQUARE_MASK = Array(7) { r -> BooleanArray(7) { c -> r == 0 || r == 6 || c == 0 || c == 6 } }
private val DOT_MASK = Array(7) { r -> BooleanArray(7) { c -> r in 2..4 && c in 2..4 } }

private fun mask(m: Array<BooleanArray>, r: Int, c: Int) = r in 0..6 && c in 0..6 && m[r][c]

object QrLayout {
    /** Port of calculateImageSize.ts. */
    data class ImageSize(val width: Double, val height: Double, val hideX: Int, val hideY: Int)

    fun imageSize(ow: Double, oh: Double, maxHiddenDots: Int, maxHiddenAxisDots: Int?, dotSize: Double): ImageSize {
        if (oh <= 0 || ow <= 0 || maxHiddenDots <= 0 || dotSize <= 0) return ImageSize(0.0, 0.0, 0, 0)
        val k = oh / ow
        var hx = floor(sqrt(maxHiddenDots / k)).toInt()
        if (hx <= 0) hx = 1
        if (maxHiddenAxisDots != null && maxHiddenAxisDots < hx) hx = maxHiddenAxisDots
        if (hx % 2 == 0) hx--
        var w = hx * dotSize
        var hy = 1 + 2 * ceil((hx * k - 1) / 2).toInt()
        var h = round(w * k)
        if (hy * hx > maxHiddenDots || (maxHiddenAxisDots != null && maxHiddenAxisDots < hy)) {
            if (maxHiddenAxisDots != null && maxHiddenAxisDots < hy) {
                hy = maxHiddenAxisDots
                if (hy % 2 == 0) hx--
            } else {
                hy -= 2
            }
            h = hy * dotSize
            hx = 1 + 2 * ceil((hy / k - 1) / 2).toInt()
            w = round(h / k)
        }
        return ImageSize(w, h, hx, hy)
    }

    /** Port of QRSVG._createColor for a box (x, y, w, h). */
    private fun fillFor(s: QrSettings, solid: Int?, additionalRotation: Double, x: Double, y: Double, w: Double, h: Double): Fill {
        if (solid != null) return Fill.Solid(solid)
        if (s.gradientType == GradientType.RADIAL) {
            val size = max(w, h)
            return Fill.Radial(x + w / 2, y + h / 2, size / 2, s.fg, s.fg2)
        }
        val rotation = (PI / 4 + additionalRotation) % (2 * PI)
        val pos = (rotation + 2 * PI) % (2 * PI)
        var x0 = x + w / 2; var y0 = y + h / 2; var x1 = x + w / 2; var y1 = y + h / 2
        when {
            (pos >= 0 && pos <= 0.25 * PI) || (pos > 1.75 * PI && pos <= 2 * PI) -> {
                x0 -= w / 2; y0 -= h / 2 * tan(rotation); x1 += w / 2; y1 += h / 2 * tan(rotation)
            }
            pos > 0.25 * PI && pos <= 0.75 * PI -> {
                y0 -= h / 2; x0 -= w / 2 / tan(rotation); y1 += h / 2; x1 += w / 2 / tan(rotation)
            }
            pos > 0.75 * PI && pos <= 1.25 * PI -> {
                x0 += w / 2; y0 += h / 2 * tan(rotation); x1 -= w / 2; y1 -= h / 2 * tan(rotation)
            }
            else -> {
                y0 += h / 2; x0 += w / 2 / tan(rotation); y1 -= h / 2; x1 -= w / 2 / tan(rotation)
            }
        }
        return Fill.Linear(round(x0), round(y0), round(x1), round(y1), s.fg, s.fg2)
    }

    /**
     * Builds the scene for a module matrix. [logoW]/[logoH] = pixel size of the logo bitmap
     * (null = no logo).
     */
    fun build(dark: (Int, Int) -> Boolean, count: Int, s: QrSettings, size: Int, logoW: Int? = null, logoH: Int? = null): QrScene {
        val margin = round(size * s.margin / 100.0)
        val minSize = size - margin * 2
        val realSize = if (s.shape == QrShape.CIRCLE) minSize / sqrt(2.0) else minSize
        val dotSize = floor(realSize / count)
        val xb = floor((size - count * dotSize) / 2)
        val yb = xb

        // Logo area
        var img = ImageSize(0.0, 0.0, 0, 0)
        val hasLogo = s.hasLogo && logoW != null && logoH != null && logoW > 0 && logoH > 0
        if (hasLogo) {
            val cover = s.logoSize * s.effectiveEcl().coverage
            img = imageSize(logoW!!.toDouble(), logoH!!.toDouble(), floor(cover * count * count).toInt(), count - 14, dotSize)
        }
        val hide = hasLogo && s.hideDots
        fun visible(r: Int, c: Int): Boolean {
            if (hide && r >= (count - img.hideY) / 2.0 && r < (count + img.hideY) / 2.0 &&
                c >= (count - img.hideX) / 2.0 && c < (count + img.hideX) / 2.0
            ) return false
            if (mask(SQUARE_MASK, r, c) || mask(SQUARE_MASK, r - count + 7, c) || mask(SQUARE_MASK, r, c - count + 7)) return false
            if (mask(DOT_MASK, r, c) || mask(DOT_MASK, r - count + 7, c) || mask(DOT_MASK, r, c - count + 7)) return false
            return true
        }

        // Dots
        val dots = mutableListOf<Figure>()
        for (r in 0 until count) for (c in 0 until count) {
            if (!visible(r, c) || !dark(r, c)) continue
            dots += DotFigures.draw(s.dots, xb + c * dotSize, yb + r * dotSize, dotSize) { dx, dy ->
                val cc = c + dx; val rr = r + dy
                cc in 0 until count && rr in 0 until count && visible(rr, cc) && dark(rr, cc)
            }
        }
        // Round shape: decorative random dots around the code, inside the circle
        if (s.shape == QrShape.CIRCLE) {
            val add = floor((minSize / dotSize - count) / 2).toInt()
            val fake = count + add * 2
            val xf = xb - add * dotSize; val yf = yb - add * dotSize
            val center = floor(fake / 2.0)
            val fm = Array(fake) { BooleanArray(fake) }
            for (r in 0 until fake) for (c in 0 until fake) {
                if (r >= add - 1 && r <= fake - add && c >= add - 1 && c <= fake - add) continue
                if (sqrt(((r - center) * (r - center) + (c - center) * (c - center))) > center) continue
                val sr = if (c - 2 * add < 0) c else if (c >= count) c - 2 * add else c - add
                val sc = if (r - 2 * add < 0) r else if (r >= count) r - 2 * add else r - add
                fm[r][c] = sr in 0 until count && sc in 0 until count && dark(sr, sc)
            }
            for (r in 0 until fake) for (c in 0 until fake) {
                if (!fm[r][c]) continue
                dots += DotFigures.draw(s.dots, xf + c * dotSize, yf + r * dotSize, dotSize) { dx, dy ->
                    val rr = r + dy; val cc = c + dx
                    rr in 0 until fake && cc in 0 until fake && fm[rr][cc]
                }
            }
        }
        val groups = mutableListOf(
            FillGroup(dots, fillFor(s, if (s.gradient) null else s.fg, 0.0, 0.0, 0.0, size.toDouble(), size.toDouble()))
        )

        // Finder patterns (corners)
        val sq = dotSize * 7
        val dt = dotSize * 3
        for ((column, row, rotation) in listOf(Triple(0, 0, 0.0), Triple(1, 0, PI / 2), Triple(0, 1, -PI / 2))) {
            val x = xb + column * dotSize * (count - 7)
            val y = yb + row * dotSize * (count - 7)
            val solid = when {
                s.cornerColorOn -> s.cornerColor
                s.gradient -> null
                else -> s.fg
            }
            val squareFigs = when (s.cornerSquare) {
                CornerSquareStyle.SQUARE -> {
                    val d = sq / 7
                    listOf(Figure(PathBuilder().rect(x, y, sq, sq).rect(x + d, y + d, sq - 2 * d, sq - 2 * d).cmds, evenOdd = true))
                }
                CornerSquareStyle.DOT -> {
                    val d = sq / 7
                    listOf(Figure(PathBuilder().circle(x + sq / 2, y + sq / 2, sq / 2).circle(x + sq / 2, y + sq / 2, sq / 2 - d).cmds, evenOdd = true))
                }
                CornerSquareStyle.EXTRA_ROUNDED -> {
                    val d = sq / 7
                    listOf(
                        Figure(
                            PathBuilder().roundRect(x, y, sq, sq, 2.5 * d).roundRect(x + d, y + d, sq - 2 * d, sq - 2 * d, 1.5 * d).cmds,
                            evenOdd = true,
                        )
                    )
                }
                // Other styles are drawn module by module with the matching dot style.
                CornerSquareStyle.ROUNDED -> moduleFigures(SQUARE_MASK, DotStyle.ROUNDED, x, y, dotSize)
                CornerSquareStyle.CLASSY -> moduleFigures(SQUARE_MASK, DotStyle.CLASSY, x, y, dotSize)
            }
            groups += FillGroup(squareFigs, fillFor(s, solid, rotation, x, y, sq, sq))

            val dx = x + dotSize * 2; val dy = y + dotSize * 2
            val dotFigs = when (s.cornerDot) {
                CornerDotStyle.SQUARE -> listOf(DotFigures.square(dx, dy, dt))
                CornerDotStyle.DOT -> listOf(DotFigures.dot(dx, dy, dt))
                CornerDotStyle.EXTRA_ROUNDED -> moduleFigures(DOT_MASK, DotStyle.EXTRA_ROUNDED, x, y, dotSize)
                CornerDotStyle.CLASSY -> moduleFigures(DOT_MASK, DotStyle.CLASSY, x, y, dotSize)
            }
            groups += FillGroup(dotFigs, fillFor(s, solid, rotation, dx, dy, dt, dt))
        }

        // Background (rounded = square of the smaller side, rx = h/2 · round)
        val bgRound = if (s.shape == QrShape.CIRCLE) 1f else s.round
        val bg = if (s.transparent) null else {
            Placement(0.0, 0.0, size.toDouble(), size.toDouble(), size / 2.0 * bgRound) to s.bg
        }

        // Logo placement (QRSVG.drawImage); the margin scales with the image size (600 px preview)
        val logo = if (hasLogo) {
            val m = round(s.logoMargin * size / 600.0)
            val lx = xb + floor(m + (count * dotSize - img.width) / 2)
            val ly = yb + floor(m + (count * dotSize - img.height) / 2)
            Placement(lx, ly, max(0.0, img.width - m * 2), max(0.0, img.height - m * 2))
        } else null

        return QrScene(size, bg, groups, logo)
    }

    private fun moduleFigures(m: Array<BooleanArray>, style: DotStyle, x: Double, y: Double, dotSize: Double): List<Figure> {
        val out = mutableListOf<Figure>()
        for (r in 0..6) for (c in 0..6) {
            if (!m[r][c]) continue
            out += DotFigures.draw(style, x + c * dotSize, y + r * dotSize, dotSize) { dx, dy -> mask(m, r + dy, c + dx) }
        }
        return out
    }
}

/** SVG output of a scene (the logo is embedded as a PNG data URI). */
object QrSvg {
    /** Compact number: rounded to 3 decimals, without trailing zeros. */
    private fun f(v: Double): String {
        val r = kotlin.math.round(v * 1000) / 1000
        return if (r == floor(r)) r.toLong().toString() else "%.3f".format(java.util.Locale.US, r).trimEnd('0')
    }

    private fun color(argb: Int) = QrColors.hex(argb)

    fun pathData(fig: Figure): String {
        val sb = StringBuilder()
        var cx = 0.0; var cy = 0.0
        for (c in fig.cmds) when (c) {
            is Cmd.Move -> { sb.append("M${f(c.x)} ${f(c.y)}"); cx = c.x; cy = c.y }
            is Cmd.Line -> { sb.append("L${f(c.x)} ${f(c.y)}"); cx = c.x; cy = c.y }
            is Cmd.Arc -> {
                val sx = c.cx + c.r * kotlin.math.cos(Math.toRadians(c.startDeg))
                val sy = c.cy + c.r * kotlin.math.sin(Math.toRadians(c.startDeg))
                if (kotlin.math.abs(sx - cx) > 1e-6 || kotlin.math.abs(sy - cy) > 1e-6) sb.append("L${f(sx)} ${f(sy)}")
                val end = Math.toRadians(c.startDeg + c.sweepDeg)
                val ex = c.cx + c.r * kotlin.math.cos(end); val ey = c.cy + c.r * kotlin.math.sin(end)
                val large = if (kotlin.math.abs(c.sweepDeg) > 180) 1 else 0
                val sweep = if (c.sweepDeg > 0) 1 else 0
                sb.append("A${f(c.r)} ${f(c.r)} 0 $large $sweep ${f(ex)} ${f(ey)}")
                cx = ex; cy = ey
            }
            Cmd.Close -> sb.append("Z")
        }
        return sb.toString()
    }

    fun render(scene: QrScene, logoPngBase64: String?): String {
        val sb = StringBuilder()
        val n = scene.size
        sb.append("""<svg xmlns="http://www.w3.org/2000/svg" width="$n" height="$n" viewBox="0 0 $n $n">""")
        sb.append("<defs>")
        scene.groups.forEachIndexed { i, g ->
            when (val fl = g.fill) {
                is Fill.Linear -> sb.append(
                    """<linearGradient id="g$i" gradientUnits="userSpaceOnUse" x1="${f(fl.x0)}" y1="${f(fl.y0)}" x2="${f(fl.x1)}" y2="${f(fl.y1)}">""" +
                        """<stop offset="0%" stop-color="${color(fl.c0)}"/><stop offset="100%" stop-color="${color(fl.c1)}"/></linearGradient>"""
                )
                is Fill.Radial -> sb.append(
                    """<radialGradient id="g$i" gradientUnits="userSpaceOnUse" cx="${f(fl.cx)}" cy="${f(fl.cy)}" fx="${f(fl.cx)}" fy="${f(fl.cy)}" r="${f(fl.r)}">""" +
                        """<stop offset="0%" stop-color="${color(fl.c0)}"/><stop offset="100%" stop-color="${color(fl.c1)}"/></radialGradient>"""
                )
                is Fill.Solid -> Unit
            }
        }
        sb.append("</defs>")
        scene.background?.let { (p, c) ->
            sb.append("""<rect x="${f(p.x)}" y="${f(p.y)}" width="${f(p.w)}" height="${f(p.h)}" rx="${f(p.rx)}" fill="${color(c)}"/>""")
        }
        scene.groups.forEachIndexed { i, g ->
            val fill = when (val fl = g.fill) { is Fill.Solid -> color(fl.color); else -> "url(#g$i)" }
            sb.append("""<g fill="$fill">""")
            for (fig in g.figures) {
                sb.append("""<path d="${pathData(fig)}"""")
                if (fig.evenOdd) sb.append(""" fill-rule="evenodd"""")
                if (fig.rotationDeg != 0.0) sb.append(""" transform="rotate(${f(fig.rotationDeg)},${f(fig.cx)},${f(fig.cy)})"""")
                sb.append("/>")
            }
            sb.append("</g>")
        }
        if (scene.logo != null && logoPngBase64 != null) {
            val p = scene.logo
            sb.append("""<image x="${f(p.x)}" y="${f(p.y)}" width="${f(p.w)}" height="${f(p.h)}" preserveAspectRatio="xMidYMid meet" href="data:image/png;base64,$logoPngBase64"/>""")
        }
        sb.append("</svg>")
        return sb.toString()
    }
}
