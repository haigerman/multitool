package me.winterkind.multitool.tuner

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow

/** One guitar string with its exact target frequency (equal temperament, A4 = 440 Hz). */
data class GuitarString(val number: Int, val note: String, val octave: Int, val frequency: Double) {
    val label get() = "$note$octave"
}

data class TuningReading(
    val string: GuitarString,
    val frequency: Double,
    /** Deviation from the target in cents (100 cents = one semitone); + = too high. */
    val cents: Double,
)

object GuitarTuning {
    private fun noteFreq(semitonesFromA4: Int) = 440.0 * 2.0.pow(semitonesFromA4 / 12.0)

    /** Standard tuning E A D G B E, from the low (6th) to the high (1st) string. */
    val STANDARD = listOf(
        GuitarString(6, "E", 2, noteFreq(-29)),  //  82.407 Hz
        GuitarString(5, "A", 2, noteFreq(-24)),  // 110.000 Hz
        GuitarString(4, "D", 3, noteFreq(-19)),  // 146.832 Hz
        GuitarString(3, "G", 3, noteFreq(-14)),  // 195.998 Hz
        GuitarString(2, "B", 3, noteFreq(-10)),  // 246.942 Hz
        GuitarString(1, "E", 4, noteFreq(-5)),   // 329.628 Hz
    )

    /** In-tune tolerance in cents. ±5 cents is below what most ears can hear in a chord. */
    const val IN_TUNE_CENTS = 5.0

    fun cents(frequency: Double, target: Double) = 1200 * log2(frequency / target)

    /**
     * Picks the string the player is tuning: the one nearest in pitch (log scale). Notes more than
     * 7 semitones away from every string are ignored (another sound, or a wildly detuned string).
     */
    fun detect(frequency: Double): TuningReading? {
        val best = STANDARD.minBy { abs(cents(frequency, it.frequency)) }
        val c = cents(frequency, best.frequency)
        if (abs(c) > 700) return null
        return TuningReading(best, frequency, c)
    }
}
