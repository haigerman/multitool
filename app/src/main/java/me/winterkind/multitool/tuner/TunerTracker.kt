package me.winterkind.multitool.tuner

/** What the tuner shows after one block of audio. */
data class TrackerOutput(
    /** Median-smoothed reading, null = nothing to show. */
    val reading: TuningReading?,
    /** true while the note is still being heard. */
    val live: Boolean,
)

/**
 * Turns raw pitch estimates into a steady display: clarity check, string detection, median of
 * the last readings, and "tracking" so a fading note keeps being followed with relaxed limits.
 * Pure Kotlin, used by the view model and the unit tests alike.
 */
class TunerTracker(sampleRate: Int) {
    val detector = PitchDetector(sampleRate)
    private val recent = ArrayDeque<TuningReading>()
    private var lastHeardMs = Long.MIN_VALUE / 2

    companion object {
        /** Clarity needed for a reading to set the displayed value (accurate to about ±1 cent). */
        const val CLARITY_VALUE = 0.90
        /**
         * Lower clarity of the same string only keeps the note alive while it fades; such
         * readings are less accurate, so they do not change the displayed value.
         */
        const val CLARITY_KEEP_ALIVE = 0.60
        /** Readings that set the value also need the note ≥ 5× (≈ +14 dB) above the background. */
        const val VALUE_SNR = 5.0
        /** Short gaps (one weak block) do not end the note. */
        const val LIVE_GAP_MS = 400L
        /** After the note has faded, the last value stays visible (dimmed) this long. */
        const val HOLD_MS = 2500L
    }

    fun process(samples: FloatArray, count: Int, nowMs: Long): TrackerOutput {
        val tracking = recent.isNotEmpty() && nowMs - lastHeardMs < LIVE_GAP_MS
        detector.tracking = tracking
        val pitch = detector.process(samples, count)
        val candidate = pitch?.let { GuitarTuning.detect(it.frequency) }
        var reading: TuningReading? = null
        if (pitch != null && candidate != null) {
            val snrOk = detector.noiseFloor <= 0.0 || pitch.level >= detector.noiseFloor * VALUE_SNR
            if (pitch.clarity >= CLARITY_VALUE && (snrOk || recent.isEmpty())) {
                reading = candidate
                if (recent.isNotEmpty() && recent.last().string != candidate.string) recent.clear()
                recent.addLast(candidate)
                if (recent.size > 5) recent.removeFirst()
                lastHeardMs = nowMs
            } else if (tracking && pitch.clarity >= CLARITY_KEEP_ALIVE &&
                candidate.string == recent.last().string &&
                kotlin.math.abs(candidate.cents - recent.last().cents) < 30
            ) {
                lastHeardMs = nowMs // fading note: still there, keep showing the last good value
                reading = recent.last()
            }
        }
        val live = reading != null || (recent.isNotEmpty() && nowMs - lastHeardMs < LIVE_GAP_MS)
        if (!live && nowMs - lastHeardMs > HOLD_MS) recent.clear()
        val smoothed = if (recent.isEmpty()) null else {
            val c = recent.map { it.cents }.sorted()[recent.size / 2]
            val f = recent.map { it.frequency }.sorted()[recent.size / 2]
            TuningReading(recent.last().string, f, c)
        }
        return TrackerOutput(smoothed, live)
    }
}
