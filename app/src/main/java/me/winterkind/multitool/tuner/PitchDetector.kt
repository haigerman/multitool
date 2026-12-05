package me.winterkind.multitool.tuner

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Biquad filter (RBJ cookbook). */
class Biquad private constructor(
    private val b0: Double, private val b1: Double, private val b2: Double,
    private val a1: Double, private val a2: Double,
) {
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0

    fun process(x: Double): Double {
        val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
        x2 = x1; x1 = x; y2 = y1; y1 = y
        return y
    }

    companion object {
        fun highPass(sr: Int, f: Double, q: Double = 0.7071) = make(sr, f, q, high = true)
        fun lowPass(sr: Int, f: Double, q: Double = 0.7071) = make(sr, f, q, high = false)

        private fun make(sr: Int, f: Double, q: Double, high: Boolean): Biquad {
            val w0 = 2 * PI * f / sr
            val alpha = sin(w0) / (2 * q)
            val cw = cos(w0)
            val a0 = 1 + alpha
            return if (high) {
                Biquad((1 + cw) / 2 / a0, -(1 + cw) / a0, (1 + cw) / 2 / a0, -2 * cw / a0, (1 - alpha) / a0)
            } else {
                Biquad((1 - cw) / 2 / a0, (1 - cw) / a0, (1 - cw) / 2 / a0, -2 * cw / a0, (1 - alpha) / a0)
            }
        }
    }
}

data class Pitch(
    val frequency: Double,
    /** 0..1, how periodic the signal is (1 = perfectly periodic). */
    val clarity: Double,
    /** RMS level of the filtered frame. */
    val level: Double,
)

/**
 * Guitar pitch detection.
 *
 * Input at 48 kHz → band-pass 70–1000 Hz (removes hum, rumble, hiss and most background
 * noise) → decimated to 12 kHz → YIN pitch detection with parabolic interpolation.
 * A noise gate only analyses frames clearly louder than the recent background level, and the
 * YIN clarity rejects noise, speech and chords that are not a clean single note.
 */
class PitchDetector(private val inputRate: Int = 48_000) {
    private val decim = 4
    val rate = inputRate / decim

    // Four cascaded high-passes (8th order, ≈ −25 dB at 50 Hz mains hum, low E at 82 Hz kept)
    // and two low-passes (also anti-alias for decimation).
    private val hp = List(4) { Biquad.highPass(inputRate, 70.0) }
    private val lp1 = Biquad.lowPass(inputRate, 1000.0)
    private val lp2 = Biquad.lowPass(inputRate, 1000.0)
    private var decimCounter = 0

    /** Analysis window at 12 kHz: 2048 samples ≈ 170 ms, enough for several periods of low E. */
    private val window = 2048
    private val ring = DoubleArray(window)
    private var writePos = 0
    private var filled = 0
    private val buf = DoubleArray(window)

    // YIN search range: 60 Hz … 1000 Hz
    private val tauMin = rate / 1000
    private val tauMax = rate / 60
    private val diff = DoubleArray(tauMax + 2)

    // Background level: low percentile of recent frame levels.
    private val levels = ArrayDeque<Double>()
    var noiseFloor = 0.0
        private set
    var lastLevel = 0.0
        private set

    /**
     * Set while a note is being followed: the gate then only needs the signal slightly above the
     * background, so a fading string stays visible much longer.
     */
    var tracking = false

    companion object {
        /** ≈ −66 dBFS: absolute minimum level of the filtered signal. */
        const val MIN_LEVEL = 0.0005
        /** A new note must be this much louder than the background (≈ +6 dB) … */
        const val GATE_NEW = 2.0
        /** … a note already being followed only this much (≈ +3 dB). */
        const val GATE_TRACKING = 1.4
    }

    /** Feeds samples (−1..1) and returns a pitch if the current window holds a clear note. */
    fun process(samples: FloatArray, count: Int = samples.size): Pitch? {
        for (i in 0 until count) {
            var x = samples[i].toDouble()
            for (f in hp) x = f.process(x)
            val y = lp2.process(lp1.process(x))
            if (++decimCounter == decim) {
                decimCounter = 0
                ring[writePos] = y
                writePos = (writePos + 1) % window
                if (filled < window) filled++
            }
        }
        if (filled < window) return null
        // Unroll the ring buffer, oldest sample first.
        val tail = window - writePos
        System.arraycopy(ring, writePos, buf, 0, tail)
        System.arraycopy(ring, 0, buf, tail, writePos)
        return analyze()
    }

    private fun analyze(): Pitch? {
        // Frame level and background estimate
        var sum = 0.0
        for (v in buf) sum += v * v
        val level = sqrt(sum / window)
        lastLevel = level
        // Gate against the background level. Until ~0.5 s of background is known only the
        // absolute minimum applies.
        val factor = if (tracking) GATE_TRACKING else GATE_NEW
        val gate = if (levels.size < 12) MIN_LEVEL else maxOf(noiseFloor * factor, MIN_LEVEL)
        if (level < gate) {
            addBackground(level)
            return null
        }

        // YIN difference function over the first half of the window
        val w = window - tauMax - 1
        for (tau in 1..tauMax) {
            var d = 0.0
            for (j in 0 until w) {
                val delta = buf[j] - buf[j + tau]
                d += delta * delta
            }
            diff[tau] = d
        }
        // Cumulative mean normalised difference
        diff[0] = 1.0
        var running = 0.0
        for (tau in 1..tauMax) {
            running += diff[tau]
            diff[tau] = if (running == 0.0) 1.0 else diff[tau] * tau / running
        }
        // First dip below the threshold, then walk down to its minimum
        val threshold = 0.2
        var tau = tauMin
        var found = -1
        while (tau < tauMax) {
            if (diff[tau] < threshold) {
                while (tau + 1 < tauMax && diff[tau + 1] < diff[tau]) tau++
                found = tau
                break
            }
            tau++
        }
        if (found < 0) {
            addBackground(level)
            return null
        }
        // Parabolic interpolation for sub-sample accuracy
        val t = found
        val better = if (t in 1 until tauMax) {
            val s0 = diff[t - 1]; val s1 = diff[t]; val s2 = diff[t + 1]
            val denom = 2 * (2 * s1 - s2 - s0)
            if (denom != 0.0) t + (s2 - s0) / denom else t.toDouble()
        } else t.toDouble()
        val clarity = (1 - diff[t]).coerceIn(0.0, 1.0)
        if (clarity < 0.6) addBackground(level)
        return Pitch(rate / better, clarity, level)
    }

    /**
     * Background level = median of recent frames *without* a clear tone (last ~8 s). Frames
     * with a note are left out, so playing right after opening the tuner cannot make the note
     * itself count as background.
     */
    private fun addBackground(level: Double) {
        levels.addLast(level)
        if (levels.size > 190) levels.removeFirst()
        noiseFloor = levels.sorted()[levels.size / 2]
    }
}
