package me.winterkind.multitool.timegrapher

import kotlin.math.abs
import kotlin.math.roundToLong

/** Standard beat rates of mechanical watches (beats per hour). */
val STANDARD_BPH = listOf(18000, 19800, 21600, 25200, 28800, 36000)

/** One point of the timegrapher trace: deviation of a beat from the ideal grid. */
data class TracePoint(val timeSec: Double, val deviationMs: Double, val tick: Boolean)

data class BeatResult(
    val bph: Int,
    /** Rate in seconds per day; positive = watch gains. */
    val rateSecPerDay: Double,
    /** Beat error in milliseconds. */
    val beatErrorMs: Double,
    /** Beats used for the fit. */
    val beats: Int,
    /** Share of expected beats that were actually detected, 0..1. */
    val coverage: Double,
    /** Scatter of the beats around the fit (ms), a quality indicator. */
    val jitterMs: Double,
    val trace: List<TracePoint>,
)

/**
 * Timegrapher maths.
 *
 * Every beat gets an index k on the nominal grid (period T = 3600 s / bph). A least-squares fit
 *   t = a + P·k + c·s(k),   s(k) = +½ for even and −½ for odd beats
 * gives the real period P (→ rate) and the offset c between ticks and tocks (→ beat error).
 * Ticks and tocks are interleaved with alternating intervals P + c and P − c; the beat error is
 * half their difference, i.e. |c|.
 */
object BeatAnalyzer {
    /** Picks the standard rate whose period best matches the median interval between beats. */
    fun detectBph(ticks: List<Tick>): Int? {
        if (ticks.size < 6) return null
        val intervals = ticks.zipWithNext { a, b -> b.timeSec - a.timeSec }.filter { it in 0.08..0.25 }
        if (intervals.size < 5) return null
        val median = intervals.sorted()[intervals.size / 2]
        return STANDARD_BPH.minBy { abs(3600.0 / it - median) }
            .takeIf { abs(3600.0 / it - median) / median < 0.06 }
    }

    fun analyze(ticks: List<Tick>, bph: Int): BeatResult? {
        if (ticks.size < 8) return null
        val period = 3600.0 / bph

        // Assign grid indices incrementally so a large rate error cannot accumulate.
        val ks = LongArray(ticks.size)
        for (i in 1 until ticks.size) {
            ks[i] = ks[i - 1] + ((ticks[i].timeSec - ticks[i - 1].timeSec) / period).roundToLong()
        }
        var idx = ticks.indices.filter { i -> i == 0 || ks[i] != ks[i - 1] }
        if (idx.size < 8) return null

        var fit = fit(ticks, ks, idx, period) ?: return null
        // Drop outliers (noise clicks, echoes) and fit again.
        repeat(2) {
            val res = idx.map { i -> abs(residual(ticks[i].timeSec, ks[i], fit)) }
            val mad = res.sorted()[res.size / 2].coerceAtLeast(0.00005)
            val keep = idx.filterIndexed { j, _ -> res[j] <= maxOf(6 * mad, 0.0008) }
            if (keep.size >= 8 && keep.size < idx.size) {
                idx = keep
                fit = fit(ticks, ks, idx, period) ?: return null
            }
        }

        val (a, p, c) = fit
        val rate = (period - p) / p * 86400.0
        val span = (ks[idx.last()] - ks[idx.first()] + 1).toDouble()
        val jitter = idx.map { i -> residual(ticks[i].timeSec, ks[i], fit) }.let { r ->
            kotlin.math.sqrt(r.sumOf { it * it } / r.size) * 1000
        }
        // Trace like a paper timegrapher: deviation from the *nominal* grid, so the slope shows
        // the rate (rising = watch gains, its beats arrive earlier and earlier) and the gap
        // between the tick and tock lines shows the beat error.
        val t0 = ticks[idx.first()].timeSec
        val trace = idx.map { i ->
            val k = ks[i] - ks[idx.first()]
            val ideal = a + period * ks[i]
            TracePoint(ticks[i].timeSec - t0, (ideal - ticks[i].timeSec) * 1000, k % 2 == 0L)
        }
        val meanDev = trace.map { it.deviationMs }.average()
        return BeatResult(
            bph = bph,
            rateSecPerDay = rate,
            beatErrorMs = abs(c) * 1000,
            beats = idx.size,
            coverage = (idx.size / span).coerceAtMost(1.0),
            jitterMs = jitter,
            trace = trace.map { it.copy(deviationMs = it.deviationMs - meanDev) },
        )
    }

    private fun sign(k: Long) = if (k % 2 == 0L) 0.5 else -0.5

    private fun residual(t: Double, k: Long, f: Triple<Double, Double, Double>) =
        t - (f.first + f.second * k + f.third * sign(k))

    /** Least squares for t = a + P·k + c·s via the 3×3 normal equations. */
    private fun fit(ticks: List<Tick>, ks: LongArray, idx: List<Int>, period: Double): Triple<Double, Double, Double>? {
        // Centre the values for numerical stability.
        val k0 = ks[idx.first()]
        val tRef = ticks[idx.first()].timeSec
        var n = 0.0; var sk = 0.0; var ss = 0.0; var skk = 0.0; var sks = 0.0; var sss = 0.0
        var st = 0.0; var skt = 0.0; var sst = 0.0
        for (i in idx) {
            val k = (ks[i] - k0).toDouble()
            val s = sign(ks[i])
            val t = ticks[i].timeSec - tRef - period * k // fit the small deviation only
            n += 1; sk += k; ss += s; skk += k * k; sks += k * s; sss += s * s
            st += t; skt += k * t; sst += s * t
        }
        val m = arrayOf(
            doubleArrayOf(n, sk, ss, st),
            doubleArrayOf(sk, skk, sks, skt),
            doubleArrayOf(ss, sks, sss, sst),
        )
        // Gaussian elimination with partial pivoting
        for (col in 0 until 3) {
            val piv = (col until 3).maxBy { abs(m[it][col]) }
            if (abs(m[piv][col]) < 1e-12) return null
            val tmp = m[col]; m[col] = m[piv]; m[piv] = tmp
            for (r in 0 until 3) if (r != col) {
                val f = m[r][col] / m[col][col]
                for (cc in col until 4) m[r][cc] -= f * m[col][cc]
            }
        }
        val da = m[0][3] / m[0][0]
        val dp = m[1][3] / m[1][1]
        val c = m[2][3] / m[2][2]
        val p = period + dp
        // Back to absolute form: t = a + P·k + c·s with k counted from 0 (not k0).
        val a = tRef + da - p * k0
        return Triple(a, p, c)
    }
}
