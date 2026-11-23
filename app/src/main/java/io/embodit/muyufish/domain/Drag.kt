package io.embodit.muyufish.domain

/**
 * The placed tray can be grabbed by its base (底座) at any time and dragged with any input (user 2026-11-22「放好后抓
 * 底座 / 把手能随时拖动，手柄扳机、捏合、眼手三种都行，松手更新 anchor」, same rules as the zither app v0.1.4). Pure.
 *
 * How each input drives it (position = start pose + displacement × gain, never the head pose — profile D1 反思):
 *  - [GrabBy.PAD]: controller ray + trigger on the tray; the point is where the ray meets the tray-top plane (gain 1).
 *  - [GrabBy.HAND]: a direct pinch on the tray held 0.3 s; the point is the pinch (thumb–index midpoint), gain 1.
 *  - [GrabBy.EYE_HAND] / [GrabBy.HAND_RAY]: the system picks the tray (gaze or hand ray + pinch); the point is the
 *    tracked pinch, scaled by [GrabDrag.eyeHandGain]. Turning the head changes nothing. When the hand is lost
 *    mid-drag ([GrabDrag.move] with null) the tray freezes — never a head-driven fallback — and resumes from wherever
 *    the pinch is when tracking returns, without a jump.
 * Release keeps the tray where it is and hands the final pose to `save` (which re-anchors it).
 */
enum class GrabBy(val id: String) { PAD("pad"), HAND("pinch"), EYE_HAND("eye-hand"), HAND_RAY("hand-ray") }

/**
 * Where a direct pinch / the controller ray starts a drag: on the tray (its top ± 3 cm), not on the cushion under the
 * fish and not on the resting mallet (a pinch there takes the mallet). The eye-hand / hand-ray drag starts from the
 * tray's own collider (the system picks it).
 */
object GrabZone {
    const val MARGIN = 0.02f
    const val Y_BAND = 0.03f

    fun startsDrag(t: Timbre, local: Vec3, malletResting: Boolean): Boolean {
        if (kotlin.math.abs(local.x) > FishGeo.TRAY_W / 2 + MARGIN || kotlin.math.abs(local.z) > FishGeo.TRAY_D / 2 + MARGIN) return false
        if (local.y < -FishGeo.TRAY_T - MARGIN || local.y > Y_BAND) return false
        if (kotlin.math.hypot(local.x, local.z) < FishGeo.CUSHION_R * t.scale + 0.01f) return false
        if (malletResting && MalletRig.distToHandle(local, FishGeo.restHead(), FishGeo.REST_DIR) < MalletRig.GRAB_M) return false
        return true
    }

    /** The tray's centre (the gain is measured to it). */
    val CENTER = Vec3(0f, 0f, 0f)
}

class GrabDrag {
    class Session(
        val startPose: FishPose,
        val startPoint: Vec3,
        val by: GrabBy,
        val right: Boolean,
        /** Eye height at the press: the height clamp never follows the head afterwards. */
        val eyeY: Float,
        val gain: Float,
    ) {
        /** The input point that maps to "no displacement"; moved when the drag resumes after the hand was lost. */
        var startPointNow: Vec3 = startPoint
        /** The hand was lost: frozen until it comes back. */
        var lost = false
        val fx = OneEuro(1.2f, 3f)
        val fy = OneEuro(1.2f, 3f)
        val fz = OneEuro(1.2f, 3f)
        var pose: FishPose = startPose
    }

    var session: Session? = null
        private set

    val active: Boolean
        get() = session != null

    /** Starts a drag unless one is already running (one input owns it). */
    fun begin(pose: FishPose, point: Vec3, by: GrabBy, right: Boolean, eyeY: Float, gain: Float = 1f): Boolean {
        if (session != null) return false
        session = Session(pose, point, by, right, eyeY, gain.coerceIn(1f, MAX_GAIN))
        return true
    }

    /**
     * One sample of the input's point while held: the instrument follows (smoothed), height kept between 0.25 and 1.20 m
     * under the eye. [point] null = the input is lost this frame: the instrument stays exactly where it is; the next
     * point resumes from there (rebased, so it does not jump to where the hand reappeared).
     */
    fun move(point: Vec3?, nowMs: Long): FishPose? {
        val s = session ?: return null
        if (point == null) {
            s.lost = true
            return s.pose
        }
        if (s.lost) {
            s.startPointNow = point - (s.pose.origin - s.startPose.origin) * (1f / s.gain)
            s.lost = false
        }
        val raw = (point - s.startPointNow) * s.gain
        val d = Vec3(s.fx.filter(raw.x, nowMs), s.fy.filter(raw.y, nowMs), s.fz.filter(raw.z, nowMs))
        val o = s.startPose.origin + d
        val y = o.y.coerceIn(s.eyeY - Placing.MAX_BELOW_EYE, s.eyeY - Placing.MIN_BELOW_EYE)
        s.pose = s.startPose.copy(origin = Vec3(o.x, y, o.z))
        return s.pose
    }

    /** Released: the instrument stays where it is; [save] gets the final pose (the scene re-anchors it). */
    fun end(save: (FishPose) -> Unit): FishPose? {
        val s = session ?: return null
        session = null
        save(s.pose)
        return s.pose
    }

    /** Lost (input gone, app paused): back to where the drag started, nothing saved. */
    fun cancel(): FishPose? {
        val s = session ?: return null
        session = null
        return s.startPose
    }

    companion object {
        const val MAX_GAIN = 6f

        /** Distance gain for a remote grab: how much farther the handle is from the eye than the pinching hand (1–6). */
        fun eyeHandGain(eye: Vec3, grab: Vec3, hand: Vec3): Float {
            val dh = eye.distanceTo(hand)
            if (dh < 0.05f) return 1f
            return (eye.distanceTo(grab) / dh).coerceIn(1f, MAX_GAIN)
        }
    }
}

/** A direct pinch / the controller trigger on the tray has to be held this long to start a drag (a tap never moves it). */
class MoveGate {
    private var sinceMs = -1L

    fun step(inside: Boolean, held: Boolean, allowed: Boolean, nowMs: Long): Boolean {
        if (!allowed || !inside || !held) {
            sinceMs = -1L
            return false
        }
        if (sinceMs < 0) sinceMs = nowMs
        return nowMs - sinceMs >= HOLD_MS
    }

    fun reset() {
        sinceMs = -1L
    }

    companion object {
        const val HOLD_MS = 300L
    }
}
