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
    private fun pluck(freq: Double, seconds: Double, noise: Double = 0.01, hum: Double = 0.05, seed: Int = 1, strongSecond: Boolean = false): FloatArray {
        val rnd = Random(seed)
        val n = (seconds * sr).toInt()
        return FloatArray(n) { i ->
            val t = i.toDouble() / sr
            var v = 0.0
            for (h in 1..10) {
                val amp = if (strongSecond && h == 2) 1.4 else 1.0 / h
                v += amp * sin(2 * PI * freq * h * t + h) * exp(-t * (0.8 + 0.3 * h))
            }
            (0.25 * v + hum * sin(2 * PI * 50 * t) + noise * rnd.nextDouble(-1.0, 1.0)).toFloat()
        }
    }

    /** Median of the detected readings, like the view model shows them. */
    private fun measure(signal: FloatArray): TuningReading? {
        val det = PitchDetector(sr)
        val readings = mutableListOf<TuningReading>()
        var p = 0
        while (p < signal.size) {
            val len = minOf(2048, signal.size - p)
            det.process(signal.copyOfRange(p, p + len))?.takeIf { it.clarity > 0.85 }?.let { pitch ->
                GuitarTuning.detect(pitch.frequency)?.let { readings += it }
            }
            p += len
        }
        if (readings.isEmpty()) return null
        val string = readings.groupingBy { it.string }.eachCount().maxBy { it.value }.key
        val cents = readings.filter { it.string == string }.map { it.cents }.sorted()
        return TuningReading(string, 0.0, cents[cents.size / 2])
    }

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
    fun inTuneThreshold() {
        val e = GuitarTuning.STANDARD.last()
        assertTrue(kotlin.math.abs(GuitarTuning.cents(e.frequency * 1.002, e.frequency)) < GuitarTuning.IN_TUNE_CENTS)
    }
}
