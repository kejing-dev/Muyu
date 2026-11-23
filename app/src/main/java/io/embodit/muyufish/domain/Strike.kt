package io.embodit.muyufish.domain


/** One strike: which zone, how hard (0.3–1), which input ("pad", "mallet", "hand", "tap", "lamp", "debug"), where (fish frame). */
data class Strike(val zone: Zone, val velocity: Float, val source: String, val point: Vec3)

/**
 * Physical strikes (user 2026-11-22「木鱼按古筝做」; profile「虚拟乐器要宽容」: through the surface, per-hand debounce,
 * speed → velocity, lenient). Every striking tip — a controller's mallet head, the hand-held mallet's head, a bare
 * fingertip — is a sphere of radius r; the fish body is the fitted ellipsoid ([FishGeo.surfaceDistance]). A strike is
 * the sphere **passing into** the surface, never just coming near it:
 *  - arm: the sphere is >= [ARM] (8 mm) clear of the surface, above the cushion, on [ARM_SAMPLES] samples in a row
 *    (one noisy sample never arms it);
 *  - fire: from armed it reaches the surface (gap <= 0) moving inward at >= [MIN_SPEED] (measured over >= 50 ms);
 *  - then that tip is disarmed until it is >= 8 mm clear again: one pass sounds once, and a tip resting on the
 *    surface (a few mm of tracking jitter) never sounds.
 * Debounce is per hand / per controller ([group], at most once per [GROUP_MS]): four fingertips of one slap sound once,
 * the two hands are independent. Velocity = inward speed, 0.15–1.5 m/s → 0.3–1. Positions in the fish frame; the
 * caller feeds new tracking samples with their time. Pure.
 */
class StrikeDetector(timbre: Timbre) {
    var timbre: Timbre = timbre
        set(value) {
            field = value
            reset()
        }

    private class Tip {
        var armed = false
        var clear = 0
        var lastMs = 0L
        var seen = false
        val hist = ArrayDeque<Pair<Vec3, Long>>()
    }

    private val tips = HashMap<String, Tip>()
    private val lastFire = HashMap<String, Long>()

    fun reset() {
        tips.clear()
        lastFire.clear()
    }

    /** Forget a tip (lost by tracking): its next sample starts unarmed, no strike from a stale point. */
    fun drop(id: String) {
        tips.remove(id)
    }

    /** Gap (m) between a tip sphere of radius [r] at [p] and the body: < 0 = into it. */
    fun gap(p: Vec3, r: Float): Float = FishGeo.surfaceDistance(timbre, p) - r

    /**
     * One sample of tip [id] (hand / controller [group]) at [p] (fish frame) with sphere radius [r]. Returns the strike
     * when this sample passes into the surface.
     */
    fun step(id: String, group: String, p: Vec3, r: Float, nowMs: Long, source: String): Strike? {
        val t = tips.getOrPut(id) { Tip() }
        if (t.seen && nowMs <= t.lastMs) return null // not a new sample
        val fresh = !t.seen || nowMs - t.lastMs > STALE_MS
        t.seen = true
        t.lastMs = nowMs
        if (fresh) {
            t.hist.clear()
            t.armed = false
            t.clear = 0
        }
        while (t.hist.isNotEmpty() && nowMs - t.hist.first().second > STALE_MS) t.hist.removeFirst()
        val g = gap(p, r)
        val above = p.y > FishGeo.cushionTop(timbre) + 0.004f
        var out: Strike? = null
        t.clear = if (g >= ARM && above) t.clear + 1 else 0
        if (!t.armed) {
            if (t.clear >= ARM_SAMPLES) t.armed = true
        } else if (g <= 0f && above) {
            t.armed = false
            val (base, baseMs) = t.hist.lastOrNull { nowMs - it.second >= SPEED_SPAN_MS } ?: t.hist.firstOrNull() ?: (p to nowMs)
            val dtS = (nowMs - baseMs).coerceAtLeast(1) / 1000f
            // inward speed: how fast the gap closed (sphere radius cancels out)
            val speed = (FishGeo.surfaceDistance(timbre, base) - FishGeo.surfaceDistance(timbre, p)) / dtS
            val last = lastFire[group] ?: Long.MIN_VALUE / 2
            if (speed >= MIN_SPEED && nowMs - last >= GROUP_MS) {
                lastFire[group] = nowMs
                val (at, _) = FishGeo.surfacePoint(timbre, p)
                out = Strike(FishGeo.zoneOf(timbre, at.x), velocity(speed), source, at)
            }
        }
        t.hist.addLast(p to nowMs)
        if (t.hist.size > 16) t.hist.removeFirst()
        return out
    }

    companion object {
        const val ARM = 0.008f
        const val ARM_SAMPLES = 2
        const val MIN_SPEED = 0.15f
        const val GROUP_MS = 80L
        const val STALE_MS = 250L
        const val SPEED_SPAN_MS = 50L
        const val FINGER_R = 0.008f

        fun velocity(speed: Float): Float = (0.3f + (speed - MIN_SPEED) / (1.5f - MIN_SPEED) * 0.7f).coerceIn(0.3f, 1f)
    }
}

/** A mallet in one frame, Stage space: its head centre and the direction from the handle end to the head. */
data class MalletPose(val head: Vec3, val dir: Vec3)

/**
 * Where the mallets are (pure). Joint indices follow the SDK's `HandJoint.Index` order (PALM 0, WRIST 1, thumb 2–5,
 * index 6–10, middle 11–15, ring 16–20, little 21–25).
 */
object MalletRig {
    const val WRIST = 1
    const val THUMB_TIP = 5
    const val INDEX_TIP = 10
    const val MIDDLE_PROXIMAL = 12

    /** A controller carries a mallet on its front end: head centre this far ahead of the controller pose (D53 拿工具). */
    const val PAD_REACH = 0.20f

    /** A hand-held mallet is gripped 3 cm from the handle end: the head centre this far from the pinch. */
    const val HAND_REACH = FishGeo.MALLET_LEN - FishGeo.HEAD_LEN / 2 - 0.03f

    const val PINCH_M = 0.025f

    /** A pinch within this of the mallet's handle takes it; within this of its rest spot puts it back. */
    const val GRAB_M = 0.05f

    fun pad(origin: Vec3, dir: Vec3): MalletPose {
        val d = dir.normalized()
        return MalletPose(origin + d * PAD_REACH, d)
    }

    fun pinching(j: (Int) -> Vec3?): Boolean {
        val t = j(THUMB_TIP) ?: return false
        val i = j(INDEX_TIP) ?: return false
        return t.distanceTo(i) < PINCH_M
    }

    fun pinchPoint(j: (Int) -> Vec3?): Vec3? {
        val t = j(THUMB_TIP) ?: return null
        val i = j(INDEX_TIP) ?: return null
        return (t + i) * 0.5f
    }

    /** The mallet in a hand: from the pinch, pointing from the wrist through the pinch (the forearm's line, tilted by the wrist). */
    fun held(j: (Int) -> Vec3?): MalletPose? {
        val p = pinchPoint(j) ?: return null
        val w = j(WRIST) ?: j(MIDDLE_PROXIMAL) ?: return null
        val d = p - w
        if (d.length < 0.02f) return null
        val dir = d.normalized()
        return MalletPose(p + dir * HAND_REACH, dir)
    }

    /** Distance from [p] (fish frame) to a mallet lying from its head along [dir] (the handle segment). */
    fun distToHandle(p: Vec3, head: Vec3, dir: Vec3): Float {
        val a = head
        val b = head - dir * (FishGeo.MALLET_LEN - FishGeo.HEAD_LEN / 2)
        val ab = b - a
        val k = ((p - a).dot(ab) / ab.dot(ab)).coerceIn(0f, 1f)
        return p.distanceTo(a + ab * k)
    }
}

/** Where the tray's mallet is (design stateModifiers.MALLET, Full Space): on the tray, floating over the fish (tap strikes), or in a hand. */
enum class MalletAt { REST, FLOAT, RIGHT, LEFT }

/**
 * The tray mallet's state machine (D53「按一下拿起、再按一下放回」): a pinch that starts near the mallet's handle
 * (on the tray or floating) takes it into that hand; it stays there (the pinch can open) until a pinch starts near the
 * rest spot again. A tap on the fish takes a resting mallet to FLOAT (design T5). Start and back-from-background =
 * REST. Positions in the fish frame. Pure.
 */
class HeldMallet {
    var at: MalletAt = MalletAt.REST
        private set
    private val wasPinching = BooleanArray(2)

    fun inHand(right: Boolean): Boolean = at == (if (right) MalletAt.RIGHT else MalletAt.LEFT)

    fun reset() {
        at = MalletAt.REST
        wasPinching.fill(false)
    }

    /** A tap strike: a resting mallet comes up to float (a hand-held one stays in the hand). */
    fun tapped() {
        if (at == MalletAt.REST) at = MalletAt.FLOAT
    }

    /** Debug `mallet up` / [开始] (T14). */
    fun lift() {
        if (at == MalletAt.REST) at = MalletAt.FLOAT
    }

    /**
     * One hand sample: [pinch] point (fish frame) when pinching, else null; [timbre] for the floating spot. Returns
     * "take:R|L", "put:R|L" or null.
     */
    fun step(right: Boolean, pinch: Vec3?, timbre: Timbre): String? {
        val h = if (right) 0 else 1
        val starting = pinch != null && !wasPinching[h]
        wasPinching[h] = pinch != null
        if (!starting || pinch == null) return null
        val side = if (right) "R" else "L"
        if (inHand(right)) {
            if (pinch.distanceTo(restGrip()) < MalletRig.GRAB_M) {
                at = MalletAt.REST
                return "put:$side"
            }
            return null
        }
        if (at == MalletAt.RIGHT || at == MalletAt.LEFT) return null // the other hand has it
        val (head, dir) = when (at) {
            MalletAt.REST -> FishGeo.restHead() to FishGeo.REST_DIR
            else -> FishGeo.floatHead(timbre) to FishGeo.FLOAT_POINT
        }
        if (MalletRig.distToHandle(pinch, head, dir) >= MalletRig.GRAB_M) return null
        at = if (right) MalletAt.RIGHT else MalletAt.LEFT
        return "take:$side"
    }

    companion object {
        /** The rest spot's grip point (the handle's middle on the tray). */
        fun restGrip(): Vec3 = FishGeo.restHead() - FishGeo.REST_DIR * (FishGeo.MALLET_LEN / 2)
    }
}

/**
 * Contact feedback (user 2026-11-22「槌头 / 指尖碰到木鱼那一刻有接触反馈」): a tip within [NEAR_M] of the surface (or
 * into it, up to 1.5 cm) touches; the scene puts a glow spot at the surface point and gives the fish a small flick the
 * moment a touch begins. Touching never sounds (the detector does that). Pure.
 */
object Contact {
    const val NEAR_M = 0.006f
    const val DEEP_M = 0.015f

    fun touching(t: Timbre, p: Vec3, r: Float): Vec3? {
        if (p.y < FishGeo.cushionTop(t) + 0.004f) return null
        val g = FishGeo.surfaceDistance(t, p) - r
        if (g > NEAR_M || g < -DEEP_M) return null
        return FishGeo.surfacePoint(t, p).first
    }
}

/** The fish's answer to a strike (design T1: squash to 0.96, 180 ms damped spring back) and to a touch (a 1 % flick). */
object Bounce {
    const val STRIKE_MS = 180L
    const val FLICK_MS = 120L

    /** Vertical scale [ms] after a strike of [velocity] (0.3–1), 1 = rest. */
    fun strike(ms: Long, velocity: Float): Float {
        if (ms < 0 || ms >= STRIKE_MS) return 1f
        val k = ms / STRIKE_MS.toFloat()
        val depth = 0.02f + 0.02f * velocity.coerceIn(0f, 1f)
        return 1f - depth * kotlin.math.cos(k * 1.5f * Math.PI.toFloat()) * (1f - k)
    }

    fun flick(ms: Long): Float {
        if (ms < 0 || ms >= FLICK_MS) return 1f
        val k = ms / FLICK_MS.toFloat()
        return 1f - 0.01f * kotlin.math.sin(k * Math.PI.toFloat())
    }
}

/**
 * A stand-in hand (debug `swing … hand`, `rest`, tests): 26 joints in `HandJoint.Index` order for a flat hand, palm
 * down, fingers along [forward], the index fingertip at [indexTip]. Pure.
 */
object StandInHand {
    fun joints(indexTip: Vec3, forward: Vec3, right: Boolean): List<Vec3> {
        val f = forward.normalized()
        var side = f.cross(Vec3.UP)
        if (side.length < 1e-4f) side = Vec3.RIGHT
        side = side.normalized() * (if (right) -1f else 1f)
        val wrist = indexTip - f * 0.17f + side * 0.02f
        val out = ArrayList<Vec3>(26)
        out += wrist + f * 0.05f // palm
        out += wrist
        // thumb 2..5: out to the side, ending 4 cm from the index tip (open hand)
        for (k in 1..4) out += wrist + f * (0.03f * k) + side * (0.03f + 0.012f * k)
        // fingers: index, middle, ring, little (metacarpal, proximal, intermediate, distal, tip)
        for (fi in 0 until 4) {
            val off = side * (-0.02f * fi)
            val tip = indexTip + off - f * (0.006f * fi)
            for (k in 0 until 5) out += wrist.lerp(tip, (k + 1) / 5f) + off * (1f - (k + 1) / 5f)
        }
        return out
    }
}
