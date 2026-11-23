package io.embodit.muyufish.ui.scene

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import io.embodit.muyufish.domain.Vec3
import io.embodit.muyufish.platform.input.HandSample

/**
 * The hand model (v0.1.1, user 2026-11-19「显示手膜…好控制」): SDK 6.1.9 gives apps the 26 hand joints but no hand
 * mesh, so each tracked hand is drawn as a soft ivory skeleton in the strings' colour over the passthrough hand: bones
 * as rounded bands turned toward the eye, a disc on every fingertip. A tip that is plucking-capable and touching a
 * string (ids from the scene: "R1" index, "pickR" worn / held pick …) turns amber, so you see which finger is on which
 * string. Stage space, no collision, nothing here sounds.
 */
internal class HandModel(
    root: Entity,
    band: MeshResource,
    disc: MeshResource,
    boneMat: Material,
    tipMat: Material,
    private val touchMat: Material,
) {
    private class One(root: Entity, band: MeshResource, disc: MeshResource, boneMat: Material, val tipMat: Material, side: String) {
        val bones = BONES.indices.map { Strip(root, band, boneMat, "hand:$side:bone:$it") }
        val tips = TIP_JOINTS.indices.map { Part(root, disc, tipMat, "hand:$side:tip:$it").also { p -> p.show(false) } }

        fun hide() {
            bones.forEach { it.hide() }
            tips.forEach { it.show(false) }
        }
    }

    private val hands = mapOf(true to One(root, band, disc, boneMat, tipMat, "R"), false to One(root, band, disc, boneMat, tipMat, "L"))

    /** One frame: [touching] holds the scene's tip ids that touch a string. */
    fun draw(samples: List<HandSample>, eye: Vec3?, touching: Set<String>) {
        for ((right, one) in hands) {
            val h = samples.firstOrNull { it.right == right }
            if (h == null || h.joints.size < 26) {
                one.hide()
                continue
            }
            val side = if (right) "R" else "L"
            for ((k, b) in BONES.withIndex()) {
                val a = h.joint(b.first)
                val c = h.joint(b.second)
                if (a == null || c == null) {
                    one.bones[k].hide()
                    continue
                }
                val mid = (a + c) * 0.5f
                val face = eye?.let { it - mid } ?: Vec3.UP
                one.bones[k].draw(a, c, if (b.first == WRIST) 0.012f else 0.009f, face)
            }
            for ((k, ji) in TIP_JOINTS.withIndex()) {
                val t = h.joint(ji)
                val part = one.tips[k]
                if (t == null) {
                    part.show(false)
                    continue
                }
                val lit = "$side$k" in touching || (k == 1 && "pick$side" in touching)
                part.material(if (lit) touchMat else one.tipMat)
                val n = eye?.let { it - t } ?: Vec3.UP
                val d = if (lit) 0.016f else 0.011f
                part.placeFacing(t, Vec3(d, 1f, d), n)
            }
        }
    }

    companion object {
        const val WRIST = 1

        /** Thumb … little tips in HandJoint.Index order. */
        val TIP_JOINTS = intArrayOf(5, 10, 15, 20, 25)

        /** Wrist → metacarpals → finger chains, plus the knuckle line. */
        val BONES: List<Pair<Int, Int>> =
            buildList {
                add(1 to 2); add(2 to 3); add(3 to 4); add(4 to 5)
                for (f in 0 until 4) {
                    val m = 6 + f * 5
                    add(1 to m); add(m to m + 1); add(m + 1 to m + 2); add(m + 2 to m + 3); add(m + 3 to m + 4)
                }
                add(3 to 7); add(7 to 12); add(12 to 17); add(17 to 22)
            }
    }
}
