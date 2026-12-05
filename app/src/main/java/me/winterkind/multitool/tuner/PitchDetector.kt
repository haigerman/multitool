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

    // Two cascaded high-passes (steeper) and two low-passes (also anti-alias for decimation).
    private val hp1 = Biquad.highPass(inputRate, 70.0)
    private val hp2 = Biquad.highPass(inputRate, 70.0)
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

    /** Feeds samples (−1..1) and returns a pitch if the current window holds a clear note. */
    fun process(samples: FloatArray, count: Int = samples.size): Pitch? {
        for (i in 0 until count) {
            val y = lp2.process(lp1.process(hp2.process(hp1.process(samples[i].toDouble()))))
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
        // Background: quietest 10 % of the last ~8 s (≈ 190 frames at 42 ms). Long enough that a
        // ringing string does not count as background itself.
        levels.addLast(level)
        if (levels.size > 190) levels.removeFirst()
        noiseFloor = levels.sorted()[levels.size / 10]
        // Before ~1 s of history exists only the absolute minimum applies.
        val gate = if (levels.size < 24) 0.002 else maxOf(noiseFloor * 3.0, 0.002)
        if (level < gate) return null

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
        val threshold = 0.15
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
        if (found < 0) return null
        // Parabolic interpolation for sub-sample accuracy
        val t = found
        val better = if (t in 1 until tauMax) {
            val s0 = diff[t - 1]; val s1 = diff[t]; val s2 = diff[t + 1]
            val denom = 2 * (2 * s1 - s2 - s0)
            if (denom != 0.0) t + (s2 - s0) / denom else t.toDouble()
        } else t.toDouble()
        val clarity = (1 - diff[t]).coerceIn(0.0, 1.0)
        return Pitch(rate / better, clarity, level)
    }
}
