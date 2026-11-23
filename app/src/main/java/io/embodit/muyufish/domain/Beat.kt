package io.embodit.muyufish.domain

import kotlin.math.abs
import kotlin.math.floor

/** Beat marks (design `beatMode.judge.labels`). */
enum class Mark { GOOD, NEAR, OFF }

/** What one strike did in a beat run. */
sealed interface BeatHit {
    /** Matched beat [k] (0…31) with offset-corrected error [e] ms. */
    data class Matched(val k: Int, val d: Long, val e: Long, val mark: Mark) : BeatHit

    /** A count-in strike near a count-in beat: feeds the median, only counts. */
    data class CountIn(val k: Int, val d: Long) : BeatHit

    /** Anything else (second strike on a beat, outside every window, after beat 31): only counts. */
    data object Extra : BeatHit
}

/** The result card (design `beatMode.result`). */
data class BeatResult(
    val bpm: Int,
    val score: Int,
    val good: Int,
    val near: Int,
    val off: Int,
    val extra: Int,
    val offsetMs: Int,
    val longestGood: Int,
) {
    val tier: Int
        get() = BeatJudge.tierOf(score)
}

/**
 * The follow-the-lamp judge (design `beatMode.judge`, one pass): times are integer ms relative to beat 0;
 * T_k = floor(k × 60000 / bpm + 0.5) for k = −4…31 (−4…−1 count-in). A strike at t is matched to
 * k = floor(t / period + 0.5) with d = t − T_k when 0 ≤ k ≤ 31, that beat is still free and |d| ≤ win
 * (win = min(floor(period / 2), 300)); first come first served. Count-in strikes within win feed the median only.
 * m = median of all d so far (including this one), clamped to ±[OFFSET_CLAMP_MS]; e = d − m;
 * |e| ≤ 80 good, ≤ 150 near, else off. Each strike is judged once with the m of that moment, never re-judged. Pure.
 */
class BeatJudge(val bpm: Int) {
    val periodMs: Double = 60_000.0 / bpm
    val win: Long = minOf(floor(periodMs / 2).toLong(), 300L)
    val marks = arrayOfNulls<Mark>(BEATS)
    val errors = LongArray(BEATS)
    private val ds = ArrayList<Long>()
    var extra = 0
        private set
    var median = 0.0
        private set
    var finished = false
        private set

    fun beatTime(k: Int): Long = floor(k * 60_000.0 / bpm + 0.5).toLong()

    /** End of the run: T0 + 32 × period (beat 31's window has passed). */
    val endMs: Long
        get() = floor(BEATS * periodMs + 0.5).toLong()

    fun strike(t: Long): BeatHit {
        if (finished) {
            extra++
            return BeatHit.Extra
        }
        val k = floor(t / periodMs + 0.5).toInt()
        val d = t - beatTime(k)
        if (k in 0 until BEATS && marks[k] == null && abs(d) <= win) {
            ds += d
            median = clampedMedian()
            val e = floor(d - median + 0.5).toLong()
            val mark = markOf(e)
            marks[k] = mark
            errors[k] = e
            return BeatHit.Matched(k, d, e, mark)
        }
        extra++
        if (k in -COUNT_IN..-1 && abs(d) <= win) {
            ds += d
            median = clampedMedian()
            return BeatHit.CountIn(k, d)
        }
        return BeatHit.Extra
    }

    /** Beats with no strike become OFF; returns the result. */
    fun finish(): BeatResult {
        finished = true
        for (k in 0 until BEATS) if (marks[k] == null) marks[k] = Mark.OFF
        val good = marks.count { it == Mark.GOOD }
        val near = marks.count { it == Mark.NEAR }
        val off = BEATS - good - near
        var run = 0
        var best = 0
        for (m in marks) {
            run = if (m == Mark.GOOD) run + 1 else 0
            if (run > best) best = run
        }
        val score = floor(100.0 * (good + 0.5 * near) / BEATS + 0.5).toInt()
        return BeatResult(bpm, score, good, near, off, extra, floor(median + 0.5).toInt(), best)
    }

    /** Live counts for the panel (beats judged so far). */
    fun counts(): Triple<Int, Int, Int> = Triple(marks.count { it == Mark.GOOD }, marks.count { it == Mark.NEAR }, marks.count { it == Mark.OFF })

    private fun clampedMedian(): Double {
        val s = ds.sorted()
        val n = s.size
        val m = if (n % 2 == 1) s[n / 2].toDouble() else (s[n / 2 - 1] + s[n / 2]) / 2.0
        return m.coerceIn(-OFFSET_CLAMP_MS.toDouble(), OFFSET_CLAMP_MS.toDouble())
    }

    companion object {
        const val BEATS = 32
        const val COUNT_IN = 4
        const val OFFSET_CLAMP_MS = 250
        const val GOOD_MS = 80
        const val NEAR_MS = 150
        val TEMPOS = intArrayOf(60, 90, 120)

        fun markOf(e: Long): Mark = when {
            abs(e) <= GOOD_MS -> Mark.GOOD
            abs(e) <= NEAR_MS -> Mark.NEAR
            else -> Mark.OFF
        }

        /** 0 稳得很 (≥ 90), 1 挺稳 (≥ 70), 2 有点飘 (≥ 40), 3 心有点乱. */
        fun tierOf(score: Int): Int = when {
            score >= 90 -> 0
            score >= 70 -> 1
            score >= 40 -> 2
            else -> 3
        }
    }
}

/**
 * `beat inject <bpm> <list>` (design `beatMode.injectGrammar`): `<dev>x<n>` n strikes on the next beats from 0 (dev ms,
 * + late, − early; no x = once), `miss` / `missxN` skipped beats, `cN:<dev>` count-in strike N (1…4), `k:<dev>` one
 * more strike on beat k. Returns the strike times (ms relative to beat 0), sorted. Pure.
 */
object BeatInject {
    fun parse(bpm: Int, tokens: List<String>): List<Long> {
        val j = BeatJudge(bpm)
        val out = ArrayList<Long>()
        var cursor = 0
        for (raw in tokens) {
            val tok = raw.trim()
            if (tok.isEmpty()) continue
            if (tok.startsWith("miss")) {
                cursor += tok.substringAfter("x", "1").toIntOrNull() ?: 1
                continue
            }
            if (tok.contains(":")) {
                val (a, b) = tok.split(":", limit = 2)
                val dev = dev(b)
                val k = if (a.startsWith("c")) (a.drop(1).toIntOrNull() ?: 1) - 5 else a.toIntOrNull() ?: continue
                out += j.beatTime(k) + dev
                continue
            }
            val dev = dev(tok.substringBefore("x"))
            val n = if (tok.contains("x")) tok.substringAfter("x").toIntOrNull() ?: 1 else 1
            repeat(n) {
                out += j.beatTime(cursor) + dev
                cursor++
            }
        }
        return out.sorted()
    }

    private fun dev(s: String): Long = s.trim().removePrefix("+").toLongOrNull() ?: 0L
}

/**
 * Counting (design `dataModel`, T6, T26): today / total, the day they belong to, the 10-in-a-row combo (gaps ≤ 2 s;
 * every 10th, 20th … is big, not during a beat run). Pure: the store persists the numbers.
 */
class Tally(var today: Int = 0, var total: Int = 0, var day: String = "") {
    var combo = 0
        private set
    private var lastMs = Long.MIN_VALUE / 2

    /** Rolls today over when the local date changed. Returns true when it did. */
    fun rollTo(date: String): Boolean {
        if (date == day) return false
        day = date
        today = 0
        return true
    }

    /** One strike at [nowMs] on [date]; returns true when it is a big one (every 10th of a combo, [allowBig]). */
    fun hit(nowMs: Long, date: String, allowBig: Boolean): Boolean {
        rollTo(date)
        today++
        total++
        combo = if (nowMs - lastMs <= COMBO_GAP_MS) combo + 1 else 1
        lastMs = nowMs
        return allowBig && combo % 10 == 0
    }

    /** Debug `combo 9`: the next strike within 2 s is the 10th. */
    fun setCombo(n: Int, nowMs: Long) {
        combo = n
        lastMs = nowMs
    }

    fun clearToday() {
        today = 0
    }

    companion object {
        const val COMBO_GAP_MS = 2000L
    }
}
