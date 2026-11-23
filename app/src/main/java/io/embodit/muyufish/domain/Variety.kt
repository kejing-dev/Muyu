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

    /** Random, never the same tint twice in a row; size 0.9–1.05 (+1 % per combo step up to +10 %); drift 0–1 cm outward (left), 0–1.5 cm forward. */
    fun next(rnd: Random, tints: NoRepeat, combo: Int): FloatLook {
        val grow = 1f + minOf(combo, 10) * 0.01f
        return FloatLook(tints.next(), (0.9f + rnd.nextFloat() * 0.15f) * grow, -rnd.nextFloat() * FloatLayout.DRIFT, rnd.nextFloat() * 0.015f)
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

/** What a floating word is, for lane rules. */
enum class FloatKind { WORD, MILESTONE, STEADY, TAG }

/**
 * Where floating words go (v0.1.2, QA #2 q2-2: milestone text piled on the normal +1, fast taps overlapped, the
 * streak tag hid behind the mallet head). All numbers in the fish frame (m).
 *  - Lane 0 (main), over the fish's left half, away from the mallet (it floats / strikes on the right): words,
 *    milestones, beat judgements and the result score. One item at a time: a new one replaces the old at once.
 *  - Lane 1 (tag), further left over the lamp side: the "连敲 ×N" streak tag.
 * Lanes are far enough apart for the widest item of each (GeometryTest / VarietyTest check it).
 */
object FloatLayout {
    const val MAIN_X = -0.09f
    const val TAG_X = -0.225f
    const val W = 0.10f
    const val ASPECT = 3.2f
    const val ABOVE_DOME = 0.02f
    const val RISE = 0.025f
    const val BACK = -0.04f
    const val WORD_MS = 900L
    const val TAG_MS = 900L
    const val MILESTONE_MS = 1800L
    const val SCORE_MS = 2600L

    /** A word at most: size 1.05 × combo growth 1.10 × big 1.10. */
    const val BIG = 1.10f
    const val MAX_WORD_SCALE = 1.05f * 1.10f * BIG
    const val MILESTONE_SCALE = 1.40f
    const val GRAND_SCALE = 1.50f
    const val TAG_SCALE = 0.70f

    /** New normal words at most this often (faster taps still sound and count). */
    const val MIN_GAP_MS = 220L

    /** Outward drift only (lane 0 drifts left, toward the empty side), at most this far. */
    const val DRIFT = 0.01f

    fun x(lane: Int): Float = if (lane == 0) MAIN_X else TAG_X

    fun halfWidth(scale: Float): Float = W * scale / 2
}

class FloatLanes {
    class Item(val kind: FloatKind, val lane: Int, val startMs: Long, var endMs: Long, val scale: Float)

    val items = ArrayList<Item>()

    /**
     * A new floating item at [now] with [scale]: returns it, or null when it is not shown — a normal word within
     * [FloatLayout.MIN_GAP_MS] of the last one, or while a milestone / score holds the main lane. Whatever it
     * replaces in its lane ends at once, so a lane never shows two items.
     */
    fun spawn(kind: FloatKind, now: Long, scale: Float): Item? {
        items.removeAll { it.endMs <= now - 5000 }
        val lane = if (kind == FloatKind.TAG) 1 else 0
        val current = items.lastOrNull { it.lane == lane && it.endMs > now }
        if (kind == FloatKind.WORD && current != null) {
            if (current.kind != FloatKind.WORD) return null
            if (now - current.startMs < FloatLayout.MIN_GAP_MS) return null
        }
        current?.endMs = now
        val life = when (kind) {
            FloatKind.WORD -> FloatLayout.WORD_MS
            FloatKind.TAG -> FloatLayout.TAG_MS
            FloatKind.MILESTONE -> FloatLayout.MILESTONE_MS
            FloatKind.STEADY -> FloatLayout.SCORE_MS
        }
        return Item(kind, lane, now, now + life, scale).also { items += it }
    }

    fun visible(now: Long): List<Item> = items.filter { now >= it.startMs && now < it.endMs }
}
