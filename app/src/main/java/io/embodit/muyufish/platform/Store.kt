package io.embodit.muyufish.platform

import android.content.Context
import io.embodit.muyufish.domain.BeatResult
import io.embodit.muyufish.domain.FishPose
import io.embodit.muyufish.domain.Timbre
import io.embodit.muyufish.domain.Vec3

enum class Lang { SYSTEM, ZH, EN }

/** Volume (design `sound.volume`): 低 35 % / 中 65 % / 高 100 %, default 高; 静音 is separate and keeps the step. */
object Volume {
    val GAINS = floatArrayOf(0f, 0.35f, 0.65f, 1f)
    const val DEFAULT = 3

    fun gain(p: Prefs): Float = if (p.muted) 0f else GAINS[p.volumeStep.coerceIn(1, 3)]
}

data class Prefs(
    val volumeStep: Int = Volume.DEFAULT,
    val muted: Boolean = false,
    val lang: Lang = Lang.SYSTEM,
    val reducedMotion: Boolean = false,
    val firstRunDone: Boolean = false,
    /** 0…5: 功德 / 烦恼 / 好运 / 压力 / 专注 / 平安. */
    val floatText: Int = 0,
    val timbre: Timbre = Timbre.MID,
    val lastTempo: Int = 60,
)

/** What the last session left: the tray's pose and its world anchor. */
data class SavedPlacement(val pose: FishPose, val anchorId: String?, val anchorPos: Vec3?)

/**
 * SharedPreferences (design `dataModel.prefs`): settings, counts (today + its date, total), best per tempo, the last
 * beat result, the first-run flag, and (Full Space) the placement and its anchor id. The counts are written at most once
 * a second while tapping and always on the way to the background ([saveCounts] with force).
 */
class Store(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("muyu", Context.MODE_PRIVATE)
    private var lastCountWriteMs = 0L

    fun prefs(): Prefs =
        Prefs(
            volumeStep = sp.getInt("volume", Volume.DEFAULT).coerceIn(1, 3),
            muted = sp.getBoolean("muted", false),
            lang = runCatching { Lang.valueOf(sp.getString("lang", "SYSTEM")!!) }.getOrDefault(Lang.SYSTEM),
            reducedMotion = sp.getBoolean("reduced", false),
            firstRunDone = sp.getBoolean("firstRun", false),
            floatText = sp.getInt("floatText", 0).coerceIn(0, 5),
            timbre = Timbre.of(sp.getString("timbre", null)),
            lastTempo = sp.getInt("lastTempo", 60).let { if (it == 90 || it == 120) it else 60 },
        )

    fun save(p: Prefs) {
        sp.edit()
            .putInt("volume", p.volumeStep)
            .putBoolean("muted", p.muted)
            .putString("lang", p.lang.name)
            .putBoolean("reduced", p.reducedMotion)
            .putBoolean("firstRun", p.firstRunDone)
            .putInt("floatText", p.floatText)
            .putString("timbre", p.timbre.id)
            .putInt("lastTempo", p.lastTempo)
            .apply()
    }

    /** today, total, the day today belongs to (yyyy-MM-dd local). */
    fun counts(): Triple<Int, Int, String> = Triple(sp.getInt("today", 0), sp.getInt("total", 0), sp.getString("todayDate", "") ?: "")

    fun saveCounts(today: Int, total: Int, day: String, nowMs: Long, force: Boolean = false) {
        if (!force && nowMs - lastCountWriteMs < 1000) return
        lastCountWriteMs = nowMs
        sp.edit().putInt("today", today).putInt("total", total).putString("todayDate", day).apply()
    }

    fun best(): Map<Int, Int> = listOf(60, 90, 120).mapNotNull { b -> sp.getInt("best$b", -1).takeIf { it >= 0 }?.let { b to it } }.toMap()

    fun saveBest(bpm: Int, score: Int?) {
        if (score == null || score <= 0) sp.edit().remove("best$bpm").apply() else sp.edit().putInt("best$bpm", score).apply()
    }

    fun lastResult(): BeatResult? {
        val s = sp.getString("lastResult", null) ?: return null
        val v = s.split(',').mapNotNull { it.toIntOrNull() }
        if (v.size != 8) return null
        return BeatResult(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7])
    }

    fun saveLastResult(r: BeatResult?) {
        if (r == null) sp.edit().remove("lastResult").apply()
        else sp.edit().putString("lastResult", listOf(r.bpm, r.score, r.good, r.near, r.off, r.extra, r.offsetMs, r.longestGood).joinToString(",")).apply()
    }

    fun placement(): SavedPlacement? {
        if (!sp.contains("px")) return null
        val pose = FishPose(Vec3(sp.getFloat("px", 0f), sp.getFloat("py", 0f), sp.getFloat("pz", 0f)), sp.getFloat("pyaw", 0f))
        val aid = sp.getString("anchor", null)
        val ap = if (sp.contains("ax")) Vec3(sp.getFloat("ax", 0f), sp.getFloat("ay", 0f), sp.getFloat("az", 0f)) else null
        return SavedPlacement(pose, aid, ap)
    }

    fun savePlacement(s: SavedPlacement) {
        val e = sp.edit()
            .putFloat("px", s.pose.origin.x).putFloat("py", s.pose.origin.y).putFloat("pz", s.pose.origin.z)
            .putFloat("pyaw", s.pose.yaw)
        if (s.anchorId != null && s.anchorPos != null) {
            e.putString("anchor", s.anchorId).putFloat("ax", s.anchorPos.x).putFloat("ay", s.anchorPos.y).putFloat("az", s.anchorPos.z)
        } else e.remove("anchor").remove("ax").remove("ay").remove("az")
        e.commit()
    }
}
