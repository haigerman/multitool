package me.winterkind.multitool.tuner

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
import kotlin.math.abs

data class TunerState(
    val running: Boolean = false,
    val level: Float = 0f,
    /** Smoothed reading of the string currently sounding, null = nothing heard. */
    val reading: TuningReading? = null,
    /** true while the note is still sounding; false = last value held after it faded. */
    val live: Boolean = false,
    /** Strings that were held in tune for a moment. */
    val tuned: Set<Int> = emptySet(),
    val error: String? = null,
)

class TunerViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(TunerState())
    val state: StateFlow<TunerState> = _state.asStateFlow()
    private var job: Job? = null

    companion object {
        const val SAMPLE_RATE = 48_000
        private const val IN_TUNE_HOLD_MS = 700L
    }

    fun resetTuned() = _state.update { it.copy(tuned = emptySet()) }

    fun toggle() = if (_state.value.running) stop() else start()

    @SuppressLint("MissingPermission")
    fun start() {
        if (job?.isActive == true) return
        _state.update { it.copy(running = true, error = null) }
        job = viewModelScope.launch(Dispatchers.IO) {
            val me = coroutineContext[Job]
            val am = getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val raw = am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
            val source = if (raw) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
            val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try {
                AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, SAMPLE_RATE / 4))
            } catch (e: Exception) {
                _state.update { it.copy(running = false, error = "Mikrofon nicht verfügbar: ${e.message}") }
                return@launch
            }
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                _state.update { it.copy(running = false, error = "Mikrofon konnte nicht geöffnet werden") }
                return@launch
            }
            val tracker = TunerTracker(SAMPLE_RATE)
            val detector = tracker.detector
            val shorts = ShortArray(2048)
            val floats = FloatArray(shorts.size)
            var inTuneSince = 0L
            var inTuneString = -1
            try {
                rec.startRecording()
                while (isActive) {
                    val n = rec.read(shorts, 0, shorts.size)
                    if (n < 0) {
                        _state.update { it.copy(error = "Aufnahmefehler ($n)") }
                        break
                    }
                    for (i in 0 until n) floats[i] = shorts[i] / 32768f
                    val now = System.currentTimeMillis()
                    val out = tracker.process(floats, n, now)
                    val smoothed = out.reading
                    val live = out.live

                    // A string counts as tuned after staying within tolerance for a moment.
                    var tuned = _state.value.tuned
                    if (live && smoothed != null && abs(smoothed.cents) <= GuitarTuning.IN_TUNE_CENTS) {
                        if (inTuneString != smoothed.string.number) { inTuneString = smoothed.string.number; inTuneSince = now }
                        if (now - inTuneSince >= IN_TUNE_HOLD_MS) tuned = tuned + smoothed.string.number
                    } else {
                        inTuneString = -1
                        if (live && smoothed != null && abs(smoothed.cents) > 15) tuned = tuned - smoothed.string.number
                    }

                    val levelDb = (20 * kotlin.math.log10(detector.lastLevel.coerceAtLeast(1e-5)) + 70) / 60
                    _state.update {
                        it.copy(
                            level = levelDb.toFloat().coerceIn(0f, 1f),
                            reading = smoothed,
                            live = live,
                            tuned = tuned,
                        )
                    }
                }
            } finally {
                runCatching { rec.stop() }
                rec.release()
                // Only report "stopped" if no newer recording has been started meanwhile.
                if (job == null || job === me) _state.update { it.copy(running = false, level = 0f, live = false) }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        _state.update { it.copy(running = false, level = 0f, live = false) }
    }

    override fun onCleared() = stop()
}
