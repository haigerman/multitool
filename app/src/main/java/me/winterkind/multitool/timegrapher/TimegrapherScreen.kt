package me.winterkind.multitool.timegrapher

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import me.winterkind.multitool.ui.LAutoText
import me.winterkind.multitool.ui.LText
import me.winterkind.multitool.ui.Lcars
import me.winterkind.multitool.ui.LcarsMeter
import me.winterkind.multitool.ui.LcarsPill
import me.winterkind.multitool.ui.LcarsReadout
import me.winterkind.multitool.ui.LcarsSectionHeader
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

private const val RATE_SCALE = 60.0     // s/d at the ends of the rate gauge
private const val BE_SCALE = 3.0        // ms at the end of the beat-error gauge

/** COSC chronometer limits for the rate: −4 … +6 s/d. */
fun rateColor(rate: Double): Color = when {
    rate in -4.0..6.0 -> Lcars.Green
    abs(rate) <= 15 -> Lcars.Gold
    else -> Lcars.Mars
}

fun beatErrorColor(be: Double): Color = when {
    be < 0.5 -> Lcars.Green
    be < 1.0 -> Lcars.Gold
    else -> Lcars.Mars
}

private fun fmt(v: Double, pattern: String) = pattern.format(Locale.GERMAN, v)

@Composable
fun TimegrapherScreen(vm: TimegrapherViewModel, state: TimegrapherState) =
    TimegrapherScreen(state, onToggle = vm::toggle, onCycleBph = vm::cycleBph)

@Composable
fun TimegrapherScreen(
    state: TimegrapherState,
    onToggle: () -> Unit,
    onCycleBph: () -> Unit,
    permissionCheck: (() -> Boolean)? = null,
) {
    val context = LocalContext.current
    fun hasMic() = permissionCheck?.invoke()
        ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    var granted by remember { mutableStateOf(hasMic()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) onToggle()
    }
    val r = state.result

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LcarsSectionHeader("Zeitwaage · Gangmessung", Lcars.Orange)

        val status = when {
            state.error != null -> state.error
            !state.running && r != null -> "Messung beendet"
            !state.running -> "Bereit – Uhr ans Mikrofon legen"
            state.ticksHeard < 4 -> "Lausche … kein Ticken erkannt"
            state.detectedBph == null || r == null -> "Takt erkannt – sammle Schläge"
            state.elapsedSec < 20 -> "Messung läuft – Werte stabilisieren sich"
            else -> "Messung läuft"
        }
        LAutoText(
            status, Modifier.fillMaxWidth(), maxSize = 16.sp,
            color = if (state.error != null) Lcars.Mars else if (r != null) Lcars.Green else Lcars.Lilac,
        )

        // ── Rate ──────────────────────────────────────────────────────────
        ValuePanel(
            title = "Gang",
            value = r?.let { fmt(it.rateSecPerDay, "%+.1f") } ?: "—",
            unit = "s/Tag",
            color = r?.let { rateColor(it.rateSecPerDay) } ?: Lcars.Orange,
            sub = r?.let {
                val periodMs = 3600_000.0 / it.bph
                val devMs = -it.rateSecPerDay / 86400.0 * periodMs
                "Taktabweichung ${fmt(devMs, "%+.4f")} ms je Schlag"
            } ?: "Abweichung vom perfekten Takt",
        )
        RateGauge(r?.rateSecPerDay)

        // ── Beat error ────────────────────────────────────────────────────
        ValuePanel(
            title = "Abfallfehler",
            value = r?.let { fmt(it.beatErrorMs, "%.2f") } ?: "—",
            unit = "ms",
            color = r?.let { beatErrorColor(it.beatErrorMs) } ?: Lcars.Lilac,
            sub = when {
                r == null -> "Ungleichheit zwischen Tick und Tock"
                r.beatErrorMs < 0.5 -> "sehr gut im Abfall"
                r.beatErrorMs < 1.0 -> "akzeptabel"
                else -> "Uhr sollte justiert werden"
            },
        )
        BeatErrorGauge(r?.beatErrorMs)

        // ── Controls ──────────────────────────────────────────────────────
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LcarsPill(
                if (state.running) "Stop" else "Messung starten",
                if (state.running) Lcars.Red else Lcars.Peach,
                Modifier.weight(1.4f),
                height = 48.dp,
            ) {
                if (state.running || granted) onToggle() else launcher.launch(Manifest.permission.RECORD_AUDIO)
            }
            LcarsPill(
                state.bphSetting?.let { "%,d".format(Locale.GERMAN, it) } ?: "Auto A/h",
                Lcars.Violet,
                Modifier.weight(1f),
                enabled = !state.running,
                height = 48.dp,
                onClick = onCycleBph,
            )
        }

        // ── Trace ─────────────────────────────────────────────────────────
        LcarsSectionHeader("Zeitwaagen-Spur", Lcars.Sky)
        TraceView(r?.trace.orEmpty(), Modifier.fillMaxWidth().height(170.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Legend("Tick", Lcars.Orange)
            Legend("Tock", Lcars.Lilac)
        }
        LText(
            "Steigende Linien: Uhr geht vor · fallende: Uhr geht nach · Abstand der Linien: Abfallfehler",
            size = 12.sp, color = Lcars.Violet,
        )

        // ── Signal ────────────────────────────────────────────────────────
        LcarsSectionHeader("Signal", Lcars.Periwinkle)
        LText("Mikrofonpegel", size = 13.sp, color = Lcars.Periwinkle)
        LcarsMeter(state.level, Modifier.fillMaxWidth(), segments = 30, onColor = Lcars.Sky, height = 12.dp)
        LcarsReadout(
            "Schlagzahl",
            (r?.bph ?: state.detectedBph)?.let { "%,d A/h · %s Hz".format(Locale.GERMAN, it, fmt(it / 7200.0, "%.1f")) }
                ?: "—",
        )
        LcarsReadout("Schläge im Messfenster", state.ticksHeard.toString())
        r?.let {
            LcarsReadout("Erkennungsquote", "${(it.coverage * 100).toInt()} %", if (it.coverage > 0.9) Lcars.Green else Lcars.Gold)
            LcarsReadout("Streuung", "${fmt(it.jitterMs, "%.2f")} ms", if (it.jitterMs < 0.3) Lcars.Green else Lcars.Gold)
        }
        LcarsReadout("Messdauer", "${state.elapsedSec.toInt()} s")
        LcarsReadout("Mikrofon", if (state.rawSource) "Rohsignal (ohne Filter)" else "Sprachaufnahme")

        LcarsSectionHeader("Anleitung", Lcars.Violet)
        LText(
            "Uhr mit dem Glas nach unten direkt auf das Mikrofon legen – meist unten am Handy neben der " +
                "USB-Buchse. Handy auf eine weiche Unterlage, ruhige Umgebung. Nach etwa 20 Sekunden sind " +
                "die Werte stabil. Für ein vollständiges Bild in mehreren Lagen messen (Zifferblatt oben, " +
                "Krone oben/unten).",
            size = 13.sp, color = Lcars.Tan,
        )
        LText(
            "Die Genauigkeit hängt von der Audio-Uhr des Handys ab (typisch ±2 s/Tag).",
            size = 12.sp, color = Lcars.Violet,
        )
        Spacer(Modifier.height(12.dp))
    }
}

/** LCARS panel: coloured block on the left, title, huge value with unit, explanation. */
@Composable
private fun ValuePanel(title: String, value: String, unit: String, color: Color, sub: String) {
    Row(Modifier.fillMaxWidth().height(110.dp)) {
        Box(
            Modifier
                .width(22.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50))
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Box(Modifier.width(6.dp).fillMaxHeight().background(color.copy(alpha = 0.5f)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            LText(title, size = 16.sp, color = color, weight = FontWeight.Bold, maxLines = 1)
            Row(verticalAlignment = Alignment.Bottom) {
                LAutoText(
                    value, Modifier.weight(1f, fill = false),
                    maxSize = 50.sp, minSize = 24.sp, color = color, weight = FontWeight.Bold,
                    fitTexts = listOf("+888,8", "8,88"),
                )
                LText(" $unit", size = 18.sp, color = Lcars.Tan, modifier = Modifier.padding(bottom = 8.dp), maxLines = 1)
            }
            LAutoText(sub, Modifier.fillMaxWidth(), maxSize = 13.sp, color = Lcars.Periwinkle)
        }
    }
}

/** Centred scale −60 … +60 s/d, COSC band highlighted, pill marker at the value. */
@Composable
private fun RateGauge(rate: Double?) {
    Column {
        Canvas(Modifier.fillMaxWidth().height(34.dp)) {
            val segs = 24
            val gap = 3.dp.toPx()
            val segW = (size.width - gap * (segs - 1)) / segs
            val barTop = 10.dp.toPx()
            val barH = 14.dp.toPx()
            for (i in 0 until segs) {
                val lo = -RATE_SCALE + i * (2 * RATE_SCALE / segs)
                val hi = lo + 2 * RATE_SCALE / segs
                val cosc = hi > -4.0 && lo < 6.0
                val c = when {
                    cosc -> Lcars.Green.copy(alpha = 0.55f)
                    abs(lo + hi) / 2 <= 15 -> Lcars.Gold.copy(alpha = 0.35f)
                    else -> Lcars.Dim
                }
                drawRect(c, Offset(i * (segW + gap), barTop), Size(segW, barH))
            }
            // centre line
            drawRect(Lcars.Tan, Offset(size.width / 2 - 1.dp.toPx(), 4.dp.toPx()), Size(2.dp.toPx(), size.height - 8.dp.toPx()))
            rate?.let { v ->
                val clamped = v.coerceIn(-RATE_SCALE, RATE_SCALE)
                val x = ((clamped + RATE_SCALE) / (2 * RATE_SCALE) * size.width).toFloat()
                val w = 10.dp.toPx()
                val col = if (abs(v) > RATE_SCALE) Lcars.Mars else Color.White
                drawRoundRect(col, Offset(x - w / 2, 0f), Size(w, size.height), CornerRadius(w / 2))
                drawRoundRect(rateColor(v), Offset(x - w / 2 + 2.dp.toPx(), 2.dp.toPx()), Size(w - 4.dp.toPx(), size.height - 4.dp.toPx()), CornerRadius(w / 2))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("−60", "−30", "0", "+30", "+60").forEachIndexed { i, s ->
                LText(
                    s, size = 11.sp, color = Lcars.Periwinkle,
                    modifier = Modifier.weight(1f),
                    align = when (i) {
                        0 -> androidx.compose.ui.text.style.TextAlign.Start
                        4 -> androidx.compose.ui.text.style.TextAlign.End
                        else -> androidx.compose.ui.text.style.TextAlign.Center
                    },
                )
            }
        }
    }
}

/** Segmented 0 … 3 ms scale, lit up to the value, colour zones like a timegrapher. */
@Composable
private fun BeatErrorGauge(be: Double?) {
    Column {
        Canvas(Modifier.fillMaxWidth().height(26.dp)) {
            val segs = 30
            val gap = 3.dp.toPx()
            val segW = (size.width - gap * (segs - 1)) / segs
            val lit = be?.let { ceil(it.coerceAtMost(BE_SCALE) / BE_SCALE * segs).toInt() } ?: 0
            for (i in 0 until segs) {
                val ms = (i + 0.5) * BE_SCALE / segs
                val zone = beatErrorColor(ms)
                val c = if (i < lit) zone else zone.copy(alpha = 0.18f)
                val h = size.height * (0.45f + 0.55f * i / segs) // rising staircase
                drawRect(c, Offset(i * (segW + gap), size.height - h), Size(segW, h))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            listOf("0", "1", "2", "3 ms").forEachIndexed { i, s ->
                LText(
                    s, size = 11.sp, color = Lcars.Periwinkle, modifier = Modifier.weight(1f),
                    align = if (i == 3) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start,
                )
            }
        }
    }
}

/** Paper-strip style trace: time → right, deviation from the ideal beat grid ↑. */
@Composable
private fun TraceView(points: List<TracePoint>, modifier: Modifier) {
    val maxDevLabel = max(2.0, points.maxOfOrNull { abs(it.deviationMs) } ?: 0.0).let { ceil(it).coerceAtMost(30.0) }
    val span = max(10.0, points.lastOrNull()?.timeSec ?: 0.0)
    Column {
    Canvas(modifier.clip(RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp)).background(Color(0xFF0C0814))) {
        val capW = 18.dp.toPx()
        // LCARS caps on the left and a thin frame bar on top/bottom
        drawRect(Lcars.Sky, Offset(0f, 0f), Size(capW, size.height))
        drawRect(Lcars.Sky, Offset(capW, 0f), Size(size.width - capW, 3.dp.toPx()))
        drawRect(Lcars.Sky, Offset(capW, size.height - 3.dp.toPx()), Size(size.width - capW, 3.dp.toPx()))
        val left = capW + 8.dp.toPx()
        val right = size.width - 6.dp.toPx()
        val top = 10.dp.toPx()
        val bottom = size.height - 10.dp.toPx()
        val midY = (top + bottom) / 2

        val maxDev = max(2.0, points.maxOfOrNull { abs(it.deviationMs) } ?: 0.0).let { ceil(it).coerceAtMost(30.0) }
        // grid: one line per ms (or per 5 ms when zoomed out)
        val step = if (maxDev > 10) 5 else 1
        var g = 0
        while (g <= maxDev) {
            for (sgn in listOf(1, -1)) {
                val y = (midY - sgn * g / maxDev * (bottom - top) / 2).toFloat()
                drawLine(
                    if (g == 0) Lcars.Periwinkle.copy(alpha = 0.7f) else Lcars.Periwinkle.copy(alpha = 0.18f),
                    Offset(left, y), Offset(right, y), strokeWidth = if (g == 0) 2f else 1f,
                )
            }
            g += step
        }
        if (points.isEmpty()) return@Canvas
        val tMax = max(10.0, points.last().timeSec)
        val r = 2.2.dp.toPx()
        for (p in points) {
            val x = (left + p.timeSec / tMax * (right - left)).toFloat()
            val y = (midY - p.deviationMs.coerceIn(-maxDev, maxDev) / maxDev * (bottom - top) / 2).toFloat()
            drawCircle(if (p.tick) Lcars.Orange else Lcars.Lilac, r, Offset(x, y))
        }
        // scale label marker: small triangle at the right showing ±maxDev
        val tri = Path().apply {
            moveTo(right, top); lineTo(right - 8.dp.toPx(), top); lineTo(right, top + 8.dp.toPx()); close()
        }
        drawPath(tri, Lcars.Sky)
    }
    LText(
        "Skala ±${maxDevLabel.toInt()} ms · Zeitachse ${span.toInt()} s",
        size = 11.sp, color = Lcars.Periwinkle,
    )
    }
}

@Composable
private fun Legend(label: String, color: Color, size: Dp = 12.dp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(size).height(size).clip(RoundedCornerShape(50)).background(color))
        Spacer(Modifier.width(6.dp))
        LText(label, size = 13.sp, color = color)
    }
}
