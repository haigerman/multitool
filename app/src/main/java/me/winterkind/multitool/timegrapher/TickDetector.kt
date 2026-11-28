package me.winterkind.multitool.timegrapher

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** One detected beat (tick or tock) of the balance. */
data class Tick(val timeSec: Double, val level: Float)

/**
 * Finds the escapement clicks of a mechanical watch in a microphone signal.
 *
 * 1. High-pass filter (2 kHz): removes hum, voices and handling noise, the clicks are broadband.
 * 2. Envelope: rectified signal with fast attack and ~1.5 ms release.
 * 3. Adaptive threshold: well above the noise floor (median of recent 10 ms block peaks) and a
 *    fraction of recent click levels, so loud and quiet watches both work.
 * 4. A beat consists of several sounds (unlock, impulse, drop). Like a real timegrapher we time
 *    the first one: the moment its envelope reaches 50 % of the first sound's own peak, which
 *    does not depend on loudness. A refractory period ignores the rest of the same beat.
 */
class TickDetector(private val sampleRate: Int) {
    // Biquad high-pass (RBJ cookbook), 2 kHz, Q 0.707
    private val b0: Double; private val b1: Double; private val b2: Double
    private val a1: Double; private val a2: Double
    private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0

    private val release = exp(-1.0 / (0.0015 * sampleRate))
    private var env = 0.0

    private val blockSize = sampleRate / 100
    private var blockPeak = 0.0
    private var blockFill = 0
    private val blockPeaks = ArrayDeque<Double>()
    private var noiseFloor = 0.0
    private val clickLevels = ArrayDeque<Double>()
    private var clickMedian = 0.0

    /** Minimum time between two clicks; set to ~55 % of the beat period once known. */
    var refractorySec = 0.06

    private var sampleIndex = 0L
    private var lastTickSample = -1_000_000L

    // Candidate click being captured
    private var inClick = false
    private var clickStart = 0L
    private var clickPeak = 0.0
    private val clickEnv = DoubleArray((sampleRate * 0.012).toInt())
    private var clickLen = 0
    // Envelope history so the 50 % point may lie before the threshold crossing.
    private val preLen = (sampleRate * 0.002).toInt()
    private val preRing = DoubleArray(preLen)
    private var preCount = 0
    private var preUsed = 0

    /** Current input level of the filtered signal, 0..1, for the level meter. */
    var inputLevel = 0f
        private set

    init {
        val w0 = 2 * PI * 2000.0 / sampleRate
        val alpha = sin(w0) / (2 * 0.7071)
        val cw = cos(w0)
        val a0 = 1 + alpha
        b0 = (1 + cw) / 2 / a0
        b1 = -(1 + cw) / a0
        b2 = (1 + cw) / 2 / a0
        a1 = -2 * cw / a0
        a2 = (1 - alpha) / a0
    }

    fun threshold(): Double = max(noiseFloor * 4.0, clickMedian * 0.15).coerceAtLeast(1e-4)

    /** Processes samples in −1..1 and returns the clicks found in them. */
    fun process(samples: FloatArray, count: Int = samples.size): List<Tick> {
        val found = mutableListOf<Tick>()
        var levelMax = 0.0
        for (i in 0 until count) {
            val x = samples[i].toDouble()
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            val r = abs(y)
            env = if (r > env) r else env * release + r * (1 - release)
            if (env > levelMax) levelMax = env

            // Noise floor from the median of 10 ms block peaks over the last ~1.5 s.
            if (env > blockPeak) blockPeak = env
            if (++blockFill >= blockSize) {
                blockPeaks.addLast(blockPeak)
                if (blockPeaks.size > 150) blockPeaks.removeFirst()
                noiseFloor = blockPeaks.sorted()[blockPeaks.size / 2]
                blockPeak = 0.0; blockFill = 0
            }

            val thr = threshold()
            if (!inClick) {
                if (env > thr && sampleIndex - lastTickSample > refractorySec * sampleRate && blockPeaks.size >= 20) {
                    inClick = true
                    clickStart = sampleIndex
                    clickPeak = env
                    // Copy the pre-history (oldest first) in front of the click.
                    val pre = minOf(preCount, preLen)
                    for (q in 0 until pre) {
                        clickEnv[q] = preRing[((sampleIndex - pre + q) % preLen).toInt()]
                    }
                    clickLen = pre
                    preUsed = pre
                }
            }
            if (inClick) {
                if (clickLen < clickEnv.size) clickEnv[clickLen++] = env
                if (env > clickPeak) clickPeak = env
                if (clickLen >= clickEnv.size) {
                    // First local maximum after the crossing = peak of the first sound.
                    var m = preUsed
                    while (m + 1 < clickLen && clickEnv[m + 1] >= clickEnv[m]) m++
                    val half = clickEnv[m] * 0.5
                    var j = 0
                    while (j < m && clickEnv[j] < half) j++
                    val frac = if (j >= 1) {
                        val prev = clickEnv[j - 1]
                        (half - prev) / (clickEnv[j] - prev).coerceAtLeast(1e-12)
                    } else 0.0
                    val pos = clickStart - preUsed - 1 + j + frac
                    found += Tick(pos / sampleRate, clickPeak.toFloat())
                    lastTickSample = clickStart
                    clickLevels.addLast(clickPeak)
                    if (clickLevels.size > 30) clickLevels.removeFirst()
                    clickMedian = clickLevels.sorted()[clickLevels.size / 2]
                    inClick = false
                }
            }
            preRing[(sampleIndex % preLen).toInt()] = env
            preCount++
            sampleIndex++
        }
        inputLevel = sqrt(levelMax).toFloat().coerceIn(0f, 1f)
        return found
    }
}
