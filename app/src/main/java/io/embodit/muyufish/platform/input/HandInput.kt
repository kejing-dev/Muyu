package io.embodit.muyufish.platform.input

import android.os.Build
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hand.HandAim
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPinch
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingProvider
import io.embodit.muyufish.domain.Quat4
import io.embodit.muyufish.domain.Vec3
import io.embodit.muyufish.platform.MuLog

/**
 * One tracked hand in one frame, Stage space: the five fingertips (thumb … little), the pinch strength, all 26 joints
 * in `HandJoint.Index` order (for the hand model and the worn / held pick) and the system aim ray when it is ready.
 */
data class HandSample(val right: Boolean, val tips: List<Vec3?>, val pinch: Float, val joints: List<Vec3?> = emptyList(), val aim: Ray? = null) {
    fun joint(i: Int): Vec3? = joints.getOrNull(i)
}

/**
 * Hand joints (`HandTrackingProvider`, Full Space only; piano-fall platform/tracking/HandInput.kt, ran on the headset):
 * the ten fingertips the pluck / press detection reads. Not started on the emulator: there it switches the guest's hand
 * tracking on and the system gaze + pinch stops reaching apps (Spatial Ruler, 2026-10-02); there are no hands anyway.
 */
class HandInput {
    private var provider: HandTrackingProvider? = null
    private var lastSupport: DataProvider.SupportState? = null

    val wanted: Boolean = !onEmulator

    /** Hands can be read (design E2 when false). */
    val available: Boolean
        get() = provider != null && lastSupport == DataProvider.SupportState.SUPPORTED

    fun start() {
        if (provider != null || !wanted) return
        val p = HandTrackingProvider()
        val result = runCatching { p.start() }
        lastSupport = runCatching { p.supportState }.getOrNull()
        MuLog.i("TRACK hands start=${result.getOrNull() ?: result.exceptionOrNull()} support=$lastSupport")
        provider = p
    }

    fun stop() {
        provider?.let { runCatching { it.stop() } }
        provider = null
    }

    fun sample(): List<HandSample> {
        val p = provider ?: return emptyList()
        val support = runCatching { p.supportState }.getOrNull()
        if (support != lastSupport) {
            lastSupport = support
            MuLog.i("TRACK hands support=$support")
        }
        if (support != DataProvider.SupportState.SUPPORTED) return emptyList()
        val data = runCatching { p.latestData }.getOrNull() ?: return emptyList()
        val real = listOfNotNull(hand(data.right, data.rightPinch, data.rightAim, true), hand(data.left, data.leftPinch, data.leftAim, false))
        return real
    }

    /** Debug `hand`: a stand-in hand (Stage joints) that is added to the samples until [debugUntilMs] (the emulator has no hands). */
    @Volatile private var debugHand: HandSample? = null
    @Volatile private var debugUntilMs = 0L

    fun debugHand(h: HandSample?, ms: Long) {
        debugHand = h
        debugUntilMs = android.os.SystemClock.elapsedRealtime() + ms
    }

    /** Real samples plus the debug hand while it lasts (same path for the model, contact and plucks). */
    fun sampleAll(): List<HandSample> {
        val d = debugHand?.takeIf { android.os.SystemClock.elapsedRealtime() < debugUntilMs }
        val real = sample()
        return if (d == null) real else real.filter { it.right != d.right } + d
    }

    private fun hand(pose: HandPose?, pinch: HandPinch?, aim: HandAim?, right: Boolean): HandSample? {
        val js = pose?.handJoints ?: return null
        val byIndex = arrayOfNulls<Vec3>(JOINTS)
        for (j in js) {
            val k = j.index.ordinal
            if (k !in 0 until JOINTS) continue
            byIndex[k] = j.position.let { Vec3(it.x, it.y, it.z) }.takeIf { it.isFinite() && it.length > 1e-3f }
        }
        val tips = TIPS.map { byIndex[it.ordinal] }
        if (tips.all { it == null }) return null
        val strength = if (pinch != null && pinch.isReady) pinch.pinchValue else 0f
        val ray = aim?.takeIf { it.isReady }?.aimPose?.let { a ->
            val o = Vec3(a.position.x, a.position.y, a.position.z)
            val d = Quat4(a.rotation.x, a.rotation.y, a.rotation.z, a.rotation.w).rotate(Vec3.AHEAD)
            if (o.isFinite() && d.isFinite() && d.length > 0.5f) Ray(o, d.normalized()) else null
        }
        return HandSample(right, tips, strength, byIndex.toList(), ray)
    }

    companion object {
        /** HandJoint.Index has 26 entries (PALM, WRIST, then 4 thumb and 5 × 4 finger joints). */
        const val JOINTS = 26

        private val TIPS = listOf(HandJoint.Index.THUMB_TIP, HandJoint.Index.INDEX_TIP, HandJoint.Index.MIDDLE_TIP, HandJoint.Index.RING_TIP, HandJoint.Index.LITTLE_TIP)

        val onEmulator: Boolean = Build.HARDWARE == "ranchu" || Build.DEVICE.contains("emulator") || Build.FINGERPRINT.contains("emulator")
    }
}
