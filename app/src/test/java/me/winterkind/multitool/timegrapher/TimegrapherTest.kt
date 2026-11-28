package me.winterkind.multitool.timegrapher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class TimegrapherTest {
    private val sr = 48_000

    /**
     * Synthetic watch: every beat is three decaying bursts (unlock, impulse, drop) like a real
     * escapement, with random loudness, background noise and 50 Hz hum.
     */
    private fun synthesize(
        bph: Int,
        rate: Double,
        beatErrorMs: Double,
        seconds: Double,
        noise: Double = 0.01,
        dropEvery: Int = 0,
        seed: Int = 1,
    ): FloatArray {
        val rnd = Random(seed)
        val n = (seconds * sr).toInt()
        val out = FloatArray(n)
        for (i in 0 until n) {
            out[i] = (rnd.nextDouble(-1.0, 1.0) * noise + 0.05 * sin(2 * PI * 50 * i / sr)).toFloat()
        }
        val period = 3600.0 / bph / (1 + rate / 86400.0)
        var k = 0
        var t = 0.3
        while (t < seconds - 0.05) {
            val shift = (if (k % 2 == 0) 0.5 else -0.5) * beatErrorMs / 1000
            if (dropEvery == 0 || k % dropEvery != dropEvery - 1) {
                val loud = 0.6 + 0.4 * rnd.nextDouble()
                burst(out, t + shift, 0.25 * loud, 5200.0)          // unlock
                burst(out, t + shift + 0.0025, 0.5 * loud, 3800.0)  // impulse
                burst(out, t + shift + 0.0080, 0.9 * loud, 4500.0)  // drop
            }
            k++
            t = 0.3 + k * period
        }
        return out
    }

    private fun burst(out: FloatArray, at: Double, amp: Double, freq: Double) {
        val start = (at * sr).toInt()
        for (j in 0 until (0.004 * sr).toInt()) {
            val i = start + j
            if (i !in out.indices) continue
            val tt = j.toDouble() / sr
            out[i] += (amp * exp(-tt / 0.0008) * sin(2 * PI * freq * tt)).toFloat()
        }
    }

    private fun run(signal: FloatArray, bph: Int? = null): BeatResult? {
        val det = TickDetector(sr)
        val ticks = mutableListOf<Tick>()
        val chunk = 2048
        var p = 0
        while (p < signal.size) {
            val len = minOf(chunk, signal.size - p)
            ticks += det.process(signal.copyOfRange(p, p + len))
            p += len
        }
        val b = bph ?: BeatAnalyzer.detectBph(ticks) ?: return null
        return BeatAnalyzer.analyze(ticks, b)
    }

    @Test
    fun measuresRateAndBeatError() {
        val r = run(synthesize(28800, rate = 12.0, beatErrorMs = 0.7, seconds = 20.0))!!
        assertEquals(28800, r.bph)
        assertEquals(12.0, r.rateSecPerDay, 0.5)
        assertEquals(0.7, r.beatErrorMs, 0.05)
        assertTrue("coverage ${r.coverage}", r.coverage > 0.95)
        // Gaining watch → rising trace
        val first = r.trace.take(20).map { it.deviationMs }.average()
        val last = r.trace.takeLast(20).map { it.deviationMs }.average()
        assertTrue("trace must rise for a gaining watch", last > first)
    }

    @Test
    fun negativeRateOtherBph() {
        val r = run(synthesize(21600, rate = -25.0, beatErrorMs = 1.8, seconds = 20.0, seed = 7))!!
        assertEquals(21600, r.bph)
        assertEquals(-25.0, r.rateSecPerDay, 0.5)
        assertEquals(1.8, r.beatErrorMs, 0.05)
    }

    @Test
    fun perfectWatch() {
        val r = run(synthesize(25200, rate = 0.0, beatErrorMs = 0.0, seconds = 15.0, seed = 3))!!
        assertEquals(25200, r.bph)
        assertEquals(0.0, r.rateSecPerDay, 0.5)
        assertEquals(0.0, r.beatErrorMs, 0.05)
    }

    @Test
    fun survivesMissedBeatsAndNoise() {
        val r = run(synthesize(28800, rate = 5.0, beatErrorMs = 0.4, seconds = 20.0, noise = 0.03, dropEvery = 9, seed = 5))!!
        assertEquals(28800, r.bph)
        assertEquals(5.0, r.rateSecPerDay, 1.0)
        assertEquals(0.4, r.beatErrorMs, 0.08)
        assertTrue("coverage ${r.coverage}", r.coverage in 0.8..0.95)
    }

    @Test
    fun largeRateErrorStillLocks() {
        val r = run(synthesize(36000, rate = 180.0, beatErrorMs = 0.5, seconds = 20.0, seed = 9))!!
        assertEquals(36000, r.bph)
        assertEquals(180.0, r.rateSecPerDay, 1.0)
        assertEquals(0.5, r.beatErrorMs, 0.05)
    }

    @Test
    fun silenceGivesNoResult() {
        assertNull(run(synthesize(28800, 0.0, 0.0, 5.0).also { it.fill(0f) }))
    }
}
