package io.embodit.muyufish.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tray mallet (D53 按一下拿起、再按一下放回), contact, bounce, the counter (T6 / T26). */
class MalletAndTallyTest {
    private val t = Timbre.MID

    @Test fun pinchTakesAndPinchAtTheRestPutsBack() {
        val m = HeldMallet()
        val grip = HeldMallet.restGrip()
        assertEquals("take:R", m.step(true, grip, t))
        assertTrue(m.inHand(true))
        // opening the pinch keeps it in the hand
        assertNull(m.step(true, null, t))
        assertTrue(m.inHand(true))
        // a new pinch elsewhere keeps it; a new pinch at the rest puts it back
        assertNull(m.step(true, grip + Vec3(0f, 0.2f, 0f), t))
        assertNull(m.step(true, null, t))
        assertEquals("put:R", m.step(true, grip, t))
        assertEquals(MalletAt.REST, m.at)
    }

    @Test fun theOtherHandCannotSnatchIt() {
        val m = HeldMallet()
        m.step(true, HeldMallet.restGrip(), t)
        assertNull(m.step(false, HeldMallet.restGrip(), t))
        assertTrue(m.inHand(true))
    }

    @Test fun tapLiftsToFloatAndAFloatingMalletCanBeTaken() {
        val m = HeldMallet()
        m.tapped()
        assertEquals(MalletAt.FLOAT, m.at)
        val f = FishGeo.floatPoseOf(t)
        val onHandle = f.head - f.dir * 0.12f
        assertEquals("take:L", m.step(false, onHandle, t))
        m.reset()
        assertEquals(MalletAt.REST, m.at)
    }

    @Test fun aPinchFarFromTheMalletTakesNothing() {
        val m = HeldMallet()
        assertNull(m.step(true, Vec3(-0.1f, 0.05f, 0.1f), t))
        assertEquals(MalletAt.REST, m.at)
    }

    @Test fun handMalletPointsFromTheWristThroughThePinch() {
        val j = HashMap<Int, Vec3>()
        j[MalletRig.WRIST] = Vec3(0f, 0f, 0f)
        j[MalletRig.THUMB_TIP] = Vec3(0f, 0f, -0.1f)
        j[MalletRig.INDEX_TIP] = Vec3(0f, 0.01f, -0.1f)
        val m = MalletRig.held { j[it] }!!
        assertEquals(-1f, m.dir.z, 0.01f)
        assertEquals(-0.1f - MalletRig.HAND_REACH, m.head.z, 0.005f)
    }

    @Test fun contactNearTheSurfaceOnly() {
        val top = FishGeo.strikePoint(t, Zone.CENTER)
        assertTrue(Contact.touching(t, top + Vec3(0f, StrikeDetector.FINGER_R + 0.003f, 0f), StrikeDetector.FINGER_R) != null)
        assertNull(Contact.touching(t, top + Vec3(0f, 0.03f, 0f), StrikeDetector.FINGER_R))
        assertNull(Contact.touching(t, Vec3(0.3f, 0.01f, 0f), StrikeDetector.FINGER_R))
    }

    @Test fun bounceSquashesAndSettles() {
        assertTrue(Bounce.strike(0, 1f) < 0.97f)
        assertEquals(1f, Bounce.strike(Bounce.STRIKE_MS, 1f), 1e-6f)
        assertTrue(Bounce.flick(60) < 1f)
        assertEquals(1f, Bounce.flick(200), 1e-6f)
    }

    @Test fun everyTenthOfACombo() {
        val tally = Tally(0, 0, "2026-11-22")
        val bigs = (1..20).map { tally.hit(it * 250L, "2026-11-22", allowBig = true) }
        assertEquals(listOf(10, 20), bigs.withIndex().filter { it.value }.map { it.index + 1 })
        assertEquals(20, tally.today)
        assertEquals(20, tally.total)
    }

    @Test fun aGapOverTwoSecondsRestartsTheCombo() {
        val tally = Tally(0, 0, "d")
        repeat(9) { tally.hit(it * 100L, "d", true) }
        assertFalse(tally.hit(5000L, "d", true))
        assertEquals(1, tally.combo)
    }

    @Test fun noBigWordsDuringABeatRun() {
        val tally = Tally(0, 0, "d")
        assertTrue((1..10).none { tally.hit(it * 100L, "d", allowBig = false) })
    }

    @Test fun newDayStartsTodayAtZeroAndKeepsTheTotal() {
        val tally = Tally(128, 3420, "2026-11-21")
        tally.hit(0L, "2026-11-22", true)
        assertEquals(1, tally.today)
        assertEquals(3421, tally.total)
        tally.clearToday()
        assertEquals(0, tally.today)
        assertEquals(3421, tally.total)
    }

    @Test fun debugComboNineMakesTheNextBig() {
        val tally = Tally(0, 0, "d")
        tally.setCombo(9, 1000L)
        assertTrue(tally.hit(1500L, "d", true))
    }
}
