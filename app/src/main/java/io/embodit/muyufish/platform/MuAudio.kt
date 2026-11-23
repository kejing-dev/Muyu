package io.embodit.muyufish.platform

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.embodit.muyufish.R
import io.embodit.muyufish.domain.Timbre
import io.embodit.muyufish.domain.Zone

/**
 * The fish's voice (design `sound`): SoundPool, every clip preloaded, 16 voices; when they run out the oldest voice
 * fades out over 80 ms instead of being cut. Clips are CC0 recordings (build/sound-sources.md): per fish 3 centre
 * variants (rotated) and 2 side variants, plus the light count-in "嗒". Each play gets ±2 % pitch; volume = setting ×
 * zone gain (side 0.7) × strike strength. Two sounds are at least [MIN_GAP_MS] apart; faster strikes still count, they
 * just do not stack (design `sound.rateLimit`). Released on the way to the background and rebuilt on the way back
 * (design `sound.lifecycle`). Main thread.
 */
class MuAudio(private val context: Context) {
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private var loaded = 0
    private var gain = 1f
    private val rotate = HashMap<String, Int>()
    private val rnd = java.util.Random(7)
    private var lastPlayMs = 0L
    private val main = Handler(Looper.getMainLooper())

    private class Voice(val stream: Int, val startMs: Long, val lengthMs: Long, val vol: Float)

    private val voices = ArrayDeque<Voice>()

    /** Strikes that sounded / were rate-limited (debug dump, loudness checks). */
    var played = 0
        private set
    var limited = 0
        private set

    val ready: Boolean
        get() = pool != null && loaded >= CLIPS.size

    fun start(): Boolean {
        if (pool != null) return true
        return runCatching {
            val attrs =
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setSpatializationBehavior(AudioAttributes.SPATIALIZATION_BEHAVIOR_NEVER)
                    .build()
            val p = SoundPool.Builder().setMaxStreams(MAX_VOICES).setAudioAttributes(attrs).build()
            loaded = 0
            p.setOnLoadCompleteListener { _, _, status -> if (status == 0) loaded++ }
            for ((name, res) in CLIPS) ids[name] = p.load(context, res, 1)
            pool = p
            MuLog.i("MU/AUDIO soundpool start clips=${CLIPS.size}")
            true
        }.getOrElse {
            MuLog.e("MU/AUDIO start failed", it)
            false
        }
    }

    fun setGain(g: Float) {
        gain = g.coerceIn(0f, 1f)
    }

    /** One strike: [sampleNs] = when the input happened (System.nanoTime) for the latency log. Returns false when rate-limited or muted. */
    fun strike(t: Timbre, z: Zone, velocity: Float, sampleNs: Long = System.nanoTime(), source: String = ""): Boolean {
        val p = pool ?: return false
        val now = SystemClock.elapsedRealtime()
        if (now - lastPlayMs < MIN_GAP_MS) {
            limited++
            MuLog.i("MU/AUDIO rate-limited (${now - lastPlayMs} ms)")
            return false
        }
        if (gain <= 0f) return false
        lastPlayMs = now
        val side = z != Zone.CENTER
        val key = "${t.id}_${if (side) "side" else "center"}"
        val n = if (side) 2 else 3
        val i = (rotate[key] ?: 0) % n
        rotate[key] = i + 1
        val id = ids["fish_${key}_${i + 1}"] ?: return false
        val vol = (gain * (if (side) SIDE_GAIN else 1f) * strength(velocity)).coerceIn(0f, 1f)
        val rate = 1f + (rnd.nextFloat() * 2f - 1f) * PITCH_JITTER
        makeRoom(now)
        val stream = p.play(id, vol, vol, 1, 0, rate)
        if (stream != 0) voices.addLast(Voice(stream, now, if (side) 450 else 1000, vol))
        played++
        val latMs = (System.nanoTime() - sampleNs) / 1e6
        MuLog.i(MuLog.f("MU/AUDIO strike %s %s v=%.2f vol=%.2f rate=%.3f lat=%.1fms src=%s", t.id, z.id, velocity, vol, rate, latMs, source))
        return true
    }

    /** The count-in / end "嗒" (design: gain 0.35). */
    fun tick() {
        val p = pool ?: return
        if (gain <= 0f) return
        val id = ids["tick"] ?: return
        val now = SystemClock.elapsedRealtime()
        makeRoom(now)
        val vol = gain * TICK_GAIN
        val s = p.play(id, vol, vol, 2, 0, 1f)
        if (s != 0) voices.addLast(Voice(s, now, 90, vol))
    }

    /** Keeps one voice free: the oldest still-sounding voice fades out over 80 ms (never a hard cut). */
    private fun makeRoom(now: Long) {
        while (voices.isNotEmpty() && now - voices.first().startMs > voices.first().lengthMs) voices.removeFirst()
        if (voices.size < MAX_VOICES - 1) return
        val v = voices.removeFirst()
        val p = pool ?: return
        for (k in 1..4) {
            main.postDelayed({ runCatching { val a = v.vol * (1f - k / 4f); p.setVolume(v.stream, a, a); if (k == 4) p.stop(v.stream) } }, k * 20L)
        }
    }

    fun pause() {
        release()
        MuLog.i("MU/AUDIO paused (released)")
    }

    fun resume() {
        if (pool == null) start()
    }

    fun release() {
        main.removeCallbacksAndMessages(null)
        voices.clear()
        runCatching { pool?.release() }
        pool = null
        ids.clear()
        loaded = 0
    }

    fun status(): String = "ready=$ready loaded=$loaded/${CLIPS.size} gain=${"%.2f".format(gain)} played=$played limited=$limited voices=${voices.size}"

    companion object {
        const val MAX_VOICES = 16
        const val MIN_GAP_MS = 60L
        const val SIDE_GAIN = 0.7f
        const val TICK_GAIN = 0.35f
        const val PITCH_JITTER = 0.02f

        /** Strike strength → playback level: soft taps are quieter, never silent (0.3 → 0.62, 1 → 1). */
        fun strength(v: Float): Float = 0.45f + 0.55f * v.coerceIn(0f, 1f)

        val CLIPS: List<Pair<String, Int>> =
            listOf(
                "fish_small_center_1" to R.raw.fish_small_center_1,
                "fish_small_center_2" to R.raw.fish_small_center_2,
                "fish_small_center_3" to R.raw.fish_small_center_3,
                "fish_small_side_1" to R.raw.fish_small_side_1,
                "fish_small_side_2" to R.raw.fish_small_side_2,
                "fish_mid_center_1" to R.raw.fish_mid_center_1,
                "fish_mid_center_2" to R.raw.fish_mid_center_2,
                "fish_mid_center_3" to R.raw.fish_mid_center_3,
                "fish_mid_side_1" to R.raw.fish_mid_side_1,
                "fish_mid_side_2" to R.raw.fish_mid_side_2,
                "fish_large_center_1" to R.raw.fish_large_center_1,
                "fish_large_center_2" to R.raw.fish_large_center_2,
                "fish_large_center_3" to R.raw.fish_large_center_3,
                "fish_large_side_1" to R.raw.fish_large_side_1,
                "fish_large_side_2" to R.raw.fish_large_side_2,
                "tick" to R.raw.tick,
            )
    }
}
