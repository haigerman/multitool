package me.winterkind.multitool.timer

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TimerScreenMode { LIST, EDIT, RUN }

data class RunState(
    val preset: IntervalPreset,
    val position: TimerPosition,
    val elapsedMs: Long,
    val paused: Boolean,
    val finished: Boolean,
)

data class TimerUiState(
    val presets: List<IntervalPreset> = emptyList(),
    val mode: TimerScreenMode = TimerScreenMode.LIST,
    /** Preset being edited (new presets have id 0). */
    val draft: IntervalPreset? = null,
    val run: RunState? = null,
    val soundOn: Boolean = true,
)

/**
 * Interval timer. Time is measured with the monotonic clock, so the countdown does not drift and
 * is not affected by changes of the wall clock. Pausing stores the elapsed time.
 */
class TimerViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("interval_timer", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(TimerUiState(presets = loadPresets(), soundOn = prefs.getBoolean("sound", true)))
    val state: StateFlow<TimerUiState> = _state.asStateFlow()

    private var ticker: Job? = null
    private var schedule: IntervalSchedule? = null
    /** elapsedRealtime at which elapsed time = 0 (shifted by pauses). */
    private var startClock = 0L
    private var pausedElapsed = 0L
    private var lastIndex = -1
    private var lastBlipSecond = -1L

    // ── Presets ──────────────────────────────────────────────────────────

    private fun loadPresets(): List<IntervalPreset> {
        val text = prefs.getString("presets", null) ?: return IntervalPreset.DEFAULTS
        return IntervalPreset.decodeAll(text)
    }

    private fun savePresets(list: List<IntervalPreset>) {
        prefs.edit().putString("presets", IntervalPreset.encodeAll(list)).apply()
        _state.update { it.copy(presets = list) }
    }

    fun newPreset() = _state.update {
        it.copy(mode = TimerScreenMode.EDIT, draft = IntervalPreset(0, "", 10, 8, 30, 15))
    }

    fun editPreset(p: IntervalPreset) = _state.update { it.copy(mode = TimerScreenMode.EDIT, draft = p) }

    fun updateDraft(p: IntervalPreset) = _state.update { it.copy(draft = p) }

    fun saveDraft() {
        val d = _state.value.draft?.sanitized() ?: return
        val list = _state.value.presets
        val saved = if (d.id == 0L) d.copy(id = (list.maxOfOrNull { it.id } ?: 0) + 1) else d
        val newList = if (list.any { it.id == saved.id }) list.map { if (it.id == saved.id) saved else it } else list + saved
        savePresets(newList)
        _state.update { it.copy(mode = TimerScreenMode.LIST, draft = null) }
    }

    fun deletePreset(p: IntervalPreset) {
        savePresets(_state.value.presets.filterNot { it.id == p.id })
        _state.update { it.copy(mode = TimerScreenMode.LIST, draft = null) }
    }

    fun toggleSound() {
        val on = !_state.value.soundOn
        prefs.edit().putBoolean("sound", on).apply()
        _state.update { it.copy(soundOn = on) }
    }

    /** Back: editor/runner → list. Returns false if already on the list. */
    fun back(): Boolean {
        val s = _state.value
        if (s.mode == TimerScreenMode.LIST) return false
        if (s.mode == TimerScreenMode.RUN) stopRun()
        _state.update { it.copy(mode = TimerScreenMode.LIST, draft = null) }
        return true
    }

    // ── Running ──────────────────────────────────────────────────────────

    fun startRun(p: IntervalPreset) {
        ticker?.cancel()
        schedule = IntervalSchedule(p)
        startClock = SystemClock.elapsedRealtime()
        pausedElapsed = 0
        lastIndex = -1
        lastBlipSecond = -1
        _state.update {
            it.copy(mode = TimerScreenMode.RUN, run = RunState(p, schedule!!.positionAt(0), 0, paused = false, finished = false))
        }
        startTicker()
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = viewModelScope.launch(Dispatchers.Default) {
            while (isActive) {
                tick()
                if (_state.value.run?.finished != false) break
                delay(50)
            }
        }
    }

    private fun tick() {
        val sch = schedule ?: return
        val run = _state.value.run ?: return
        if (run.paused || run.finished) return
        val elapsed = SystemClock.elapsedRealtime() - startClock
        val pos = sch.positionAt(elapsed)

        // Sounds: new phase, and blips in the last 3 s of every phase
        if (pos.index != lastIndex) {
            lastIndex = pos.index
            lastBlipSecond = -1
            cue(
                when (pos.phase) {
                    Phase.WARMUP -> SoundFx.Cue.WARMUP
                    Phase.WORK -> SoundFx.Cue.WORK
                    Phase.REST -> SoundFx.Cue.REST
                    Phase.DONE -> SoundFx.Cue.DONE
                }
            )
        } else if (pos.segment != null) {
            val secLeft = (pos.remainingMs + 999) / 1000 // 3, 2, 1
            if (secLeft in 1..3 && secLeft != lastBlipSecond && pos.segment.durationMs >= 5000) {
                lastBlipSecond = secLeft
                cue(SoundFx.Cue.COUNTDOWN)
            }
        }
        _state.update {
            it.copy(run = run.copy(position = pos, elapsedMs = elapsed, finished = pos.phase == Phase.DONE))
        }
    }

    private fun cue(c: SoundFx.Cue) {
        if (_state.value.soundOn) SoundFx.play(c)
    }

    fun togglePause() {
        val run = _state.value.run ?: return
        if (run.finished) return
        if (run.paused) {
            startClock = SystemClock.elapsedRealtime() - pausedElapsed
            _state.update { it.copy(run = run.copy(paused = false)) }
            startTicker()
        } else {
            pausedElapsed = SystemClock.elapsedRealtime() - startClock
            ticker?.cancel()
            _state.update { it.copy(run = run.copy(paused = true, elapsedMs = pausedElapsed)) }
        }
    }

    /** Jumps to the start of the next phase. */
    fun skip() {
        val sch = schedule ?: return
        val run = _state.value.run ?: return
        if (run.finished) return
        val elapsed = if (run.paused) pausedElapsed else SystemClock.elapsedRealtime() - startClock
        val next = sch.positionAt(elapsed).segment?.endMs ?: return
        if (run.paused) {
            pausedElapsed = next
            lastIndex = sch.positionAt(next).index - 1 // make the next tick announce the phase
            _state.update { it.copy(run = run.copy(position = sch.positionAt(next), elapsedMs = next)) }
        } else {
            startClock = SystemClock.elapsedRealtime() - next
        }
    }

    fun restart() = _state.value.run?.preset?.let { startRun(it) }

    fun stopRun() {
        ticker?.cancel()
        ticker = null
        _state.update { it.copy(run = null) }
    }

    override fun onCleared() = stopRun()
}
