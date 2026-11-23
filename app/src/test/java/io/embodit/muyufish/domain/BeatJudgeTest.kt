package io.embodit.muyufish.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * design `beatMode.unitCases`: the 11 computed cases and the cancel case, run through the same judge and the same
 * inject grammar the debug `beat inject` uses (BeatInject.parse → BeatJudge.strike, one pass, then finish).
 */
class BeatJudgeTest {
    private data class Expect(val score: Int, val good: Int, val near: Int, val off: Int, val extra: Int, val tier: Int, val streak: Int, val offset: Int)

    private fun run(bpm: Int, vararg tokens: String): BeatResult {
        val j = BeatJudge(bpm)
        for (t in BeatInject.parse(bpm, tokens.toList())) j.strike(t)
        return j.finish()
    }

    private fun check(r: BeatResult, e: Expect) {
        assertEquals("score", e.score, r.score)
        assertEquals("good", e.good, r.good)
        assertEquals("near", e.near, r.near)
        assertEquals("off", e.off, r.off)
        assertEquals("extra", e.extra, r.extra)
        assertEquals("tier", e.tier, r.tier)
        assertEquals("streak", e.streak, r.longestGood)
        assertEquals("offset", e.offset, r.offsetMs)
    }

    @Test fun allOnTheBeat() = check(run(60, "0x32"), Expect(100, 32, 0, 0, 0, 0, 32, 0))

    @Test fun fixedLate190() = check(run(60, "+190x32"), Expect(100, 32, 0, 0, 0, 0, 32, 190))

    @Test fun fixedLate290ClampedTo250() = check(run(60, "+290x32"), Expect(100, 32, 0, 0, 0, 0, 32, 250))

    @Test fun mediumLate30() = check(run(90, "+30x32"), Expect(100, 32, 0, 0, 0, 0, 32, 30))

    @Test fun alternatingEarlyLate() {
        val toks = (0 until 16).flatMap { listOf("-100", "+100") }.toTypedArray()
        check(run(60, *toks), Expect(75, 16, 16, 0, 0, 1, 1, 0))
    }

    @Test fun halfThenNothing() = check(run(60, "0x16", "missx16"), Expect(50, 16, 0, 16, 0, 2, 16, 0))

    @Test fun threeOnOneBeat() = check(run(60, "0x32", "5:+50", "5:+90"), Expect(100, 32, 0, 0, 2, 0, 32, 0))

    @Test fun fastLate240() = check(run(120, "+240x32"), Expect(100, 32, 0, 0, 0, 0, 32, 240))

    @Test fun fastLate260PastHalfABeat() = check(run(120, "+260x32"), Expect(97, 31, 0, 1, 1, 0, 31, -240))

    @Test fun countInFeedsTheMedian() = check(run(60, "c1:+170", "c2:+170", "c3:+170", "c4:+170", "+170x32"), Expect(100, 32, 0, 0, 4, 0, 32, 170))

    @Test fun laterAndLater() = check(run(60, "0x16", "+130x8", "+260x8"), Expect(63, 16, 8, 8, 0, 2, 16, 65))

    /** The 12th case (cancel) is a controller path: a cancelled run writes nothing. Here: a judge that is never finished has no result. */
    @Test fun cancelledRunKeepsNothing() {
        val j = BeatJudge(90)
        for (t in BeatInject.parse(90, listOf("0x10"))) j.strike(t)
        assertEquals(false, j.finished)
        assertEquals(10, j.counts().first)
    }

    @Test fun qaRecipesScores() {
        assertEquals(100, run(60, "0x32").score)
        assertEquals(75, run(60, "0x24", "missx8").score)
        assertEquals(50, run(60, "0x16", "missx16").score)
        assertEquals(25, run(60, "0x8", "missx24").score)
        assertEquals(94, run(90, "0x4", "-200", "+200", "0x26").score)
    }

    @Test fun floatDirectionMatchesTheGrid() {
        // D38: the floating word and the grid cell read the same e
        val j = BeatJudge(90)
        val hits = BeatInject.parse(90, listOf("0x4", "-200", "+200")).map { j.strike(it) }.filterIsInstance<BeatHit.Matched>()
        assertEquals(Mark.GOOD, hits[3].mark)
        assertTrue(hits[4].e < 0 && hits[4].mark != Mark.GOOD)
        assertTrue(hits[5].e > 0 && hits[5].mark != Mark.GOOD)
        assertEquals(hits[4].mark, j.marks[4])
    }

    @Test fun windowsPerTempo() {
        assertEquals(300L, BeatJudge(60).win)
        assertEquals(300L, BeatJudge(90).win)
        assertEquals(250L, BeatJudge(120).win)
        assertEquals(32_000L, BeatJudge(60).endMs)
    }
}
