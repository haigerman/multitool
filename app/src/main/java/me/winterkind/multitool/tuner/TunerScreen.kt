package me.winterkind.multitool.tuner

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

private const val SCALE_CENTS = 50.0

enum class TuneStatus { NONE, LOW, HIGH, OK }

fun statusOf(cents: Double?): TuneStatus = when {
    cents == null -> TuneStatus.NONE
    abs(cents) <= GuitarTuning.IN_TUNE_CENTS -> TuneStatus.OK
    cents < 0 -> TuneStatus.LOW
    else -> TuneStatus.HIGH
}

fun centsColor(cents: Double): Color = when {
    abs(cents) <= GuitarTuning.IN_TUNE_CENTS -> Lcars.Green
    abs(cents) <= 15 -> Lcars.Gold
    else -> Lcars.Mars
}

@Composable
fun TunerScreen(vm: TunerViewModel, state: TunerState) =
    TunerScreen(state, onStart = vm::start, onToggle = vm::toggle, onReset = vm::resetTuned)

@Composable
fun TunerScreen(
    state: TunerState,
    onStart: () -> Unit,
    onToggle: () -> Unit,
    onReset: () -> Unit,
    permissionCheck: (() -> Boolean)? = null,
    autoStart: Boolean = true,
) {
    val context = LocalContext.current
    fun hasMic() = permissionCheck?.invoke()
        ?: (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    var granted by remember { mutableStateOf(hasMic()) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) onStart()
    }
    // A tuner should listen right away: start as soon as the screen opens.
    LaunchedEffect(Unit) {
        if (!autoStart) return@LaunchedEffect
        if (granted) onStart() else launcher.launch(Manifest.permission.RECORD_AUDIO)
    }

    val r = state.reading
    val status = statusOf(r?.cents)
    val dim = if (state.live) 1f else 0.45f

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LcarsSectionHeader("Akustikgitarre · Stimmgerät", Lcars.Orange)

        val message = when {
            state.error != null -> state.error
            !state.running -> "Pausiert"
            r == null -> "Saite anschlagen – Saite wird automatisch erkannt"
            !state.live -> "Letzte Messung · Saite erneut anschlagen"
            status == TuneStatus.OK -> "Gestimmt"
            status == TuneStatus.LOW -> "Zu tief – Saite höher stimmen"
            else -> "Zu hoch – Saite tiefer stimmen"
        }
        LAutoText(
            message, Modifier.fillMaxWidth(), maxSize = 18.sp, weight = FontWeight.Bold,
            color = when {
                state.error != null -> Lcars.Mars
                r == null || !state.live -> Lcars.Lilac
                else -> centsColor(r.cents)
            },
        )

        // ── Note display ────────────────────────────────────────────────
        NoteDisplay(r, state.live, Modifier.alpha(dim))

        // ── Deviation scanner ───────────────────────────────────────────
        DirectionRow(status, state.live)
        CentsScanner(r?.cents, state.live)
        Row(Modifier.fillMaxWidth()) {
            listOf("−50", "−25", "0", "+25", "+50").forEachIndexed { i, s ->
                LText(
                    s, size = 11.sp, color = Lcars.Periwinkle, modifier = Modifier.weight(1f),
                    align = when (i) { 0 -> TextAlign.Start; 4 -> TextAlign.End; else -> TextAlign.Center },
                )
            }
        }
        LText("Cent (100 Cent = 1 Halbton)", size = 11.sp, color = Lcars.Violet)

        // ── Strings ─────────────────────────────────────────────────────
        LcarsSectionHeader("Saiten · Standardstimmung", Lcars.Sky)
        StringStrip(current = r?.string?.number?.takeIf { state.live }, tuned = state.tuned)
        LcarsReadout("Gestimmt", "${state.tuned.size} von 6", if (state.tuned.size == 6) Lcars.Green else Lcars.Tan)

        // ── Controls / signal ───────────────────────────────────────────
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LcarsPill(
                if (state.running) "Pause" else "Zuhören",
                if (state.running) Lcars.Violet else Lcars.Peach,
                Modifier.weight(1f), height = 44.dp,
            ) {
                if (state.running || granted) onToggle() else launcher.launch(Manifest.permission.RECORD_AUDIO)
            }
            LcarsPill("Zurücksetzen", Lcars.Periwinkle, Modifier.weight(1f), height = 44.dp, onClick = onReset)
        }
        LText("Mikrofonpegel", size = 13.sp, color = Lcars.Periwinkle)
        LcarsMeter(state.level, Modifier.fillMaxWidth(), segments = 30, onColor = Lcars.Sky, height = 12.dp)

        LcarsSectionHeader("Anleitung", Lcars.Violet)
        LText(
            "Handy in die Nähe des Schalllochs halten und eine Saite einzeln anschlagen. Die App erkennt " +
                "die Saite selbst und zeigt, ob sie zu tief, zu hoch oder richtig gestimmt ist. Grün heißt: " +
                "innerhalb von ±${GuitarTuning.IN_TUNE_CENTS.toInt()} Cent. Hintergrundgeräusche, Brummen und " +
                "Sprache werden herausgefiltert.",
            size = 13.sp, color = Lcars.Tan,
        )
        Spacer(Modifier.height(12.dp))
    }
}

/** Big note letter with octave, string number, measured vs. target frequency and cents. */
@Composable
private fun NoteDisplay(r: TuningReading?, live: Boolean, modifier: Modifier) {
    val color by animateColorAsState(r?.let { centsColor(it.cents) } ?: Lcars.Dim, tween(250), label = "note")
    Row(modifier.fillMaxWidth().height(130.dp)) {
        Box(
            Modifier
                .width(22.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50))
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Box(Modifier.width(6.dp).fillMaxHeight().background(color.copy(alpha = 0.5f)))
        Spacer(Modifier.width(12.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.Bottom) {
                LText(r?.string?.note ?: "–", size = 104.sp, color = color, weight = FontWeight.Bold, maxLines = 1)
                LText(r?.string?.octave?.toString() ?: "", size = 30.sp, color = color, modifier = Modifier.padding(bottom = 18.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                LText(r?.let { "${it.string.number}. Saite" } ?: "Keine Saite", size = 18.sp, color = Lcars.Tan, maxLines = 1)
                LText(
                    r?.let { "%+.1f Cent".format(Locale.GERMAN, it.cents) } ?: "",
                    size = 26.sp, color = color, weight = FontWeight.Bold, maxLines = 1,
                )
                LText(
                    r?.let { "%.2f Hz".format(Locale.GERMAN, it.frequency) } ?: "",
                    size = 15.sp, color = Lcars.Periwinkle, maxLines = 1,
                )
                LText(
                    r?.let { "Ziel %.2f Hz".format(Locale.GERMAN, it.string.frequency) } ?: "",
                    size = 15.sp, color = Lcars.Violet, maxLines = 1,
                )
            }
        }
    }
}

/** "▼ Zu tief" — "Gestimmt" — "Zu hoch ▲" LCARS pills; the active one glows (pulses). */
@Composable
private fun DirectionRow(status: TuneStatus, live: Boolean) {
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        0.55f, 1f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "pulse",
    )
    Row(Modifier.fillMaxWidth().height(40.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        DirPill("▼ Zu tief", status == TuneStatus.LOW && live, Lcars.Mars, pulse, RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50), Modifier.weight(1f))
        DirPill("Gestimmt", status == TuneStatus.OK && live, Lcars.Green, 1f, RoundedCornerShape(0), Modifier.weight(1.1f))
        DirPill("Zu hoch ▲", status == TuneStatus.HIGH && live, Lcars.Mars, pulse, RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50), Modifier.weight(1f))
    }
}

@Composable
private fun DirPill(label: String, active: Boolean, color: Color, pulse: Float, shape: RoundedCornerShape, modifier: Modifier) {
    val bg by animateColorAsState(if (active) color.copy(alpha = pulse) else Lcars.Dim, tween(200), label = "dir")
    Box(
        modifier.fillMaxHeight().clip(shape).background(bg).padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        LAutoText(label, maxSize = 16.sp, color = if (active) Lcars.Black else Lcars.Violet, weight = FontWeight.Bold)
    }
}

/**
 * LCARS deviation scanner: a row of segments from −50 to +50 cents. Segments light up from the
 * centre towards the deviation; the centre block turns green when the string is in tune. A
 * white pill marks the exact value and glides smoothly.
 */
@Composable
private fun CentsScanner(cents: Double?, live: Boolean) {
    val target = (cents ?: 0.0).coerceIn(-SCALE_CENTS, SCALE_CENTS).toFloat()
    val pos by animateFloatAsState(target, spring(dampingRatio = 0.75f, stiffness = 300f), label = "needle")
    Canvas(Modifier.fillMaxWidth().height(58.dp)) {
        val segs = 21                 // odd: one centre segment
        val gap = 3.dp.toPx()
        val segW = (size.width - gap * (segs - 1)) / segs
        val barTop = 12.dp.toPx()
        val barH = size.height - 24.dp.toPx()
        val centre = segs / 2
        val segCents = 2 * SCALE_CENTS / segs
        val litTo = if (cents != null && live) (pos / segCents).toInt() else 0
        for (i in 0 until segs) {
            val off = i - centre
            val x = i * (segW + gap)
            val isCentre = off == 0
            val lit = cents != null && live && (
                (isCentre && abs(pos) <= GuitarTuning.IN_TUNE_CENTS) ||
                    (litTo < 0 && off in litTo..-1) || (litTo > 0 && off in 1..litTo)
                )
            val segCentre = off * segCents
            val zone = centsColor(segCentre)
            val c = when {
                lit -> zone
                isCentre -> Lcars.Green.copy(alpha = 0.25f)
                else -> zone.copy(alpha = 0.13f)
            }
            // Taller centre block and taller outer segments: an LCARS "V" profile
            val h = if (isCentre) size.height else barH * (0.55f + 0.45f * abs(off) / centre)
            val top = if (isCentre) 0f else barTop + (barH - h) / 2
            drawRoundRect(c, Offset(x, top), Size(segW, h), CornerRadius(if (isCentre) segW / 3 else 0f))
        }
        if (cents != null) {
            val x = ((pos + SCALE_CENTS) / (2 * SCALE_CENTS) * size.width).toFloat()
            val w = 8.dp.toPx()
            val alpha = if (live) 1f else 0.4f
            drawRoundRect(Color.White.copy(alpha = alpha), Offset(x - w / 2, 2.dp.toPx()), Size(w, size.height - 4.dp.toPx()), CornerRadius(w / 2))
        }
    }
}

/** Six LCARS blocks for the strings, low E → high E. */
@Composable
private fun StringStrip(current: Int?, tuned: Set<Int>) {
    Row(Modifier.fillMaxWidth().height(78.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        GuitarTuning.STANDARD.forEachIndexed { i, s ->
            val isCurrent = current == s.number
            val isTuned = s.number in tuned
            val bg by animateColorAsState(
                when {
                    isCurrent -> Lcars.Orange
                    isTuned -> Lcars.Green
                    else -> Lcars.Violet.copy(alpha = 0.55f)
                },
                tween(250), label = "string",
            )
            val shape = when (i) {
                0 -> RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
                GuitarTuning.STANDARD.lastIndex -> RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
                else -> RoundedCornerShape(0.dp)
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(shape).background(bg).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                LText(if (isTuned) "✓" else "${s.number}", size = 13.sp, color = Lcars.Black, weight = FontWeight.Bold)
                LText(s.note, size = 22.sp, color = Lcars.Black, weight = FontWeight.Bold)
                LText(s.octave.toString(), size = 11.sp, color = Lcars.Black)
            }
        }
    }
}
