package io.embodit.muyufish.domain

import kotlin.random.Random

/**
 * v0.1.1 (user 2026-11-22「声音……也没有 variation，而且 +1 的文字都一样，没意思」; profile D51 补: repeated feedback
 * must vary). Pure helpers so the variety is unit-tested.
 */

/** Picks 0 until [n] at random, never the same index twice in a row (n ≥ 2). */
class NoRepeat(private val n: Int, private val rnd: Random = Random.Default) {
    var last = -1
        private set

    fun next(): Int {
        if (n <= 1) return 0.also { last = 0 }
        var i = rnd.nextInt(n - 1)
        if (last in 0 until n && i >= last) i++
        last = i
        return i
    }
}

/**
 * The floating words. Index 0 of the picker setting = rotate through the whole pool (default); 1…5 = one fixed line
 * (still varied in colour, size and drift). Strings `float_<i>` in both languages.
 */
object FloatPool {
    const val SIZE = 12

    /** Setting → fixed pool line (null = rotate): 功德 +1, 烦恼 −1, 好运 +1, 压力 −1, 平安 +1. */
    fun fixedLine(setting: Int): Int? = when (setting) { 1 -> 0; 2 -> 5; 3 -> 4; 4 -> 10; 5 -> 6; else -> null }
}

/** How one floating word looks: tint index into the warm palette, size factor, sideways and toward-user drift (m over its rise). */
data class FloatLook(val tint: Int, val scale: Float, val driftX: Float, val driftZ: Float)

object Looks {
    const val TINTS = 5

    /** Random, never the same tint twice in a row; size 0.9–1.15 (+1 % per combo step up to +20 %); drift ±3 cm sideways, 0–1.5 cm forward. */
    fun next(rnd: Random, tints: NoRepeat, combo: Int): FloatLook {
        val grow = 1f + minOf(combo, 20) * 0.01f
        return FloatLook(tints.next(), (0.9f + rnd.nextFloat() * 0.25f) * grow, (rnd.nextFloat() * 2f - 1f) * 0.03f, rnd.nextFloat() * 0.015f)
    }
}

/** Fast streaks: a small "连敲 ×N" tag at 5, 10, 15 … 30, then every 10 up to 200 (a bounded set of textures). */
object ComboTag {
    const val FAST_GAP_MS = 600L

    fun shows(combo: Int): Boolean = combo in 5..200 && (if (combo <= 30) combo % 5 == 0 else combo % 10 == 0)
}

/** Today's count milestones: 10, 33, 108, 216, 500, 1000, then every 1000. 108 is the big one (a full round). */
object Milestones {
    val LIST = intArrayOf(10, 33, 108, 216, 500, 1000)

    fun hit(count: Int): Boolean = count in LIST || (count > 1000 && count % 1000 == 0)

    fun grand(count: Int): Boolean = count == 108 || (count >= 1000 && count % 1000 == 0)
}

/**
 * Sound takes for one fish × zone: [n] recorded takes, each in a soft (darker) and a hard (brighter) render. Random,
 * never the same take twice in a row; strike strength picks the brightness (≥ [HARD_AT] = hard) and the level; ±5 %
 * pitch per hit (profile D51 补).
 */
class TakePicker(n: Int, private val rnd: Random = Random.Default) {
    private val pick = NoRepeat(n, rnd)

    data class Choice(val take: Int, val hard: Boolean, val rate: Float, val level: Float)

    fun next(velocity: Float): Choice {
        val v = velocity.coerceIn(0f, 1f)
        val rate = 1f + (rnd.nextFloat() * 2f - 1f) * PITCH
        return Choice(pick.next(), v >= HARD_AT, rate, level(v))
    }

    companion object {
        const val HARD_AT = 0.55f
        const val PITCH = 0.05f

        /** Strength → playback level: 0.3 → 0.55, 1 → 1 (soft taps quieter, never silent). */
        fun level(v: Float): Float = 0.36f + 0.64f * v.coerceIn(0f, 1f)
    }
}
