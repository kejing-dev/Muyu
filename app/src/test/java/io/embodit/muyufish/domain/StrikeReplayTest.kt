package io.embodit.muyufish.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Trace replays (user 2026-11-22 brief: 慢敲、连敲、停在表面不响、抖动不连响、只转头木鱼不动、拖动后冷启动回到新位置):
 * synthetic 72 Hz tracking traces in the fish frame with σ 1.5 mm noise and 3 % dropped samples, 10 seeds each, fed
 * to the same [StrikeDetector] the scene uses.
 */
class StrikeReplayTest {
    private val t = Timbre.MID
    private val hz = 72.0

    /** A tip path sampled at 72 Hz: [pos] (seconds → fish frame), noise σ [sigma] m, [drop] share of samples lost. */
    private fun trace(seconds: Double, seed: Long, sigma: Float = 0.0015f, drop: Double = 0.03, pos: (Double) -> Vec3): List<Pair<Long, Vec3>> {
        val rnd = Random(seed)
        val out = ArrayList<Pair<Long, Vec3>>()
        var k = 0
        while (k / hz <= seconds) {
            val s = k / hz
            k++
            if (rnd.nextDouble() < drop) continue
            val n = Vec3(rnd.nextGaussian().toFloat() * sigma, rnd.nextGaussian().toFloat() * sigma, rnd.nextGaussian().toFloat() * sigma)
            out += (1000 + (s * 1000).toLong()) to pos(s) + n
        }
        return out
    }

    private fun feed(d: StrikeDetector, id: String, group: String, r: Float, tr: List<Pair<Long, Vec3>>): List<Strike> =
        tr.mapNotNull { (ms, p) -> d.step(id, group, p, r, ms, "test") }

    private val top = FishGeo.strikePoint(t, Zone.CENTER)

    /** Height above the strike point (m) of a tip that comes down from [from] m at [speed] m/s, dips [depth] m in, and goes back up. */
    private fun knock(s: Double, start: Double, from: Float, speed: Float, depth: Float): Float {
        val down = from / speed
        val k = s - start
        return when {
            k < 0 -> from
            k < down -> from - (k * speed).toFloat()
            k < down + 0.05 -> -depth
            k < down + 0.05 + down -> -depth + ((k - down - 0.05) * speed).toFloat()
            else -> from
        }
    }

    @Test fun slowKnockSoundsOnce() {
        for (seed in 1L..10L) {
            val d = StrikeDetector(t)
            val tr = trace(1.6, seed) { s -> top + Vec3(0f, FishGeo.HEAD_R + knock(s, 0.2, 0.06f, 0.25f, 0.006f), 0f) }
            val hits = feed(d, "padR", "padR", FishGeo.HEAD_R, tr)
            assertEquals("seed $seed", 1, hits.size)
            assertEquals(Zone.CENTER, hits[0].zone)
            assertTrue(hits[0].velocity in 0.3f..0.5f)
        }
    }

    @Test fun fourPerSecondTwentyKnocks() {
        for (seed in 1L..10L) {
            val d = StrikeDetector(t)
            // 20 knocks, one every 250 ms, a 4 cm swing at ~1 m/s
            val tr = trace(5.3, seed) { s ->
                val i = (s / 0.25).toInt().coerceAtMost(19)
                top + Vec3(0f, FishGeo.HEAD_R + knock(s, i * 0.25, 0.04f, 1.0f, 0.004f), 0f)
            }
            assertEquals("seed $seed", 20, feed(d, "padR", "padR", FishGeo.HEAD_R, tr).size)
        }
    }

    @Test fun restingOnTheSurfaceIsSilent() {
        for (seed in 1L..10L) {
            val d = StrikeDetector(t)
            // lowered gently (2 cm/s) onto the dome, then resting there for 3 s with σ 1.5 mm jitter
            val tr = trace(4.0, seed) { s -> top + Vec3(0f, StrikeDetector.FINGER_R + (0.02f - (s * 0.02).toFloat()).coerceAtLeast(-0.001f), 0f) }
            assertEquals("seed $seed", 0, feed(d, "R1", "R", StrikeDetector.FINGER_R, tr).size)
        }
    }

    @Test fun jitterAfterAKnockDoesNotRetrigger() {
        for (seed in 1L..10L) {
            val d = StrikeDetector(t)
            // one knock, then the tip stays on the surface with 3 mm jitter (σ 1.5 mm × 2) for 2 s
            val tr = trace(2.6, seed, sigma = 0.003f) { s -> top + Vec3(0f, StrikeDetector.FINGER_R + if (s < 0.4) knock(s, 0.2, 0.05f, 0.5f, 0.003f) else 0f, 0f) }
            assertEquals("seed $seed", 1, feed(d, "R1", "R", StrikeDetector.FINGER_R, tr).size)
        }
    }

    @Test fun sideZonesAndFourFingersOfOneSlapSoundOnce() {
        val d = StrikeDetector(t)
        val left = FishGeo.strikePoint(t, Zone.LEFT)
        var hits = 0
        var zones = HashSet<Zone>()
        for (f in 1..3) {
            val tr = trace(0.8, f.toLong(), drop = 0.0) { s -> left + Vec3(0.004f * f, StrikeDetector.FINGER_R + knock(s, 0.2, 0.05f, 0.6f, 0.004f), 0f) }
            val h = feed(d, "R$f", "R", StrikeDetector.FINGER_R, tr)
            hits += h.size
            zones += h.map { it.zone }
        }
        assertEquals(1, hits)
        assertEquals(setOf(Zone.LEFT), zones)
    }

    @Test fun twoHandsAreIndependent() {
        val d = StrikeDetector(t)
        val tr = trace(0.8, 5, drop = 0.0) { s -> top + Vec3(0f, StrikeDetector.FINGER_R + knock(s, 0.2, 0.05f, 0.6f, 0.004f), 0f) }
        assertEquals(1, feed(d, "R1", "R", StrikeDetector.FINGER_R, tr).size)
        assertEquals(1, feed(d, "L1", "L", StrikeDetector.FINGER_R, tr).size)
    }

    @Test fun fasterKnocksAreStronger() {
        val soft = feed(StrikeDetector(t), "padR", "padR", FishGeo.HEAD_R, trace(1.0, 1, sigma = 0f, drop = 0.0) { s -> top + Vec3(0f, FishGeo.HEAD_R + knock(s, 0.2, 0.06f, 0.3f, 0.005f), 0f) })
        val hard = feed(StrikeDetector(t), "padR", "padR", FishGeo.HEAD_R, trace(1.0, 1, sigma = 0f, drop = 0.0) { s -> top + Vec3(0f, FishGeo.HEAD_R + knock(s, 0.2, 0.06f, 1.4f, 0.01f), 0f) })
        assertTrue(hard[0].velocity > soft[0].velocity + 0.3f)
    }

    @Test fun nothingFromAStaleOrFirstSample() {
        val d = StrikeDetector(t)
        // first sample already inside the fish: no strike; a sample 400 ms later (stale) inside again: no strike
        assertEquals(null, d.step("R1", "R", top, StrikeDetector.FINGER_R, 1000, "t"))
        assertEquals(null, d.step("R1", "R", top + Vec3(0f, 0.05f, 0f), StrikeDetector.FINGER_R, 1400, "t"))
        assertEquals(null, d.step("R1", "R", top, StrikeDetector.FINGER_R, 1800, "t"))
    }

    @Test fun controllerSwingFromAboveStrikes() {
        // the controller's mallet: head 20 cm ahead of the pose, swung down through the middle
        val d = StrikeDetector(t)
        var hits = 0
        for (k in 0..30) {
            val ms = 1000L + k * 14
            val head = top + Vec3(0f, 0.08f - k * 0.004f + FishGeo.HEAD_R, 0f)
            val dir = Vec3(0f, -0.5f, -1f).normalized()
            val pose = MalletRig.pad(head - dir * MalletRig.PAD_REACH, dir)
            if (d.step("padR", "padR", pose.head, FishGeo.HEAD_R, ms, "pad") != null) hits++
        }
        assertEquals(1, hits)
    }

    @Test fun turningTheHeadNeverMovesTheFish() {
        // the placed pose is data: nothing after placing reads the head; a drag that loses its hand freezes in place
        val head = HeadPose(Vec3(0f, 1.6f, 0f), Quat4.IDENTITY)
        val p = Placing.onePress(head, null)
        val g = GrabDrag()
        assertTrue(g.begin(p, p.toWorld(Vec3(-0.17f, 0f, -0.08f)), GrabBy.EYE_HAND, true, 1.6f, 2f))
        val frozen = (0 until 30).map { g.move(null, 1000L + it * 16) }
        assertTrue(frozen.all { it == p })
        // turn the head 90° each way: nothing changes
        for (yaw in listOf(-90f, 90f)) {
            val turned = HeadPose(head.position, Quat4.axisAngle(Vec3.UP, Math.toRadians(yaw.toDouble()).toFloat()))
            assertEquals(p, g.move(null, 3000)!!)
            assertTrue(Placing.offAxisDeg(turned, p.origin) > 45f)
        }
    }

    @Test fun dragThenColdStartComesBackToTheNewSpot() {
        val head = HeadPose(Vec3(0f, 1.6f, 0f), Quat4.IDENTITY)
        val p = Placing.onePress(head, null)
        val g = GrabDrag()
        val start = p.toWorld(Vec3(-0.17f, 0f, -0.08f))
        g.begin(p, start, GrabBy.HAND, true, 1.6f)
        for (k in 0..40) g.move(start + Vec3(0.15f, 0f, 0.05f) * (k / 40f), 1000L + k * 16)
        var saved: FishPose? = null
        val final = g.end { saved = it }!!
        assertEquals(final, saved)
        assertEquals(0.15f, final.origin.x - p.origin.x, 0.01f)
        // cold start: the anchor came back 3 cm off (relocalised); the restore shifts by it and it is still restorable
        val anchorThen = final.origin
        val anchorNow = anchorThen + Vec3(0.03f, 0f, 0f)
        val restored = saved!!.moved(anchorNow - anchorThen)
        assertEquals(final.origin.x + 0.03f, restored.origin.x, 1e-5f)
        assertEquals(final.yaw, restored.yaw, 1e-6f)
        assertTrue(Placing.restorable(head, restored))
    }
}
