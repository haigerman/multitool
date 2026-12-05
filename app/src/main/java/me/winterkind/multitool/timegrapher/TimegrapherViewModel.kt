package me.winterkind.multitool.timegrapher

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TimegrapherState(
    val running: Boolean = false,
    /** null = automatic detection. */
    val bphSetting: Int? = null,
    val detectedBph: Int? = null,
    val level: Float = 0f,
    val elapsedSec: Double = 0.0,
    val ticksHeard: Int = 0,
    val result: BeatResult? = null,
    val error: String? = null,
    val rawSource: Boolean = false,
)

/**
 * Records the microphone and runs [TickDetector] + [BeatAnalyzer]. Beat times come from the
 * sample counter, so thread scheduling has no influence on the measurement; the accuracy of the
 * rate depends on the audio clock of the phone (typically ±20 ppm ≈ ±2 s/d).
 */
class TimegrapherViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(TimegrapherState())
    val state: StateFlow<TimegrapherState> = _state.asStateFlow()
    private var job: Job? = null

    companion object {
        const val SAMPLE_RATE = 48_000
        /** Longest stretch of beats used for the result (rolling window). */
        const val WINDOW_SEC = 60.0
    }

    /** Auto → 18000 → … → 36000 → Auto. Only while stopped. */
    fun cycleBph() {
        if (_state.value.running) return
        val options = listOf<Int?>(null) + STANDARD_BPH
        val next = options[(options.indexOf(_state.value.bphSetting) + 1) % options.size]
        _state.update { it.copy(bphSetting = next) }
    }

    fun toggle() = if (_state.value.running) stop() else start()

    @SuppressLint("MissingPermission")
    fun start() {
        if (job?.isActive == true) return
        _state.update { it.copy(running = true, error = null, result = null, ticksHeard = 0, elapsedSec = 0.0, detectedBph = null) }
        job = viewModelScope.launch(Dispatchers.IO) {
            val me = coroutineContext[Job]
            val am = getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as AudioManager
            // UNPROCESSED skips noise suppression and AGC, which would smear the clicks.
            val raw = am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
            val source = if (raw) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try {
                AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SAMPLE_RATE / 2))
            } catch (e: Exception) {
                _state.update { it.copy(running = false, error = "Mikrofon nicht verfügbar: ${e.message}") }
                return@launch
            }
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                _state.update { it.copy(running = false, error = "Mikrofon konnte nicht geöffnet werden") }
                return@launch
            }
            _state.update { it.copy(rawSource = raw) }
            val detector = TickDetector(SAMPLE_RATE)
            val ticks = ArrayDeque<Tick>()
            val shorts = ShortArray(2048)
            val floats = FloatArray(shorts.size)
            var samples = 0L
            var lastUpdate = 0L
            var lockedBph: Int? = _state.value.bphSetting
            var candidate: Int? = null
            var candidateCount = 0
            lockedBph?.let { detector.refractorySec = 0.55 * 3600.0 / it }
            try {
                rec.startRecording()
                while (isActive) {
                    val n = rec.read(shorts, 0, shorts.size)
                    if (n < 0) {
                        _state.update { it.copy(error = "Aufnahmefehler ($n)") }
                        break
                    }
                    for (i in 0 until n) floats[i] = shorts[i] / 32768f
                    ticks.addAll(detector.process(floats, n))
                    samples += n
                    val now = samples.toDouble() / SAMPLE_RATE
                    while (ticks.isNotEmpty() && ticks.first().timeSec < now - WINDOW_SEC) ticks.removeFirst()

                    if (samples - lastUpdate >= SAMPLE_RATE / 4) { // 4 updates per second
                        lastUpdate = samples
                        val recent = ticks.toList()
                        if (_state.value.bphSetting == null && lockedBph == null) {
                            // Lock the beat rate once it was detected 4 times in a row.
                            val d = BeatAnalyzer.detectBph(recent.takeLast(40))
                            if (d != null && d == candidate) candidateCount++ else { candidate = d; candidateCount = 1 }
                            if (d != null && candidateCount >= 4) {
                                lockedBph = d
                                detector.refractorySec = 0.55 * 3600.0 / d
                                // Restart the window: earlier beats may contain false triggers.
                                val cut = recent.lastOrNull()?.timeSec?.minus(2.0) ?: 0.0
                                while (ticks.isNotEmpty() && ticks.first().timeSec < cut) ticks.removeFirst()
                            }
                        }
                        val bph = lockedBph
                        val result = bph?.let { b ->
                            // Use only beats that are still arriving (avoid stale results after the watch is removed).
                            if (recent.isNotEmpty() && now - recent.last().timeSec < 1.0) BeatAnalyzer.analyze(ticks.toList(), b) else null
                        }
                        _state.update {
                            it.copy(
                                level = detector.inputLevel,
                                elapsedSec = now,
                                ticksHeard = ticks.size,
                                detectedBph = bph ?: candidate,
                                result = result ?: it.result?.takeIf { _ -> recent.isNotEmpty() && now - recent.last().timeSec < 3.0 },
                            )
                        }
                    }
                }
            } finally {
                runCatching { rec.stop() }
                rec.release()
                // Only report "stopped" if no newer recording has been started meanwhile.
                if (job == null || job === me) _state.update { it.copy(running = false, level = 0f) }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = false, level = 0f) }
    }

    override fun onCleared() = stop()
}
