package me.winterkind.multitool.tricorder

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.withFrameNanos
import me.winterkind.multitool.ui.LAutoText
import me.winterkind.multitool.ui.LText
import me.winterkind.multitool.ui.Lcars
import me.winterkind.multitool.ui.LcarsPill
import me.winterkind.multitool.ui.LcarsReadout
import me.winterkind.multitool.ui.LcarsSectionHeader
import me.winterkind.multitool.ui.LcarsSegmentSelector
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

fun modeColor(m: TricorderMode): Color = when (m) {
    TricorderMode.GEO -> Lcars.Gold
    TricorderMode.MET -> Lcars.Sky
    TricorderMode.BIO -> Lcars.Green
}

/** Smooth pseudo noise in −1..1 from a few incommensurate sines. */
private fun wobble(t: Float, seed: Int): Float {
    val s = seed * 1.7f
    return (sin(t * 0.9f + s) * 0.5f + sin(t * 2.3f + s * 2.1f) * 0.3f + sin(t * 5.1f + s * 0.7f) * 0.2f)
}

/** One heartbeat (P, QRS, T) for phase 0..1. */
private fun ecg(p: Float): Float {
    fun bump(c: Float, w: Float, a: Float) = a * exp(-((p - c) * (p - c)) / (2 * w * w))
    return bump(0.18f, 0.025f, 0.12f) - bump(0.36f, 0.008f, 0.15f) + bump(0.40f, 0.010f, 1f) -
        bump(0.44f, 0.010f, 0.28f) + bump(0.68f, 0.045f, 0.25f)
}

private fun fmt(v: Float, d: Int) = "%.${d}f".format(Locale.GERMAN, v)

private val STATUS = mapOf(
    TricorderMode.GEO to listOf(
        "Sensorphalanx kalibriert", "Tiefenscan läuft …", "Kristallstruktur wird analysiert",
        "Subraum-Interferenz kompensiert", "Spuren von Dilithium entdeckt", "Isolineare Datenbank abgeglichen",
    ),
    TricorderMode.MET to listOf(
        "Atmosphärenprofil wird erstellt", "Partikeldichte gemessen", "Ionosphäre stabil",
        "Keine toxischen Gase", "Strahlungswerte im Normbereich", "Wettermodell aktualisiert",
    ),
    TricorderMode.BIO to listOf(
        "Lebenszeichen erfasst", "Biosignatur: humanoid", "Neuronale Muster stabil",
        "Keine Pathogene nachweisbar", "DNA-Sequenzierung läuft …", "Vitalwerte im Normbereich",
    ),
)

@Composable
fun TricorderScreen(vm: TricorderViewModel, state: TricorderState) {
    // The tricorder runs (scan + endless sound) as long as this mode is open.
    LaunchedEffect(Unit) { vm.start() }
    TricorderScreen(state, onToggle = vm::toggle, onMode = vm::setMode)
}

@Composable
fun TricorderScreen(state: TricorderState, onToggle: () -> Unit, onMode: (TricorderMode) -> Unit, fixedTime: Float? = null) {
    // Animation clock: runs while the scan is active, freezes when paused.
    val t by produceState(fixedTime ?: 0f, state.active, fixedTime) {
        if (fixedTime != null || !state.active) return@produceState
        val start = withFrameNanos { it }
        val base = value
        while (true) withFrameNanos { now -> value = base + (now - start) / 1e9f }
    }
    val color by animateColorAsState(modeColor(state.mode), tween(500), label = "mode")
    val dim = if (state.active) 1f else 0.35f
    val m = state.mode
    val s = state.sensors

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LcarsSectionHeader("Tricorder · ${m.code}", color, Modifier.weight(1f))
            Spacer(Modifier.width(6.dp))
            val blink = state.active && (floor(t * 2.2f).toInt() % 2 == 0)
            Box(
                Modifier.height(22.dp).clip(RoundedCornerShape(50))
                    .background(if (state.active) (if (blink) Lcars.Mars else Lcars.Red) else Lcars.Dim)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) { LText(if (state.active) "● Scan" else "Bereit", size = 12.sp, color = Lcars.Black, weight = FontWeight.Bold) }
        }
        LcarsSegmentSelector(TricorderMode.entries.map { it to it.code }, m, onMode, Modifier.fillMaxWidth())
        LAutoText(m.title, Modifier.fillMaxWidth(), maxSize = 15.sp, color = color)

        SweepPanel(t, m, color, dim, s.motion)
        Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WavePanel(t, m, color, dim, Modifier.weight(1.6f).fillMaxHeight())
            DataCascade(t, color, dim, Modifier.weight(1f).fillMaxHeight())
        }
        SpectrumPanel(t, m, color, dim)

        // Status ticker
        val msgs = STATUS.getValue(m)
        val msg = if (state.active) msgs[(floor(t / 2.6f).toInt()) % msgs.size] else "Scan angehalten"
        Row(Modifier.fillMaxWidth().height(30.dp)) {
            Box(Modifier.width(16.dp).fillMaxHeight().clip(RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)).background(color))
            Spacer(Modifier.width(4.dp))
            Box(Modifier.weight(1f).fillMaxHeight().background(color.copy(alpha = 0.15f)).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                LAutoText(msg, Modifier.fillMaxWidth(), maxSize = 14.sp, color = color, weight = FontWeight.Bold)
            }
        }

        // Readouts: real phone sensors where available, the rest is pure Starfleet fiction.
        LcarsSectionHeader("Messwerte", Lcars.Lilac)
        val w = { seed: Int -> wobble(t, seed) }
        when (m) {
            TricorderMode.GEO -> {
                LcarsReadout("Magnetfeld", s.magneticUt?.let { "${fmt(it, 1)} µT" } ?: "${fmt(48f + 3 * w(1), 1)} µT", color)
                LcarsReadout("Gesteinsdichte", "${fmt(2.65f + 0.08f * w(2), 2)} g/cm³")
                LcarsReadout("Silikate", "${fmt(61f + 4 * w(3), 1)} %")
                LcarsReadout("Eisenoxid", "${fmt(7.4f + 1.2f * w(4), 1)} %")
                LcarsReadout("Dilithium-Spuren", "${fmt(0.0042f + 0.0015f * w(5), 4)} ppm", Lcars.Pink)
                LcarsReadout("Tiefenscan", "${fmt(120f + 15 * (1 + w(6)), 0)} m")
            }
            TricorderMode.MET -> {
                LcarsReadout("Luftdruck", s.pressureHpa?.let { "${fmt(it, 1)} hPa" } ?: "${fmt(1013f + 2 * w(1), 1)} hPa", color)
                LcarsReadout("Lichtstärke", s.lightLux?.let { "${fmt(it, 0)} lx" } ?: "—", color)
                LcarsReadout("Temperatur", "${fmt(21.4f + 0.6f * w(2), 1)} °C")
                LcarsReadout("Luftfeuchte", "${fmt(46f + 3 * w(3), 0)} %")
                LcarsReadout("Ionisierung", "${fmt(0.31f + 0.05f * w(4), 2)} Kilo-Ion/cm³")
                LcarsReadout("Strahlung", "${fmt(0.11f + 0.02f * w(5), 2)} µSv/h")
            }
            TricorderMode.BIO -> {
                LcarsReadout("Lebensformen", "1 · humanoid", color)
                LcarsReadout("Herzfrequenz", "${fmt(68f + 4 * w(1), 0)} /min", Lcars.Mars)
                LcarsReadout("Körpertemperatur", "${fmt(36.8f + 0.15f * w(2), 1)} °C")
                LcarsReadout("Neuronale Aktivität", "${fmt(72f + 6 * w(3), 0)} %")
                LcarsReadout("Bewegung (Sensor)", "${fmt(s.motion, 2)} m/s²")
                LcarsReadout("Spezies-Abgleich", "Homo sapiens · 99,7 %")
            }
        }

        LcarsPill(
            if (state.active) "Scan pausieren" else "Scan starten",
            if (state.active) Lcars.Violet else color, Modifier.fillMaxWidth(), height = 50.dp, onClick = onToggle,
        )
        LText(
            "Tricorder-Attrappe zur Unterhaltung. Magnetfeld, Luftdruck, Licht und Bewegung stammen aus den " +
                "Sensoren des Handys (sofern vorhanden), alle anderen Werte sind erfunden.",
            size = 12.sp, color = Lcars.Violet,
        )
        LText(
            "Sound: „tricorder.mp3“ von chrishailey – freesound.org/s/632136 – Lizenz CC BY 4.0 (in OGG umgewandelt).",
            size = 11.sp, color = Lcars.Violet,
        )
        Spacer(Modifier.height(12.dp))
    }
}

/** Radar-like sensor sweep with contacts that light up as the beam passes. */
@Composable
private fun SweepPanel(t: Float, mode: TricorderMode, color: Color, dim: Float, motion: Float) {
    val contacts = remember(mode) {
        val r = Random(mode.ordinal * 31 + 7)
        List(if (mode == TricorderMode.BIO) 4 else 7) { Triple(r.nextFloat() * 2 * PI.toFloat(), 0.2f + r.nextFloat() * 0.75f, 0.5f + r.nextFloat()) }
    }
    Canvas(
        Modifier.fillMaxWidth().height(220.dp)
            .clip(RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp, topEnd = 6.dp, bottomEnd = 6.dp))
            .background(Color(0xFF0B0812))
    ) {
        // LCARS side caps
        drawRect(color.copy(alpha = 0.9f * dim), Offset(0f, 0f), Size(18.dp.toPx(), size.height))
        drawRect(color.copy(alpha = 0.9f * dim), Offset(18.dp.toPx(), 0f), Size(size.width, 3.dp.toPx()))
        drawRect(color.copy(alpha = 0.9f * dim), Offset(18.dp.toPx(), size.height - 3.dp.toPx()), Size(size.width, 3.dp.toPx()))
        val cx = 18.dp.toPx() + (size.width - 18.dp.toPx()) / 2
        val cy = size.height / 2
        val rMax = minOf(size.width - 18.dp.toPx(), size.height) / 2 - 10.dp.toPx()
        // rings and crosshair
        for (i in 1..4) drawCircle(color.copy(alpha = 0.22f * dim), rMax * i / 4, Offset(cx, cy), style = Stroke(1.5f))
        drawLine(color.copy(alpha = 0.22f * dim), Offset(cx - rMax, cy), Offset(cx + rMax, cy), 1.5f)
        drawLine(color.copy(alpha = 0.22f * dim), Offset(cx, cy - rMax), Offset(cx, cy + rMax), 1.5f)
        // range ticks
        for (k in 0 until 36) {
            val a = k * 10 * PI.toFloat() / 180
            val len = if (k % 3 == 0) 8.dp.toPx() else 4.dp.toPx()
            drawLine(
                color.copy(alpha = 0.5f * dim),
                Offset(cx + cos(a) * rMax, cy + sin(a) * rMax), Offset(cx + cos(a) * (rMax - len), cy + sin(a) * (rMax - len)), 2f,
            )
        }
        val sweep = (t * 1.6f) % (2 * PI.toFloat())
        // sweep beam: a fading wedge behind the leading edge
        rotate(sweep * 180 / PI.toFloat(), Offset(cx, cy)) {
            drawArc(
                Brush.sweepGradient(
                    0f to Color.Transparent, 0.82f to Color.Transparent, 1f to color.copy(alpha = 0.55f * dim), center = Offset(cx, cy),
                ),
                startAngle = 0f, sweepAngle = 360f, useCenter = true,
                topLeft = Offset(cx - rMax, cy - rMax), size = Size(rMax * 2, rMax * 2),
            )
            drawLine(color.copy(alpha = dim), Offset(cx, cy), Offset(cx + rMax, cy), 3f)
        }
        // contacts brighten when the beam passes, then fade
        for ((i, c) in contacts.withIndex()) {
            val (ang, dist, size0) = c
            val drift = 0.04f * sin(t * 0.7f + i) + motion * 0.01f
            val a = ang + drift
            val behind = ((sweep - a) % (2 * PI.toFloat()) + 2 * PI.toFloat()) % (2 * PI.toFloat())
            val glow = exp(-behind / 1.4f) * dim
            val p = Offset(cx + cos(a) * rMax * dist, cy + sin(a) * rMax * dist)
            drawCircle(color.copy(alpha = 0.15f + 0.85f * glow), (3.dp.toPx() + 3.dp.toPx() * size0) * (0.6f + 0.4f * glow), p)
            if (glow > 0.4f) drawCircle(Color.White.copy(alpha = glow * 0.8f), 7.dp.toPx() * size0, p, style = Stroke(1.5f))
        }
        drawCircle(color.copy(alpha = dim), 4.dp.toPx(), Offset(cx, cy))
    }
}

/** Oscilloscope: superimposed sensor waves, or an ECG trace in BIO mode. */
@Composable
private fun WavePanel(t: Float, mode: TricorderMode, color: Color, dim: Float, modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp)).background(Color(0xFF0B0812))) {
        drawRect(color.copy(alpha = 0.8f * dim), Offset(0f, 0f), Size(10.dp.toPx(), size.height))
        val left = 14.dp.toPx()
        val w = size.width - left
        for (g in 1..3) drawLine(color.copy(alpha = 0.12f * dim), Offset(left, size.height * g / 4), Offset(size.width, size.height * g / 4), 1f)
        val n = 90
        if (mode == TricorderMode.BIO) {
            val path = Path()
            for (i in 0..n) {
                val x = i.toFloat() / n
                val phase = ((x * 2.2f + t * 1.15f) % 1f)
                val y = size.height * (0.7f - 0.55f * ecg(phase))
                if (i == 0) path.moveTo(left, y) else path.lineTo(left + x * w, y)
            }
            drawPath(path, Lcars.Mars.copy(alpha = dim), style = Stroke(2.5f))
        } else {
            val waves = listOf(Triple(3.1f, 1.7f, color), Triple(5.3f, -2.4f, Lcars.Lilac), Triple(8.7f, 3.3f, Lcars.Periwinkle))
            for ((wi, wv) in waves.withIndex()) {
                val (freq, speed, c) = wv
                val path = Path()
                for (i in 0..n) {
                    val x = i.toFloat() / n
                    val amp = 0.32f - wi * 0.07f + 0.06f * sin(t * 0.8f + wi)
                    val y = size.height * (0.5f - amp * sin(x * freq * 2 * PI.toFloat() + t * speed) * (0.7f + 0.3f * sin(x * 9 + t * 3)))
                    if (i == 0) path.moveTo(left, y) else path.lineTo(left + x * w, y)
                }
                drawPath(path, c.copy(alpha = (0.9f - wi * 0.2f) * dim), style = Stroke(2f))
            }
        }
    }
}

/** LCARS number cascade: scrolling columns of codes, a few highlighted. */
@Composable
private fun DataCascade(t: Float, color: Color, dim: Float, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier.clip(RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp)).background(Color(0xFF0B0812))) {
        val cols = 3
        val lineH = 12.dp.toPx()
        val colW = size.width / cols
        val rows = (size.height / lineH).toInt() + 2
        for (c in 0 until cols) {
            val speed = 9f + c * 4f
            val shift = (t * speed) % lineH
            val baseRow = floor(t * speed / lineH).toInt()
            for (r in 0 until rows) {
                val idx = baseRow + r
                val rnd = Random(idx * 97 + c * 13)
                val code = "%02d-%03d".format(rnd.nextInt(100), rnd.nextInt(1000))
                val hot = rnd.nextInt(9) == 0
                val y = r * lineH - shift
                if (y > size.height) continue
                // Measure first: drawing with an offset near the edge would otherwise get
                // negative layout constraints for rows that scroll out at the bottom.
                val layout = measurer.measure(
                    code,
                    TextStyle(fontFamily = Lcars.Font, fontSize = 9.sp, color = (if (hot) Lcars.Orange else color).copy(alpha = (if (hot) 1f else 0.55f) * dim)),
                )
                drawText(layout, topLeft = Offset(c * colW + 4.dp.toPx(), y))
            }
        }
        drawRect(color.copy(alpha = 0.8f * dim), Offset(size.width - 8.dp.toPx(), 0f), Size(8.dp.toPx(), size.height))
    }
}

/** Spectral analysis: bouncing bars with LCARS colour zones. */
@Composable
private fun SpectrumPanel(t: Float, mode: TricorderMode, color: Color, dim: Float) {
    Canvas(Modifier.fillMaxWidth().height(70.dp)) {
        val n = 28
        val gap = 3.dp.toPx()
        val bw = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val base = 0.35f + 0.25f * sin(i * 0.45f + mode.ordinal)
            val v = (base + 0.35f * abs(wobble(t * 1.8f + i * 0.33f, i + mode.ordinal * 5))).coerceIn(0.05f, 1f)
            val h = size.height * v * dim.coerceAtLeast(0.6f)
            val c = when {
                v > 0.85f -> Lcars.Mars
                v > 0.65f -> Lcars.Orange
                else -> color
            }
            drawRoundRect(c.copy(alpha = dim), Offset(i * (bw + gap), size.height - h), Size(bw, h), CornerRadius(2f))
        }
    }
}
