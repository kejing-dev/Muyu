package io.embodit.muyufish.domain

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * The three fish (design `timbres`): sound and size are one thing — switching the timbre swaps the cushion + fish
 * group for a smaller or bigger one. The mallet, tray, lamp and tag never scale.
 */
enum class Timbre(val id: String, val scale: Float, val widthCm: Int) {
    SMALL("small", 0.8f, 12),
    MID("mid", 1.0f, 15),
    LARGE("large", 1.267f, 19);

    companion object {
        fun of(id: String?): Timbre = entries.firstOrNull { it.id == id } ?: MID
    }
}

/** The three strike zones on the fish (design `input.targets`): the middle is bright, the two sides are dull. */
enum class Zone(val id: String) {
    LEFT("left"), CENTER("center"), RIGHT("right");

    companion object {
        fun of(id: String?): Zone? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Where everything sits, in the **fish frame** (design `spatialLayout`, moved into Full Space): origin = the tray's
 * top centre, +X to the user's right, +Y up, +Z toward the user (right-handed, so a plain yaw turns it). Metres. Pure.
 *
 * The fish body is the Tripo GLB (candidate A, task 8d195a0a) calibrated to [FISH_W] × scale wide, standing on the
 * cushion top. Its body (the round box + scaled dome, not the fish-shaped handle on top) is fitted by an ellipsoid
 * measured from the mesh (tools: glbprof.py, ui-audit): centre at 0.25 W above its base, radial semi-axis 0.505 W,
 * vertical 0.35 W — the dome top is 0.60 W above the base, the handle reaches 0.915 W.
 */
object FishGeo {
    // tray (design 0.40 × 0.016 × 0.28, top at y = 0)
    const val TRAY_W = 0.40f
    const val TRAY_D = 0.28f
    const val TRAY_T = 0.016f

    // cushion (s = 1: Ø 0.2025 × 0.03)
    const val CUSHION_R = 0.10125f
    const val CUSHION_H = 0.03f

    // fish body (s = 1)
    const val FISH_W = 0.15f
    const val BODY_CY = 0.25f
    const val BODY_A = 0.505f
    const val BODY_B = 0.35f
    const val DOME_TOP = 0.60f
    const val MODEL_H = 0.915f

    // mallet (design: 0.24 long, head Ø 0.032 × 0.05 dark rubber, handle Ø 0.012 × 0.19 light wood); never scales
    const val MALLET_LEN = 0.24f
    const val HEAD_R = 0.016f
    const val HEAD_LEN = 0.05f
    const val HANDLE_R = 0.006f

    /** The mallet resting on the tray's right: along Z at x = 0.165, head toward the back (design `mallet.rest`). */
    val MALLET_REST_X = 0.165f
    val MALLET_REST_Y = 0.016f

    // lamp, tag
    val LAMP = Vec3(-0.17f, 0f, 0.05f)
    const val LAMP_R = 0.025f
    const val LAMP_H = 0.085f
    val TAG = Vec3(-0.165f, 0f, 0.128f)
    const val TAG_W = 0.06f
    const val TAG_H = 0.028f

    fun cushionTop(t: Timbre): Float = CUSHION_H * t.scale

    fun width(t: Timbre): Float = FISH_W * t.scale

    /** Body ellipsoid centre (fish frame). */
    fun bodyCenter(t: Timbre): Vec3 = Vec3(0f, cushionTop(t) + BODY_CY * width(t), 0f)

    fun semiA(t: Timbre): Float = BODY_A * width(t)

    fun semiB(t: Timbre): Float = BODY_B * width(t)

    fun domeTop(t: Timbre): Float = cushionTop(t) + DOME_TOP * width(t)

    fun modelTop(t: Timbre): Float = cushionTop(t) + MODEL_H * width(t)

    /**
     * Signed distance (approx., metres) from [p] to the body surface: < 0 inside. Measured along the ray from the
     * ellipsoid centre, which is exact on the axes and within a few percent elsewhere — plenty for a strike gate.
     */
    fun surfaceDistance(t: Timbre, p: Vec3): Float {
        val c = bodyCenter(t)
        val d = p - c
        val a = semiA(t)
        val b = semiB(t)
        val k = sqrt((d.x / a) * (d.x / a) + (d.y / b) * (d.y / b) + (d.z / a) * (d.z / a))
        if (k < 1e-6f) return -b
        return d.length * (1f - 1f / k)
    }

    /** The surface point under [p] (along the ray from the centre) and the outward normal there. */
    fun surfacePoint(t: Timbre, p: Vec3): Pair<Vec3, Vec3> {
        val c = bodyCenter(t)
        var d = p - c
        if (d.length < 1e-6f) d = Vec3.UP
        val a = semiA(t)
        val b = semiB(t)
        val k = sqrt((d.x / a) * (d.x / a) + (d.y / b) * (d.y / b) + (d.z / a) * (d.z / a))
        val s = c + d * (1f / k)
        val r = s - c
        val n = Vec3(r.x / (a * a), r.y / (b * b), r.z / (a * a)).normalized()
        return s to n
    }

    /** Height of the body surface above (x, z), or null outside its outline. */
    fun surfaceY(t: Timbre, x: Float, z: Float): Float? {
        val a = semiA(t)
        val q = 1f - (x * x + z * z) / (a * a)
        if (q < 0f) return null
        return bodyCenter(t).y + semiB(t) * sqrt(q)
    }

    /** Which zone a point (fish frame) belongs to: the middle is |x| <= 0.03 × scale (design `input.targets`). */
    fun zoneOf(t: Timbre, x: Float): Zone {
        val half = 0.03f * t.scale
        return when {
            x < -half -> Zone.LEFT
            x > half -> Zone.RIGHT
            else -> Zone.CENTER
        }
    }

    /**
     * Where the floating mallet lands for a tap (design `strikePoints`, adapted to the real mesh): the middle on the
     * dome's front (z = 0.035 s, clear of the handle's stem), the sides at x = ∓0.052 s; y is the real surface.
     */
    fun strikePoint(t: Timbre, z: Zone): Vec3 {
        val s = t.scale
        val x = when (z) { Zone.LEFT -> -0.052f * s; Zone.CENTER -> 0f; Zone.RIGHT -> 0.052f * s }
        val zz = if (z == Zone.CENTER) 0.035f * s else 0.015f * s
        return Vec3(x, surfaceY(t, x, zz) ?: domeTop(t), zz)
    }

    /** A zone's tap collider (design: x thirds, z ±0.07 s, from the cushion to the dome top + 5 mm): centre + size. */
    fun zoneBox(t: Timbre, z: Zone): Pair<Vec3, Vec3> {
        val s = t.scale
        val half = 0.03f * s
        val outer = semiA(t)
        val (x0, x1) = when (z) { Zone.LEFT -> -outer to -half; Zone.CENTER -> -half to half; Zone.RIGHT -> half to outer }
        val y0 = cushionTop(t)
        val y1 = domeTop(t) + 0.005f
        return Vec3((x0 + x1) / 2, (y0 + y1) / 2, 0f) to Vec3(x1 - x0, y1 - y0, 2 * outer)
    }

    /** The resting mallet's head centre and its pointing direction (head toward the back). */
    fun restHead(): Vec3 = Vec3(MALLET_REST_X, MALLET_REST_Y + HEAD_R, -MALLET_LEN / 2 + HEAD_LEN / 2)

    /** Mallet directions point from the handle end toward the head: resting, the head lies toward the back. */
    val REST_DIR = Vec3(0f, 0f, -1f)

    /** The floating ("held for you") mallet's head centre above the middle point and its handle direction (design `mallet.held`). */
    fun floatHead(t: Timbre): Vec3 = strikePoint(t, Zone.CENTER) + Vec3(0.03f, 0.05f, -0.005f)

    /** The floating mallet's handle runs right-front-up from the head (design normalize(0.72, 0.12, 0.68)); it points the other way. */
    val FLOAT_POINT = Vec3(-0.72f, -0.12f, -0.68f).normalized()

    /** Striking the left zone the handle swings to normalize(0.50, 0.30, 0.81) so it clears the fish (design `mallet.strike`). */
    val LEFT_POINT = Vec3(-0.50f, -0.30f, -0.81f).normalized()

    /** The mallet head centre at the strike instant: touching the point from above (design `mallet.strike`). */
    fun strikeHead(t: Timbre, z: Zone): Vec3 = strikePoint(t, z) + Vec3(0f, HEAD_R, 0f)

    /** The floating mallet (head over the middle, handle right-front-up). */
    fun floatPoseOf(t: Timbre): MalletPose = MalletPose(floatHead(t), FLOAT_POINT)

    /** The mallet at the strike instant on zone [z] (the left zone swings the handle further front so it clears the fish). */
    fun strikePoseOf(t: Timbre, z: Zone): MalletPose {
        val dir = if (z == Zone.LEFT) LEFT_POINT else FLOAT_POINT
        return MalletPose(strikeHead(t, z) + dir * -0.009f, dir)
    }
}

/** A world anchor's pose as the app sees it. */
data class AnchorPose(val position: Vec3, val rotation: Quat4)

/**
 * Where the tray stands: [origin] = tray top centre in Stage metres, [yaw] about +Y so that the fish frame's +Z (the
 * slot side, toward the user) points along (sin yaw, 0, cos yaw). Right-handed, no flips.
 */
data class FishPose(val origin: Vec3, val yaw: Float) {
    val rotation: Quat4
        get() = Quat4.axisAngle(Vec3.UP, yaw)

    fun toWorld(local: Vec3): Vec3 = origin + rotation.rotate(local)

    fun toLocal(world: Vec3): Vec3 = rotation.conjugate().rotate(world - origin)

    fun dirToLocal(dir: Vec3): Vec3 = rotation.conjugate().rotate(dir)

    fun dirToWorld(dir: Vec3): Vec3 = rotation.rotate(dir)

    fun moved(delta: Vec3): FishPose = copy(origin = origin + delta)
}

/**
 * Placing (user 2026-11-22「木鱼按古筝做」, zither app v0.1.4 rules): one press puts the tray down at once — at the
 * pointing ray's hit on the default height plane, else straight ahead — slot side toward the user (head position
 * only). Never waits for a desk (gate table-wait). The saved tray comes back only when it is near and in front. Pure.
 */
object Placing {
    /**
     * Default spot: this far ahead of the eyes (flat), tray top this far below the eyes: seated desk height, in reach,
     * and low and near enough that the fish (handle top included) sits >= 10° under the control window's lower edge
     * (D41; emulator shot 2026-11-22: the 680 dp window opens ~0.77 m away, lower edge [WINDOW_BOTTOM_DEG] under the gaze).
     */
    const val AHEAD = 0.45f
    const val BELOW_EYE = 0.42f
    const val MIN_BELOW_EYE = 0.25f
    const val WINDOW_BOTTOM_DEG = 19.3f
    const val MAX_BELOW_EYE = 1.2f
    const val MIN_REACH = 0.25f
    const val MAX_REACH = 1.2f
    const val TURN_DEG = 15f
    const val RESTORE_MAX_M = 2.5f
    const val RESTORE_MAX_DEG = 45f

    /** Yaw that turns the slot side (+Z) toward [head] when the tray centre is at [at]. */
    fun yawFacing(at: Vec3, head: Vec3): Float {
        val dx = head.x - at.x
        val dz = head.z - at.z
        if (hypot(dx, dz) < 1e-3f) return 0f
        return atan2(dx, dz)
    }

    fun poseAt(at: Vec3, head: Vec3, yaw: Float? = null): FishPose = FishPose(at, yaw ?: yawFacing(at, head))

    /** Where a pointing ray lands on the default-height plane (eye − [BELOW_EYE]); null when it never comes down. */
    fun hit(origin: Vec3, dir: Vec3, eyeY: Float): Vec3? {
        if (dir.y > -1e-3f) return null
        val y = eyeY - BELOW_EYE
        val t = (y - origin.y) / dir.y
        if (t <= 0f || t > 4f) return null
        return origin + dir * t
    }

    /** The pose for one press: at [hit] when it is within reach of the head, else [AHEAD] in front; never too high. */
    fun onePress(head: HeadPose, hit: Vec3?): FishPose {
        val eye = head.position
        val usable = hit?.takeIf { hypot(it.x - eye.x, it.z - eye.z) in MIN_REACH..MAX_REACH }
        val at =
            if (usable != null) usable
            else (P2(eye.x, eye.z) + head.level() * AHEAD).at(eye.y - BELOW_EYE)
        val y = at.y.coerceIn(eye.y - MAX_BELOW_EYE, eye.y - MIN_BELOW_EYE)
        return poseAt(Vec3(at.x, y, at.z), eye)
    }

    /** Turn about the tray centre. */
    fun turn(p: FishPose, deg: Float): FishPose = p.copy(yaw = p.yaw + Math.toRadians(deg.toDouble()).toFloat())

    /** Restore only when the saved tray is near and in front (else it is placed again straight ahead, design E3 rule). */
    fun restorable(head: HeadPose, pose: FishPose): Boolean {
        val c = pose.origin
        val d = hypot(c.x - head.position.x, c.z - head.position.z)
        if (d > RESTORE_MAX_M) return false
        val f = head.level()
        val toC = P2(c.x - head.position.x, c.z - head.position.z).normalized()
        val ang = Math.toDegrees(kotlin.math.acos(f.dot(toC).coerceIn(-1f, 1f).toDouble())).toFloat()
        return ang <= RESTORE_MAX_DEG
    }

    /** Horizontal angle (deg) between the head's view and the tray centre. */
    fun offAxisDeg(head: HeadPose, at: Vec3): Float {
        val f = head.level()
        val to = P2(at.x - head.position.x, at.z - head.position.z).normalized()
        return Math.toDegrees(kotlin.math.acos(f.dot(to).coerceIn(-1f, 1f).toDouble())).toFloat()
    }
}
