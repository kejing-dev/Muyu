package io.embodit.muyufish.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.hypot

/** Fish geometry, mallet clearances, 3D target sizes, placing (D10 / D14 / D17 / D50 / D54). */
class GeometryTest {
    /** The default eye in the fish frame: placed [Placing.AHEAD] ahead and [Placing.BELOW_EYE] below the eyes, slot toward the user. */
    private val eye = Vec3(0f, Placing.BELOW_EYE, Placing.AHEAD)

    private fun deg(sizeM: Float, at: Vec3): Float = Math.toDegrees(2.0 * atan(sizeM / 2.0 / eye.distanceTo(at))).toFloat()

    @Test fun strikePointsLieOnTheBodyInTheirZone() {
        for (t in Timbre.entries) for (z in Zone.entries) {
            val p = FishGeo.strikePoint(t, z)
            assertEquals("$t $z", 0f, FishGeo.surfaceDistance(t, p), 0.0005f)
            assertEquals(z, FishGeo.zoneOf(t, p.x))
            assertTrue("$t $z above the cushion", p.y > FishGeo.cushionTop(t))
        }
    }

    @Test fun surfaceDistanceSignsAndScale() {
        val t = Timbre.MID
        assertTrue(FishGeo.surfaceDistance(t, FishGeo.bodyCenter(t)) < 0f)
        assertEquals(0.01f, FishGeo.surfaceDistance(t, Vec3(0f, FishGeo.domeTop(t) + 0.01f, 0f)), 0.0005f)
        // the dome top is 0.60 W above the cushion (mesh fit), the large fish 1.267 × the middle one
        assertEquals(FishGeo.cushionTop(t) + 0.09f, FishGeo.domeTop(t), 1e-4f)
        assertEquals(0.19f, FishGeo.width(Timbre.LARGE), 0.001f)
    }

    @Test fun malletHandleClearsTheFishAtEveryStrike() {
        // design strikePose: handle >= 5 mm from the body for 3 fish × 3 zones; head touching
        for (t in Timbre.entries) for (z in Zone.entries) {
            val m = FishGeo.strikePoseOf(t, z)
            val headGap = FishGeo.surfaceDistance(t, m.head) - FishGeo.HEAD_R
            assertTrue("$t $z head gap $headGap", headGap in -0.002f..0.01f)
            var minGap = Float.MAX_VALUE
            for (k in 0..40) {
                val along = FishGeo.HEAD_LEN / 2 + (FishGeo.MALLET_LEN - FishGeo.HEAD_LEN) * k / 40f
                val p = m.head - m.dir * along
                minGap = minOf(minGap, FishGeo.surfaceDistance(t, p) - FishGeo.HANDLE_R)
            }
            assertTrue("$t $z handle gap ${minGap * 1000} mm", minGap >= 0.005f)
        }
    }

    @Test fun floatingMalletIsAboveAndClear() {
        for (t in Timbre.entries) {
            val f = FishGeo.floatPoseOf(t)
            assertTrue(FishGeo.surfaceDistance(t, f.head) - FishGeo.HEAD_R > 0.02f)
            assertTrue(f.head.y > FishGeo.domeTop(t))
        }
    }

    @Test fun zonesCoverTheBodyAndSplitInThirds() {
        val t = Timbre.MID
        val (cl, sl) = FishGeo.zoneBox(t, Zone.LEFT)
        val (cc, sc) = FishGeo.zoneBox(t, Zone.CENTER)
        val (cr, sr) = FishGeo.zoneBox(t, Zone.RIGHT)
        assertEquals(-FishGeo.semiA(t), cl.x - sl.x / 2, 1e-5f)
        assertEquals(cl.x + sl.x / 2, cc.x - sc.x / 2, 1e-5f)
        assertEquals(cc.x + sc.x / 2, cr.x - sr.x / 2, 1e-5f)
        assertEquals(FishGeo.semiA(t), cr.x + sr.x / 2, 1e-5f)
    }

    /** profile D50 / brief: 3D hot spots >= 3° from the seat, gaps >= 2° (zones share edges by design, deviations D17). */
    @Test fun targetsAreBigEnoughFromTheSeat() {
        for (t in Timbre.entries) {
            for (z in Zone.entries) {
                val (c, size) = FishGeo.zoneBox(t, z)
                val w = minOf(size.x, size.y)
                assertTrue("$t zone $z ${deg(w, c)}°", deg(w, c) >= 3f)
            }
        }
        val mallet = FishGeo.restHead() - FishGeo.REST_DIR * (FishGeo.MALLET_LEN / 2)
        assertTrue(deg(0.04f, mallet) >= 3f)
        assertTrue(deg(0.05f, FishGeo.LAMP) >= 3f)
        assertTrue(deg(0.04f, FishGeo.TAG) >= 3f)
        // mallet ↔ the large fish's right zone: >= 2° apart
        val largeRight = FishGeo.semiA(Timbre.LARGE)
        val gap = FishGeo.MALLET_REST_X - 0.02f - largeRight
        assertTrue("mallet gap ${gap * 1000} mm", deg(gap, mallet) >= 2f)
        // lamp ↔ the large fish: >= 2°
        val lampGap = -FishGeo.LAMP.x - FishGeo.LAMP_R - largeRight
        assertTrue(deg(lampGap, FishGeo.LAMP) >= 2f)
    }

    @Test fun floatingTextStartsAboveTheModel() {
        for (t in Timbre.entries) assertTrue(FishGeo.modelTop(t) + 0.04f > FishGeo.domeTop(t) + 0.05f)
    }

    /** D10: four directions — the slot side faces the user within 10°, upright (yaw only). */
    @Test fun fourDirectionPlacing() {
        val spot = Vec3(1f, 0.8f, -2f)
        for (deg in listOf(0f, 90f, 180f, 270f)) {
            val r = Math.toRadians(deg.toDouble())
            val head = spot + Vec3((0.5 * kotlin.math.sin(r)).toFloat(), 0.4f, (0.5 * kotlin.math.cos(r)).toFloat())
            val p = Placing.poseAt(spot, head)
            val front = p.dirToWorld(Vec3(0f, 0f, 1f))
            val to = Vec3(head.x - spot.x, 0f, head.z - spot.z).normalized()
            val ang = Math.toDegrees(kotlin.math.acos(front.dot(to).coerceIn(-1f, 1f).toDouble()))
            assertTrue("$deg° → $ang", ang < 10.0)
            assertEquals(0f, p.dirToWorld(Vec3.UP).cross(Vec3.UP).length, 1e-5f)
        }
    }

    /** D54 / D9: the default spot follows the head height (seated 1.2 m, standing 1.6 m), in reach, low and near (D41 window clearance). */
    @Test fun defaultSpotSeatedAndStanding() {
        for (eyeY in listOf(1.2f, 1.6f)) for (yawDeg in listOf(0f, 30f, -30f, 180f)) {
            for (pitchDeg in listOf(-30f, 0f, 30f)) {
                val q = Quat4.axisAngle(Vec3.UP, Math.toRadians(yawDeg.toDouble()).toFloat()) * Quat4.axisAngle(Vec3.RIGHT, Math.toRadians(pitchDeg.toDouble()).toFloat())
                val head = HeadPose(Vec3(0.3f, eyeY, -0.2f), q)
                val p = Placing.onePress(head, null)
                val flat = hypot(p.origin.x - head.position.x, p.origin.z - head.position.z)
                val below = Math.toDegrees(atan2((eyeY - p.origin.y).toDouble(), flat.toDouble()))
                assertEquals(Placing.AHEAD, flat, 0.001f)
                assertTrue("below $below", below in 40.0..46.0)
                // D41: the fish's top (the handle, large fish too) >= 10° under the window's lower edge
                val topBelow = Math.toDegrees(atan2((eyeY - p.origin.y - FishGeo.modelTop(Timbre.LARGE)).toDouble(), (flat - FishGeo.semiA(Timbre.LARGE)).toDouble()))
                assertTrue("top $topBelow", topBelow >= Placing.WINDOW_BOTTOM_DEG + 10.0)
                assertTrue(Placing.offAxisDeg(head, p.origin) < 1f)
                // the user's own head stays clear of the fish (D14): the tray top is 0.40 m under the eyes
                assertTrue(eyeY - p.origin.y >= Placing.MIN_BELOW_EYE)
            }
        }
    }

    @Test fun rayHitPlacesThereAndFarHitFallsBackAhead() {
        val head = HeadPose(Vec3(0f, 1.5f, 0f), Quat4.IDENTITY)
        val hit = Placing.hit(Vec3(0.2f, 1.3f, -0.1f), Vec3(0f, -0.4f, -1f).normalized(), 1.5f)!!
        assertEquals(1.5f - Placing.BELOW_EYE, hit.y, 1e-4f)
        val p = Placing.onePress(head, hit)
        assertEquals(hit.x, p.origin.x, 1e-4f)
        val far = Placing.onePress(head, Vec3(0f, 1.1f, -3f))
        assertEquals(-Placing.AHEAD, far.origin.z, 1e-4f)
        assertEquals(null, Placing.hit(Vec3.ZERO, Vec3(0f, 0.2f, -1f).normalized(), 1.5f))
    }

    @Test fun restoreOnlyNearAndInFront() {
        val head = HeadPose(Vec3(0f, 1.5f, 0f), Quat4.IDENTITY)
        assertTrue(Placing.restorable(head, FishPose(Vec3(0f, 1.1f, -0.5f), 0f)))
        assertTrue(!Placing.restorable(head, FishPose(Vec3(0f, 1.1f, 0.6f), 0f)))
        assertTrue(!Placing.restorable(head, FishPose(Vec3(0f, 1.1f, -3f), 0f)))
    }

    @Test fun grabZoneIsTheTrayNotTheFishNorTheMallet() {
        val t = Timbre.LARGE
        assertTrue(GrabZone.startsDrag(t, Vec3(-0.18f, 0f, -0.1f), malletResting = true))
        assertTrue(!GrabZone.startsDrag(t, Vec3(0f, 0.01f, 0f), malletResting = true))
        assertTrue(!GrabZone.startsDrag(t, HeldMallet.restGrip(), malletResting = true))
        val onTrayByTheRest = Vec3(FishGeo.MALLET_REST_X, 0.01f, 0f)
        assertTrue(!GrabZone.startsDrag(t, onTrayByTheRest, malletResting = true))
        assertTrue(GrabZone.startsDrag(t, onTrayByTheRest, malletResting = false))
        assertTrue(!GrabZone.startsDrag(t, Vec3(-0.18f, 0.1f, -0.1f), malletResting = true))
    }

    /** v0.1.1 / v0.1.2: floating words stay under the window's lower edge (all fish, largest item) and above the strike spot. */
    @Test fun floatingWordsStayUnderTheWindowEdge() {
        for (t in Timbre.entries) {
            val top = FishGeo.domeTop(t) + FloatLayout.ABOVE_DOME
            val word = top + FloatLayout.RISE + FloatLayout.W * FloatLayout.MAX_WORD_SCALE / FloatLayout.ASPECT
            val steady = top + FloatLayout.W * FloatLayout.GRAND_SCALE / FloatLayout.ASPECT
            for (y in listOf(word, steady)) {
                val deg = Math.toDegrees(atan2((eye.y - y).toDouble(), (eye.z - FloatLayout.BACK).toDouble()))
                assertTrue("$t top edge ${"%.2f".format(deg)}° under the eyes", deg >= Placing.WINDOW_BOTTOM_DEG + 0.2)
            }
            val bottomDeg = Math.toDegrees(atan2((eye.y - top).toDouble(), (eye.z - FloatLayout.BACK).toDouble()))
            val spot = FishGeo.strikePoint(t, Zone.CENTER)
            val spotDeg = Math.toDegrees(atan2((eye.y - spot.y).toDouble(), (eye.z - spot.z).toDouble()))
            assertTrue("$t word bottom $bottomDeg° vs spot $spotDeg°", bottomDeg < spotDeg)
        }
    }

    /**
     * v0.1.2 (QA #2 q2-2「连敲 ×5」hid behind the mallet head): from the seat, no sight line to any point of a floating
     * item (both lanes, widest item, start and end of its rise) passes within the mallet head's radius of the mallet —
     * floating, or at any of the three strike poses — for every fish.
     */
    @Test fun theMalletNeverHidesAFloatingWord() {
        fun distToSegment(p: Vec3, a: Vec3, b: Vec3): Float {
            val ab = b - a
            val k = ((p - a).dot(ab) / ab.dot(ab)).coerceIn(0f, 1f)
            return p.distanceTo(a + ab * k)
        }
        for (t in Timbre.entries) {
            val poses = listOf(FishGeo.floatPoseOf(t)) + Zone.entries.map { FishGeo.strikePoseOf(t, it) }
            val top = FishGeo.domeTop(t) + FloatLayout.ABOVE_DOME
            for (lane in 0..1) {
                val scale = if (lane == 0) FloatLayout.GRAND_SCALE else FloatLayout.TAG_SCALE
                val hw = FloatLayout.halfWidth(scale)
                val h = FloatLayout.W * scale / FloatLayout.ASPECT
                for (fx in listOf(-1f, -0.5f, 0f, 0.5f, 1f)) for (fy in listOf(0f, 0.5f, 1f)) for (rise in listOf(0f, FloatLayout.RISE)) {
                    val p = Vec3(FloatLayout.x(lane) + fx * hw, top + rise + fy * h, FloatLayout.BACK)
                    for (m in poses) {
                        // the head is a 5 cm cylinder along the mallet: sample its axis
                        for (s in listOf(-0.5f, 0f, 0.5f)) {
                            val c = m.head + m.dir * (s * FishGeo.HEAD_LEN)
                            // distance from the head's axis point to the sight line eye → p
                            val d = distToSegment(c, eye, p)
                            assertTrue("$t lane $lane point (${fx}, ${fy}) hidden by the mallet head (${d * 1000} mm)", d > FishGeo.HEAD_R)
                        }
                    }
                }
            }
        }
    }
}
