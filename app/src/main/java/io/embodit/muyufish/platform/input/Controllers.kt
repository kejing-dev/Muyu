package io.embodit.muyufish.platform.input

import android.os.SystemClock
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.controller.ControllerAction
import com.pico.spatial.tracking.controller.ControllerActionData
import com.pico.spatial.tracking.controller.ControllerTrackingProvider
import io.embodit.muyufish.domain.Quat4
import io.embodit.muyufish.domain.Vec3
import io.embodit.muyufish.platform.MuLog
import kotlin.math.abs

/** A pointing ray in Stage metres (unit direction). */
data class Ray(val origin: Vec3, val dir: Vec3)

/** One controller in one frame: its ray, the analog trigger (0…1, N3: SDK 6.1.9 has triggerValue) and the grip. */
data class Pad(val right: Boolean, val ray: Ray?, val trigger: Float, val grip: Boolean)

/**
 * Both PICO controllers (design `input.controller`): each controller's ray (pose from `latestData`, -Z forward), its
 * analog trigger and grip, and the thumbsticks' X (turning while placing). The action listener runs on the data
 * source's thread and only stores values; the frame system reads them. The system draws the controller rays itself
 * in Full Space (D41 correction): this class never draws anything.
 */
class Controllers {
    private var provider: ControllerTrackingProvider? = null
    @Volatile private var trigR = 0f
    @Volatile private var trigL = 0f
    @Volatile private var gripR = false
    @Volatile private var gripL = false
    @Volatile private var stickX = 0f
    @Volatile private var stickAtMs = 0L
    @Volatile private var lastInputMs = 0L
    @Volatile private var debugStick = 0f
    @Volatile private var debugStickUntilMs = 0L

    /** Debug `ray`: a stand-in right controller that wins until [debugUntilMs] (the emulator has no controller pose). */
    @Volatile private var debugRay: Ray? = null
    @Volatile private var debugTrigger = 0f
    @Volatile private var debugUntilMs = 0L

    private fun value(a: ControllerAction): Float {
        val v = runCatching { a.triggerValue }.getOrDefault(0f)
        return if (v > 0.01f) v else if (runCatching { a.triggerPressed }.getOrDefault(false)) 1f else 0f
    }

    private val listener =
        ControllerTrackingProvider.ControllerActionListener { a: ControllerActionData ->
            val r = runCatching { value(a.right) }.getOrDefault(0f)
            val l = runCatching { value(a.left) }.getOrDefault(0f)
            trigR = r
            trigL = l
            gripR = runCatching { a.right.gripPressed }.getOrDefault(false)
            gripL = runCatching { a.left.gripPressed }.getOrDefault(false)
            val l2 = runCatching { a.left.thumbstickValue.x }.getOrDefault(0f)
            val r2 = runCatching { a.right.thumbstickValue.x }.getOrDefault(0f)
            stickX = if (abs(r2) >= abs(l2)) r2 else l2
            val now = SystemClock.elapsedRealtime()
            stickAtMs = now
            if (r > 0.05f || l > 0.05f || abs(stickX) > 0.2f || gripR || gripL) lastInputMs = now
        }

    fun start() {
        if (provider != null) return
        val p = ControllerTrackingProvider()
        runCatching { p.addControllerActionListener(listener) }
        val r = runCatching { p.start() }
        MuLog.i("TRACK controller start=${r.getOrNull() ?: r.exceptionOrNull()} support=${runCatching { p.supportState }.getOrNull()}")
        provider = p
    }

    fun stop() {
        provider?.let { p ->
            runCatching { p.removeControllerActionListener(listener) }
            runCatching { p.stop() }
        }
        provider = null
        trigR = 0f
        trigL = 0f
    }

    private fun supported(): Boolean = provider?.let { runCatching { it.supportState }.getOrNull() } == DataProvider.SupportState.SUPPORTED

    /** Thumbstick X in [-1, 1] (right +); 0 when stale. */
    fun stick(): Float {
        val now = SystemClock.elapsedRealtime()
        if (now < debugStickUntilMs) return debugStick
        return if (now - stickAtMs > 300L) 0f else stickX
    }

    fun debugStick(value: Float, ms: Long) {
        debugStick = value.coerceIn(-1f, 1f)
        debugStickUntilMs = SystemClock.elapsedRealtime() + ms
    }

    /** A controller was used within [ms] (E1 never shows while someone plays with controllers). */
    fun activeWithin(ms: Long): Boolean = SystemClock.elapsedRealtime() - lastInputMs < ms || SystemClock.elapsedRealtime() < debugUntilMs

    /** Both pads this frame (the debug pad replaces the right one). */
    fun pads(): List<Pad> {
        val now = SystemClock.elapsedRealtime()
        val out = ArrayList<Pad>(2)
        if (now < debugUntilMs) out += Pad(true, debugRay, debugTrigger, false)
        val p = provider ?: return out
        if (!supported()) return out
        val data = runCatching { p.latestData }.getOrNull() ?: return out
        fun ray(pose: com.pico.spatial.tracking.controller.ControllerPose?): Ray? {
            pose ?: return null
            val pos = Vec3(pose.position.x, pose.position.y, pose.position.z)
            val q = Quat4(pose.rotation.x, pose.rotation.y, pose.rotation.z, pose.rotation.w)
            if (!pos.isFinite() || pos.length < 1e-3f) return null
            val fwd = q.rotate(Vec3.AHEAD)
            if (!fwd.isFinite() || fwd.length < 0.5f) return null
            return Ray(pos, fwd.normalized())
        }
        if (now >= debugUntilMs) out += Pad(true, ray(data.right), trigR, gripR)
        out += Pad(false, ray(data.left), trigL, gripL)
        return out
    }

    /** Debug `ray`: aims a stand-in controller (origin / dir in Stage metres) with [trigger] for [ms]. */
    fun debugAim(origin: Vec3, dir: Vec3, trigger: Float, ms: Long) {
        debugRay = Ray(origin, dir.normalized())
        debugTrigger = trigger
        debugUntilMs = SystemClock.elapsedRealtime() + ms
        lastInputMs = SystemClock.elapsedRealtime()
    }

    fun debugTrigger(v: Float) {
        debugTrigger = v
    }

    fun status(): String = "support=${provider?.let { runCatching { it.supportState }.getOrNull() }} trig=${"%.2f".format(trigR)}/${"%.2f".format(trigL)} debug=${SystemClock.elapsedRealtime() < debugUntilMs}"
}
