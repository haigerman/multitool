package me.winterkind.multitool.timer

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.winterkind.multitool.ui.LAutoText
import me.winterkind.multitool.ui.LText
import me.winterkind.multitool.ui.Lcars
import me.winterkind.multitool.ui.LcarsMeter
import me.winterkind.multitool.ui.LcarsPill
import me.winterkind.multitool.ui.LcarsReadout
import me.winterkind.multitool.ui.LcarsSectionHeader
import me.winterkind.multitool.ui.lcarsText

fun phaseColor(p: Phase): Color = when (p) {
    Phase.WARMUP -> Lcars.Gold
    Phase.WORK -> Lcars.Orange
    Phase.REST -> Lcars.Sky
    Phase.DONE -> Lcars.Green
}

fun phaseLabel(p: Phase) = when (p) {
    Phase.WARMUP -> "Aufwärmen"
    Phase.WORK -> "Belastung"
    Phase.REST -> "Pause"
    Phase.DONE -> "Fertig"
}

/** Ceil to whole seconds, as every countdown does (shows 0:01 until the very end). */
private fun ceilSec(ms: Long) = ((ms + 999) / 1000).toInt()

@Composable
fun TimerScreen(vm: TimerViewModel, state: TimerUiState) = TimerScreen(
    state,
    onNew = vm::newPreset, onEdit = vm::editPreset, onStart = vm::startRun,
    onDraft = vm::updateDraft, onSave = vm::saveDraft, onDelete = vm::deletePreset, onCancel = { vm.back() },
    onPause = vm::togglePause, onSkip = vm::skip, onStop = { vm.back() }, onRestart = vm::restart,
    onToggleSound = vm::toggleSound,
)

@Composable
fun TimerScreen(
    state: TimerUiState,
    onNew: () -> Unit,
    onEdit: (IntervalPreset) -> Unit,
    onStart: (IntervalPreset) -> Unit,
    onDraft: (IntervalPreset) -> Unit,
    onSave: () -> Unit,
    onDelete: (IntervalPreset) -> Unit,
    onCancel: () -> Unit,
    onPause: () -> Unit,
    onSkip: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onToggleSound: () -> Unit,
) {
    AnimatedContent(
        targetState = state.mode,
        transitionSpec = {
            val forward = targetState.ordinal > initialState.ordinal
            (fadeIn(tween(250, 80)) + slideInHorizontally(tween(350)) { if (forward) it / 3 else -it / 3 })
                .togetherWith(fadeOut(tween(180)) + slideOutHorizontally(tween(300)) { if (forward) -it / 4 else it / 4 })
        },
        label = "timer-mode",
    ) { mode ->
        when (mode) {
            TimerScreenMode.LIST -> PresetList(state, onNew, onEdit, onStart, onToggleSound)
            TimerScreenMode.EDIT -> state.draft?.let { PresetEditor(it, state.presets.any { p -> p.id == it.id }, onDraft, onSave, onDelete, onCancel) }
            TimerScreenMode.RUN -> state.run?.let { RunView(it, onPause, onSkip, onStop, onRestart) }
        }
    }
}

// ═══ Preset list ════════════════════════════════════════════════════════

@Composable
private fun PresetList(
    state: TimerUiState,
    onNew: () -> Unit,
    onEdit: (IntervalPreset) -> Unit,
    onStart: (IntervalPreset) -> Unit,
    onToggleSound: () -> Unit,
) {
    val colors = listOf(Lcars.Orange, Lcars.Lilac, Lcars.Sky, Lcars.Peach, Lcars.Periwinkle, Lcars.Gold)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LcarsSectionHeader("Intervall-Timer · Presets", Lcars.Orange)
        if (state.presets.isEmpty()) {
            LText("Noch keine Presets. Lege mit „Neues Preset“ eines an.", size = 15.sp, color = Lcars.Tan)
        }
        state.presets.forEachIndexed { i, p ->
            PresetRow(p, colors[i % colors.size], onStart = { onStart(p) }, onEdit = { onEdit(p) })
        }
        Spacer(Modifier.height(4.dp))
        LcarsPill("+ Neues Preset", Lcars.Peach, Modifier.fillMaxWidth(), height = 50.dp, onClick = onNew)
        LcarsPill(
            if (state.soundOn) "Signaltöne: an" else "Signaltöne: aus",
            if (state.soundOn) Lcars.Periwinkle else Lcars.Violet,
            Modifier.fillMaxWidth(), height = 40.dp, onClick = onToggleSound,
        )
        LText(
            "Signale: aufsteigender Ton = Los, fallender Ton = Pause, drei kurze Töne vor jedem " +
                "Wechsel, Dreiklang am Ende. Lautstärke über die Lautstärketasten.",
            size = 12.sp, color = Lcars.Violet,
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun PresetRow(p: IntervalPreset, color: Color, onStart: () -> Unit, onEdit: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(84.dp)) {
        Box(
            Modifier.width(18.dp).fillMaxHeight()
                .clip(RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50))
                .background(color)
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            LAutoText(p.name, Modifier.fillMaxWidth(), maxSize = 22.sp, minSize = 12.sp, color = color, weight = FontWeight.Bold)
            LAutoText(
                "${p.rounds} × ${formatMinSec(p.workSec)} · Pause ${formatMinSec(p.restSec)}",
                Modifier.fillMaxWidth(), maxSize = 14.sp, color = Lcars.Tan,
            )
            LAutoText(
                "Aufwärmen ${formatMinSec(p.warmupSec)} · Gesamt ${formatMinSec(p.totalSec)}",
                Modifier.fillMaxWidth(), maxSize = 13.sp, color = Lcars.Periwinkle,
            )
        }
        Spacer(Modifier.width(6.dp))
        Column(Modifier.width(84.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LcarsPill("Start", color, Modifier.fillMaxWidth(), height = 44.dp, onClick = onStart)
            LcarsPill("Ändern", Lcars.Violet, Modifier.fillMaxWidth(), height = 36.dp, onClick = onEdit)
        }
    }
}

// ═══ Editor ═════════════════════════════════════════════════════════════

/** Time steps: 5 s up to 1 min, 15 s up to 5 min, then 30 s. */
private fun stepUp(sec: Int) = sec + when { sec < 60 -> 5; sec < 300 -> 15; else -> 30 }
private fun stepDown(sec: Int) = sec - when { sec <= 60 -> 5; sec <= 300 -> 15; else -> 30 }

@Composable
private fun PresetEditor(
    draft: IntervalPreset,
    exists: Boolean,
    onDraft: (IntervalPreset) -> Unit,
    onSave: () -> Unit,
    onDelete: (IntervalPreset) -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LcarsSectionHeader(if (exists) "Preset bearbeiten" else "Neues Preset", Lcars.Lilac)

        LText("Name", size = 14.sp, color = Lcars.Periwinkle)
        Row(Modifier.fillMaxWidth().height(48.dp)) {
            Box(Modifier.width(14.dp).fillMaxHeight().clip(RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)).background(Lcars.Lilac))
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier.weight(1f).fillMaxHeight().background(Color(0xFF1A1424)).padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.name.isEmpty()) LText("z. B. Morgendehnen", size = 20.sp, color = Lcars.Violet)
                BasicTextField(
                    value = draft.name,
                    onValueChange = { onDraft(draft.copy(name = it.take(40))) },
                    singleLine = true,
                    textStyle = lcarsText(20.sp, Lcars.Tan),
                    cursorBrush = SolidColor(Lcars.Orange),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Stepper("Aufwärmen", formatMinSec(draft.warmupSec), Phase.WARMUP,
            onMinus = { onDraft(draft.copy(warmupSec = stepDown(draft.warmupSec).coerceAtLeast(0))) },
            onPlus = { onDraft(draft.copy(warmupSec = stepUp(draft.warmupSec).coerceAtMost(IntervalPreset.MAX_SEC))) })
        Stepper("Durchläufe", "${draft.rounds}", Phase.DONE,
            onMinus = { onDraft(draft.copy(rounds = (draft.rounds - 1).coerceAtLeast(1))) },
            onPlus = { onDraft(draft.copy(rounds = (draft.rounds + 1).coerceAtMost(IntervalPreset.MAX_ROUNDS))) })
        Stepper("Rundendauer", formatMinSec(draft.workSec), Phase.WORK,
            onMinus = { onDraft(draft.copy(workSec = stepDown(draft.workSec).coerceAtLeast(5))) },
            onPlus = { onDraft(draft.copy(workSec = stepUp(draft.workSec).coerceAtMost(IntervalPreset.MAX_SEC))) })
        Stepper("Pause zwischen Runden", formatMinSec(draft.restSec), Phase.REST,
            onMinus = { onDraft(draft.copy(restSec = stepDown(draft.restSec).coerceAtLeast(0))) },
            onPlus = { onDraft(draft.copy(restSec = stepUp(draft.restSec).coerceAtMost(IntervalPreset.MAX_SEC))) })

        LcarsReadout("Gesamtdauer", formatMinSec(draft.totalSec), Lcars.Orange)
        TimelinePreview(draft)

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LcarsPill("Abbrechen", Lcars.Violet, Modifier.weight(1f), height = 48.dp, onClick = onCancel)
            LcarsPill("Speichern", Lcars.Peach, Modifier.weight(1.3f), height = 48.dp, onClick = onSave)
        }
        if (exists) {
            LcarsPill("Preset löschen", Lcars.Red, Modifier.fillMaxWidth(), height = 40.dp) { onDelete(draft) }
        }
        LText("Tipp: −/+ gedrückt halten zählt schnell weiter.", size = 12.sp, color = Lcars.Violet)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun Stepper(label: String, value: String, phase: Phase, onMinus: () -> Unit, onPlus: () -> Unit) {
    val color = phaseColor(phase)
    Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(10.dp).fillMaxHeight().background(color))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            LAutoText(label, Modifier.fillMaxWidth(), maxSize = 14.sp, color = Lcars.Periwinkle)
            LText(value, size = 30.sp, color = color, weight = FontWeight.Bold, maxLines = 1)
        }
        RepeatPill("−", color, RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50), onMinus)
        Spacer(Modifier.width(4.dp))
        RepeatPill("+", color, RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50), onPlus)
    }
}

/** Button that repeats its action while held (first after 400 ms, then every 90 ms). */
@Composable
private fun RepeatPill(label: String, color: Color, shape: RoundedCornerShape, onStep: () -> Unit) {
    val action by rememberUpdatedState(onStep)
    Box(
        Modifier.width(56.dp).height(48.dp).clip(shape).background(color)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    action()
                    coroutineScope {
                        val repeater = launch {
                            delay(400)
                            while (true) { action(); delay(90) }
                        }
                        tryAwaitRelease()
                        repeater.cancel()
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        LText(label, size = 28.sp, color = Lcars.Black, weight = FontWeight.Bold)
    }
}

/** Proportional bar of the workout: warm-up, work and pauses in their colours. */
@Composable
private fun TimelinePreview(p: IntervalPreset, progressMs: Long? = null) {
    val sch = IntervalSchedule(p)
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        if (sch.totalMs <= 0) return@Canvas
        val gap = 2.dp.toPx()
        for (s in sch.segments) {
            val x0 = (s.startMs.toFloat() / sch.totalMs) * size.width
            val x1 = (s.endMs.toFloat() / sch.totalMs) * size.width
            val done = progressMs != null && s.endMs <= progressMs
            val c = phaseColor(s.phase).let { if (done) it.copy(alpha = 0.25f) else it }
            drawRect(c, Offset(x0, 0f), Size((x1 - x0 - gap).coerceAtLeast(1f), size.height))
        }
        if (progressMs != null) {
            val x = (progressMs.toFloat() / sch.totalMs).coerceIn(0f, 1f) * size.width
            drawRect(Color.White, Offset(x - 1.5.dp.toPx(), -2f), Size(3.dp.toPx(), size.height + 4f))
        }
    }
}

// ═══ Running ════════════════════════════════════════════════════════════

@Composable
private fun RunView(run: RunState, onPause: () -> Unit, onSkip: () -> Unit, onStop: () -> Unit, onRestart: () -> Unit) {
    val p = run.preset
    val pos = run.position
    val seg = pos.segment
    val color by animateColorAsState(phaseColor(pos.phase), tween(400), label = "phase")
    val title = when (pos.phase) {
        Phase.WORK, Phase.REST -> if (pos.phase == Phase.WORK) "Runde ${seg?.round} / ${p.rounds}" else "Pause · nach Runde ${seg?.round}"
        else -> phaseLabel(pos.phase)
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LcarsSectionHeader(p.name, Lcars.Lilac)

        // Phase banner
        Row(Modifier.fillMaxWidth().height(46.dp)) {
            Box(Modifier.width(28.dp).fillMaxHeight().clip(RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)).background(color))
            Spacer(Modifier.width(4.dp))
            Box(Modifier.weight(1f).fillMaxHeight().background(color).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterEnd) {
                LAutoText(title, maxSize = 24.sp, color = Lcars.Black, weight = FontWeight.Bold)
            }
        }

        // Countdown
        LAutoText(
            if (run.finished) "0:00" else formatMinSec(ceilSec(pos.remainingMs)),
            Modifier.fillMaxWidth(), maxSize = 120.sp, minSize = 48.sp, color = color, weight = FontWeight.Bold,
            fitTexts = listOf("88:88"),
        )
        val phaseFrac = seg?.let { 1f - pos.remainingMs.toFloat() / it.durationMs } ?: 1f
        LcarsMeter(phaseFrac, Modifier.fillMaxWidth(), segments = 30, onColor = color, height = 16.dp)

        val next = when {
            run.finished -> "Training abgeschlossen"
            run.paused -> "Angehalten"
            else -> nextLabel(p, pos)
        }
        LAutoText(next, Modifier.fillMaxWidth(), maxSize = 17.sp, color = if (run.paused) Lcars.Gold else Lcars.Tan)

        // Controls
        if (run.finished) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LcarsPill("Nochmal", Lcars.Peach, Modifier.weight(1f), height = 52.dp, onClick = onRestart)
                LcarsPill("Zurück", Lcars.Violet, Modifier.weight(1f), height = 52.dp, onClick = onStop)
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LcarsPill(if (run.paused) "Weiter" else "Pause", if (run.paused) Lcars.Green else Lcars.Gold, Modifier.weight(1.3f), height = 56.dp, onClick = onPause)
                LcarsPill("Überspringen", Lcars.Periwinkle, Modifier.weight(1f), height = 56.dp, onClick = onSkip)
            }
            LcarsPill("Stopp", Lcars.Red, Modifier.fillMaxWidth(), height = 40.dp, onClick = onStop)
        }

        // Overview
        LcarsSectionHeader("Ablauf", Lcars.Sky)
        TimelinePreview(p, run.elapsedMs)
        RoundBlocks(p.rounds, currentRound = seg?.round ?: p.rounds, phase = pos.phase, finished = run.finished)
        LcarsReadout("Gesamt verbleibend", formatMinSec(ceilSec(pos.totalRemainingMs)))
        LcarsReadout("Vergangen", formatMinSec((run.elapsedMs / 1000).toInt()))
        Spacer(Modifier.height(12.dp))
    }
}

private fun nextLabel(p: IntervalPreset, pos: TimerPosition): String {
    val sch = IntervalSchedule(p)
    val n = sch.segments.getOrNull(pos.index + 1) ?: return "Danach: Ende"
    val what = when (n.phase) {
        Phase.WORK -> "Runde ${n.round}"
        Phase.REST -> "Pause"
        else -> phaseLabel(n.phase)
    }
    return "Danach: $what · ${formatMinSec((n.durationMs / 1000).toInt())}"
}

/** One LCARS block per round: done = dim, current = lit (pulsing colour), upcoming = outline. */
@Composable
private fun RoundBlocks(rounds: Int, currentRound: Int, phase: Phase, finished: Boolean) {
    val perRow = 10
    val rows = (rounds + perRow - 1) / perRow
    Canvas(Modifier.fillMaxWidth().height((rows * 22).dp)) {
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (perRow - 1)) / perRow
        val h = 18.dp.toPx()
        for (r in 1..rounds) {
            val i = r - 1
            val x = (i % perRow) * (w + gap)
            val y = (i / perRow) * (h + gap)
            val c = when {
                finished || r < currentRound || (r == currentRound && phase == Phase.REST) -> Lcars.Green.copy(alpha = 0.55f)
                r == currentRound && phase == Phase.WORK -> Lcars.Orange
                else -> Lcars.Dim
            }
            drawRect(c, Offset(x, y), Size(w, h))
        }
    }
}
