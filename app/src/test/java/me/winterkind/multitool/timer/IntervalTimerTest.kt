package me.winterkind.multitool.timer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class IntervalTimerTest {
    private val tabata = IntervalPreset(1, "Tabata", warmupSec = 10, rounds = 8, workSec = 20, restSec = 10)

    @Test
    fun totalDurationHasNoPauseAfterLastRound() {
        // 10 + 8×20 + 7×10 = 240 s
        assertEquals(240, tabata.totalSec)
        assertEquals(240_000L, IntervalSchedule(tabata).totalMs)
    }

    @Test
    fun scheduleOrder() {
        val seg = IntervalSchedule(tabata).segments
        assertEquals(1 + 8 + 7, seg.size)
        assertEquals(Phase.WARMUP, seg[0].phase)
        assertEquals(Phase.WORK, seg[1].phase); assertEquals(1, seg[1].round)
        assertEquals(Phase.REST, seg[2].phase); assertEquals(1, seg[2].round)
        assertEquals(Phase.WORK, seg.last().phase); assertEquals(8, seg.last().round)
    }

    @Test
    fun positionAtTimes() {
        val s = IntervalSchedule(tabata)
        s.positionAt(0).let { assertEquals(Phase.WARMUP, it.phase); assertEquals(10_000, it.remainingMs) }
        s.positionAt(9_999).let { assertEquals(Phase.WARMUP, it.phase); assertEquals(1, it.remainingMs) }
        s.positionAt(10_000).let { assertEquals(Phase.WORK, it.phase); assertEquals(1, it.segment!!.round); assertEquals(20_000, it.remainingMs) }
        s.positionAt(35_000).let { assertEquals(Phase.REST, it.phase); assertEquals(5_000, it.remainingMs) }
        s.positionAt(40_000).let { assertEquals(Phase.WORK, it.phase); assertEquals(2, it.segment!!.round) }
        s.positionAt(239_000).let { assertEquals(Phase.WORK, it.phase); assertEquals(8, it.segment!!.round); assertEquals(1_000, it.totalRemainingMs) }
        s.positionAt(240_000).let { assertEquals(Phase.DONE, it.phase); assertNull(it.segment) }
    }

    @Test
    fun zeroWarmupAndZeroRestAreSkipped() {
        val p = IntervalPreset(5, "Plank", warmupSec = 0, rounds = 3, workSec = 45, restSec = 0)
        val seg = IntervalSchedule(p).segments
        assertEquals(3, seg.size)
        assertTrue(seg.all { it.phase == Phase.WORK })
        assertEquals(135, p.totalSec)
    }

    @Test
    fun singleRound() {
        val p = IntervalPreset(6, "Einmal", 5, 1, 60, 30)
        assertEquals(65, p.totalSec) // no pause after the only round
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val list = listOf(
            tabata,
            IntervalPreset(7, "Dehnen; Rücken & Hüfte 100%", 15, 12, 45, 15),
            IntervalPreset(8, "Ümläute\nund Zeilen", 0, 1, 5, 0),
        )
        val back = IntervalPreset.decodeAll(IntervalPreset.encodeAll(list))
        assertEquals(list.map { it.sanitized() }, back)
    }

    @Test
    fun corruptDataIsIgnored() {
        val text = IntervalPreset.encodeAll(listOf(tabata)) + "\nkaputt;;;\n3;x;a;b;c;d"
        assertEquals(listOf(tabata), IntervalPreset.decodeAll(text))
    }

    @Test
    fun sanitizeLimits() {
        val p = IntervalPreset(9, "   ", -5, 0, 0, -1).sanitized()
        assertEquals("Preset", p.name)
        assertEquals(0, p.warmupSec); assertEquals(1, p.rounds); assertEquals(1, p.workSec); assertEquals(0, p.restSec)
    }

    @Test
    fun formatting() {
        assertEquals("0:05", formatMinSec(5))
        assertEquals("4:00", formatMinSec(240))
        assertEquals("12:34", formatMinSec(754))
    }

    @Test
    fun soundsAreShortAndNotClipping() {
        for (cue in SoundFx.Cue.entries) {
            val pcm = SoundFx.render(cue)
            val ms = pcm.size * 1000 / SoundFx.RATE
            assertTrue("$cue length $ms ms", ms in 50..1000)
            val peak = pcm.maxOf { abs(it.toInt()) }
            assertTrue("$cue peak $peak", peak in 8_000..32_000)
            // starts and ends softly (no click)
            assertTrue(abs(pcm.first().toInt()) < 500)
            assertTrue(abs(pcm.last().toInt()) < 3000)
        }
    }
}

class LcarsTextTest {
    @org.junit.Test
    fun microSignSurvivesUppercase() {
        org.junit.Assert.assertEquals("47,3 µT", me.winterkind.multitool.ui.lcarsUpper("47,3 µT"))
        org.junit.Assert.assertEquals("0,11 µSV/H", me.winterkind.multitool.ui.lcarsUpper("0,11 µSv/h"))
        org.junit.Assert.assertEquals("GRÜSSE", me.winterkind.multitool.ui.lcarsUpper("Grüße"))
    }
}
