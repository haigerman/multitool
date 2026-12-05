package me.winterkind.multitool.timer

import java.net.URLDecoder
import java.net.URLEncoder

/** A saved interval workout. All durations in seconds. */
data class IntervalPreset(
    val id: Long,
    val name: String,
    val warmupSec: Int,
    val rounds: Int,
    val workSec: Int,
    val restSec: Int,
) {
    /** Total duration: warm-up + rounds × work + pauses between rounds (none after the last). */
    val totalSec: Int get() = warmupSec + rounds * workSec + (rounds - 1).coerceAtLeast(0) * restSec

    fun encode(): String = listOf(
        id.toString(), URLEncoder.encode(name, "UTF-8"),
        warmupSec.toString(), rounds.toString(), workSec.toString(), restSec.toString(),
    ).joinToString(";")

    companion object {
        const val MAX_SEC = 99 * 60 + 59
        const val MAX_ROUNDS = 99

        fun decode(line: String): IntervalPreset? = runCatching {
            val p = line.split(";")
            IntervalPreset(
                id = p[0].toLong(),
                name = URLDecoder.decode(p[1], "UTF-8"),
                warmupSec = p[2].toInt(),
                rounds = p[3].toInt(),
                workSec = p[4].toInt(),
                restSec = p[5].toInt(),
            ).sanitized()
        }.getOrNull()

        val DEFAULTS = listOf(
            IntervalPreset(1, "Tabata", warmupSec = 10, rounds = 8, workSec = 20, restSec = 10),
            IntervalPreset(2, "Dehnen", warmupSec = 10, rounds = 6, workSec = 30, restSec = 10),
            IntervalPreset(3, "HIIT 40/20", warmupSec = 15, rounds = 10, workSec = 40, restSec = 20),
        )

        fun encodeAll(list: List<IntervalPreset>) = list.joinToString("\n") { it.encode() }
        fun decodeAll(text: String) = text.lines().filter { it.isNotBlank() }.mapNotNull { decode(it) }
    }

    fun sanitized() = copy(
        name = name.trim().ifEmpty { "Preset" }.take(40),
        warmupSec = warmupSec.coerceIn(0, MAX_SEC),
        rounds = rounds.coerceIn(1, MAX_ROUNDS),
        workSec = workSec.coerceIn(1, MAX_SEC),
        restSec = restSec.coerceIn(0, MAX_SEC),
    )
}

fun formatMinSec(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)

enum class Phase { WARMUP, WORK, REST, DONE }

/** One block of the workout. [round] is 1-based (0 for warm-up). */
data class Segment(val phase: Phase, val round: Int, val durationMs: Long, val startMs: Long) {
    val endMs get() = startMs + durationMs
}

/** Where the workout stands at a given elapsed time. */
data class TimerPosition(
    val index: Int,
    val segment: Segment?,
    val remainingMs: Long,
    val totalRemainingMs: Long,
    val phase: Phase,
)

/** The fixed sequence of segments for a preset. */
class IntervalSchedule(val preset: IntervalPreset) {
    val segments: List<Segment> = buildList {
        var t = 0L
        fun add(phase: Phase, round: Int, sec: Int) {
            if (sec <= 0) return
            add(Segment(phase, round, sec * 1000L, t))
            t += sec * 1000L
        }
        add(Phase.WARMUP, 0, preset.warmupSec)
        for (r in 1..preset.rounds) {
            add(Phase.WORK, r, preset.workSec)
            if (r < preset.rounds) add(Phase.REST, r, preset.restSec)
        }
    }
    val totalMs: Long = segments.lastOrNull()?.endMs ?: 0L

    fun positionAt(elapsedMs: Long): TimerPosition {
        val idx = segments.indexOfFirst { elapsedMs < it.endMs }
        if (idx < 0) return TimerPosition(segments.size, null, 0, 0, Phase.DONE)
        val seg = segments[idx]
        return TimerPosition(idx, seg, seg.endMs - elapsedMs, totalMs - elapsedMs, seg.phase)
    }
}
