package io.embodit.muyufish.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** v0.1.1 variety (profile D51 补: repeated feedback must vary): sound takes and floating text never repeat back to back. */
class VarietyTest {
    @Test fun noRepeatNeverPicksTheSameTwiceAndCoversAll() {
        for (seed in 1..20) {
            val p = NoRepeat(6, Random(seed))
            var last = -1
            val seen = HashSet<Int>()
            repeat(300) {
                val i = p.next()
                assertNotEquals("seed $seed", last, i)
                assertTrue(i in 0 until 6)
                seen += i
                last = i
            }
            assertEquals(6, seen.size)
        }
    }

    @Test fun noRepeatIsRoughlyUniform() {
        val p = NoRepeat(6, Random(3))
        val n = IntArray(6)
        repeat(6000) { n[p.next()]++ }
        assertTrue(n.joinToString(), n.all { it in 800..1200 })
    }

    @Test fun takePickerNoRepeatPitchAndBrightness() {
        val t = TakePicker(6, Random(9))
        var last = -1
        repeat(500) {
            val v = (it % 10) / 10f
            val c = t.next(v)
            assertNotEquals(last, c.take)
            last = c.take
            assertTrue(c.rate in 0.95f..1.05f)
            assertEquals(v >= TakePicker.HARD_AT, c.hard)
        }
        // harder strikes are louder; soft ones are never silent
        assertTrue(TakePicker.level(1f) > TakePicker.level(0.5f))
        assertTrue(TakePicker.level(0f) > 0.3f)
        // the pitch spread really uses ±5 %
        val rates = (0 until 400).map { t.next(0.8f).rate }
        assertTrue(rates.min() < 0.965f && rates.max() > 1.035f)
    }

    @Test fun floatLinesRotateWithoutRepeatsAndFixedLinesStay() {
        val p = NoRepeat(FloatPool.SIZE, Random(5))
        val lines = (0 until 200).map { FloatPool.fixedLine(0) ?: p.next() }
        assertTrue(lines.zipWithNext().none { (a, b) -> a == b })
        assertEquals(FloatPool.SIZE, lines.toSet().size)
        assertEquals(0, FloatPool.fixedLine(1))
        assertEquals(6, FloatPool.fixedLine(5))
    }

    @Test fun looksVaryInTintSizeAndDrift() {
        val rnd = Random(11)
        val tints = NoRepeat(Looks.TINTS, rnd)
        val looks = (0 until 50).map { Looks.next(rnd, tints, 0) }
        assertTrue(looks.zipWithNext().none { (a, b) -> a.tint == b.tint })
        assertTrue(looks.map { it.scale }.let { it.max() - it.min() > 0.15f })
        assertTrue(looks.any { it.driftX < -0.01f } && looks.any { it.driftX > 0.01f })
        assertTrue(Looks.next(rnd, tints, 20).scale > 0.9f * 1.09f)
    }

    @Test fun comboTagsAndMilestones() {
        assertEquals(listOf(5, 10, 15, 20, 25, 30, 40, 50), (1..55).filter { ComboTag.shows(it) })
        assertFalse(ComboTag.shows(210))
        assertEquals(listOf(10, 33, 108, 216, 500, 1000, 2000), (1..2000).filter { Milestones.hit(it) })
        assertTrue(Milestones.grand(108))
        assertFalse(Milestones.grand(10))
    }
}
