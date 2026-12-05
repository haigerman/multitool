package me.winterkind.multitool.tuner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

class TunerTest {
    private val sr = 48_000

    /**
     * Plucked string: 10 harmonics with 1/n amplitudes (2nd harmonic often louder than the
     * fundamental on a real low E), exponential decay, background noise and mains hum.
     */
    private fun pluck(
        freq: Double, seconds: Double, noise: Double = 0.01, hum: Double = 0.05, seed: Int = 1,
        strongSecond: Boolean = false, amp: Double = 0.25, decay: Double = 0.8, silenceBefore: Double = 0.0,
    ): FloatArray {
        val rnd = Random(seed)
        val n = (seconds * sr).toInt()
        val pre = (silenceBefore * sr).toInt()
        return FloatArray(n + pre) { i ->
            val bg = hum * sin(2 * PI * 50 * i / sr) + noise * rnd.nextDouble(-1.0, 1.0)
            if (i < pre) return@FloatArray bg.toFloat()
            val t = (i - pre).toDouble() / sr
            var v = 0.0
            for (h in 1..10) {
                val a = if (strongSecond && h == 2) 1.4 else 1.0 / h
                v += a * sin(2 * PI * freq * h * t + h) * exp(-t * (decay + 0.3 * h))
            }
            (amp * v + bg).toFloat()
        }
    }

    /** Runs the real tracker like the view model; returns all outputs with their time. */
    private fun track(signal: FloatArray): List<Pair<Double, TrackerOutput>> {
        val tracker = TunerTracker(sr)
        val out = mutableListOf<Pair<Double, TrackerOutput>>()
        var p = 0
        while (p < signal.size) {
            val len = minOf(2048, signal.size - p)
            val tMs = (p + len) * 1000L / sr
            out += (p + len).toDouble() / sr to tracker.process(signal.copyOfRange(p, p + len), len, tMs)
            p += len
        }
        return out
    }

    /** Median of the live readings of the most frequent string. */
    private fun measure(signal: FloatArray): TuningReading? {
        val readings = track(signal).mapNotNull { (_, o) -> o.reading?.takeIf { o.live } }
        if (readings.isEmpty()) return null
        val string = readings.groupingBy { it.string }.eachCount().maxBy { it.value }.key
        val cents = readings.filter { it.string == string }.map { it.cents }.sorted()
        return TuningReading(string, 0.0, cents[cents.size / 2])
    }

    /** Last moment (s) at which the note was still shown live. */
    private fun liveUntil(signal: FloatArray) = track(signal).lastOrNull { it.second.live }?.first ?: 0.0

    @Test
    fun targetFrequenciesAreStandard() {
        val f = GuitarTuning.STANDARD.map { it.frequency }
        val expected = listOf(82.407, 110.0, 146.832, 195.998, 246.942, 329.628)
        f.zip(expected).forEach { (a, b) -> assertEquals(b, a, 0.001) }
    }

    @Test
    fun detectsEveryStringAndDeviation() {
        for ((i, s) in GuitarTuning.STANDARD.withIndex()) {
            for (detune in listOf(-30.0, -8.0, 0.0, 4.0, 22.0)) {
                val f = s.frequency * 2.0.pow(detune / 1200)
                val r = measure(pluck(f, 2.0, seed = i * 10 + detune.toInt()))
                    ?: throw AssertionError("${s.label} $detune: no reading")
                assertEquals("${s.label} $detune: string", s, r.string)
                assertEquals("${s.label} $detune: cents", detune, r.cents, 1.0)
            }
        }
    }

    @Test
    fun noOctaveErrorWithStrongSecondHarmonic() {
        val low = GuitarTuning.STANDARD.first()
        val r = measure(pluck(low.frequency, 2.0, strongSecond = true))!!
        assertEquals(low, r.string)
        assertEquals(0.0, r.cents, 1.0)
    }

    @Test
    fun noisyRoom() {
        val a = GuitarTuning.STANDARD[1]
        val r = measure(pluck(a.frequency * 2.0.pow(-12.0 / 1200), 2.0, noise = 0.06, hum = 0.15, seed = 4))!!
        assertEquals(a, r.string)
        assertEquals(-12.0, r.cents, 1.5)
    }

    @Test
    fun noiseAloneGivesNothing() {
        val rnd = Random(3)
        val noise = FloatArray(sr * 2) { (0.05 * rnd.nextDouble(-1.0, 1.0) + 0.1 * sin(2 * PI * 50 * it / sr)).toFloat() }
        assertNull(measure(noise))
    }

    @Test
    fun quietStringIsDetected() {
        // 60× quieter than the normal test pluck (≈ −55 dBFS, below the old fixed limit),
        // in a quiet room, after 2 s of room noise.
        val d = GuitarTuning.STANDARD[2]
        val f = d.frequency * 2.0.pow(9.0 / 1200)
        val r = measure(pluck(f, 2.5, noise = 0.0002, hum = 0.0005, amp = 0.004, silenceBefore = 2.0, seed = 11))
            ?: throw AssertionError("quiet D not detected")
        assertEquals(d, r.string)
        assertEquals(9.0, r.cents, 1.5)
    }

    @Test
    fun fadingStringStaysVisible() {
        // Pluck decaying by ~37 dB within 3 s in a moderately noisy room: the note must stay
        // visible until it is only a few dB above the background, with an accurate value.
        val a = GuitarTuning.STANDARD[1]
        val sig = pluck(a.frequency, 6.0, noise = 0.0015, hum = 0.004, decay = 1.2, silenceBefore = 2.0, seed = 12)
        val until = liveUntil(sig) - 2.0
        assertTrue("note followed only until $until s", until > 3.5)
        // The displayed value stays accurate to the end: readings close to the noise only keep
        // the note visible, they do not change the value.
        val early = track(sig).filter { it.first - 2.0 in 0.3..2.0 && it.second.live }.mapNotNull { it.second.reading }
        early.forEach { assertEquals(0.0, it.cents, 1.0) }
        val late = track(sig).filter { it.first - 2.0 in 2.0..until && it.second.live }.mapNotNull { it.second.reading }
        assertTrue(late.isNotEmpty())
        late.forEach { assertEquals(0.0, it.cents, 1.5) }
    }

    @Test
    fun quietRoomNoiseGivesNothing() {
        val rnd = Random(21)
        val noise = FloatArray(sr * 4) { (0.0015 * rnd.nextDouble(-1.0, 1.0) + 0.004 * sin(2 * PI * 50 * it / sr)).toFloat() }
        assertNull(measure(noise))
    }

    @Test
    fun inTuneThreshold() {
        val e = GuitarTuning.STANDARD.last()
        assertTrue(kotlin.math.abs(GuitarTuning.cents(e.frequency * 1.002, e.frequency)) < GuitarTuning.IN_TUNE_CENTS)
    }
}
