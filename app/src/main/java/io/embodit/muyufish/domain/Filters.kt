package io.embodit.muyufish.domain

import kotlin.math.abs
import kotlin.math.exp

/** One-euro filter (drag): smooths jitter at rest, follows fast moves. Feed only new samples. */
class OneEuro(private val minCutoff: Float = 1.5f, private val beta: Float = 4f, private val dCutoff: Float = 1f) {
    private var x: Float? = null
    private var dx = 0f
    private var lastMs = 0L

    fun reset() {
        x = null
        dx = 0f
    }

    fun filter(v: Float, nowMs: Long): Float {
        val prev = x
        if (prev == null) {
            x = v
            lastMs = nowMs
            return v
        }
        val dt = ((nowMs - lastMs) / 1000f).coerceIn(1e-3f, 0.25f)
        lastMs = nowMs
        val aD = alpha(dCutoff, dt)
        dx = aD * ((v - prev) / dt) + (1 - aD) * dx
        val cutoff = minCutoff + beta * abs(dx)
        val a = alpha(cutoff, dt)
        val out = a * v + (1 - a) * prev
        x = out
        return out
    }

    private fun alpha(cutoff: Float, dt: Float): Float {
        val tau = 1f / (2f * Math.PI.toFloat() * cutoff)
        return 1f / (1f + tau / dt)
    }
}

/** Exponential approach used by visuals. */
fun approach(current: Float, target: Float, dtSec: Float, tau: Float): Float = target + (current - target) * exp(-dtSec / tau)

/** Ease-out cubic 0…1. */
fun easeOut(t: Float): Float {
    val k = 1f - t.coerceIn(0f, 1f)
    return 1f - k * k * k
}
