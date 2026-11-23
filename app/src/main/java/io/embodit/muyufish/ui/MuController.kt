package io.embodit.muyufish.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import io.embodit.muyufish.domain.BeatHit
import io.embodit.muyufish.domain.BeatInject
import io.embodit.muyufish.domain.BeatJudge
import io.embodit.muyufish.domain.BeatResult
import io.embodit.muyufish.domain.Mark
import io.embodit.muyufish.domain.Tally
import io.embodit.muyufish.domain.Timbre
import io.embodit.muyufish.domain.Zone
import io.embodit.muyufish.platform.Lang
import io.embodit.muyufish.platform.MuAudio
import io.embodit.muyufish.platform.MuLog
import io.embodit.muyufish.platform.Prefs
import io.embodit.muyufish.platform.Store
import io.embodit.muyufish.platform.Volume
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Tab(val id: String) { TAP("tap"), FOLLOW("follow"), SETTINGS("settings") }

/** The Rhythm page's own states (design S03–S06). */
enum class Follow { PICK, COUNTIN, FOLLOWING, RESULT }

enum class Confirm { NONE, RESET, QUIT }

/** Placement (Full Space): NONE = placed, PLACING = one press puts it down, MOVING = being dragged by the tray. */
enum class PlaceMode { NONE, PLACING, MOVING }

data class UiState(
    val tab: Tab = Tab.TAP,
    val follow: Follow = Follow.PICK,
    val confirm: Confirm = Confirm.NONE,
    val welcome: Boolean = false,
    val howTo: Boolean = false,
    val prefs: Prefs = Prefs(),
    val today: Int = 0,
    val total: Int = 0,
    val best: Map<Int, Int> = emptyMap(),
    val lastResult: BeatResult? = null,
    val result: BeatResult? = null,
    val newBest: Boolean = false,
    /** The beat the Rhythm page shows (1…32 while following; count-in 1…4). */
    val beatShown: Int = 0,
    val marks: List<Mark?> = List(BeatJudge.BEATS) { null },
    val place: PlaceMode = PlaceMode.NONE,
    val canPutBack: Boolean = false,
    val e3: Boolean = false,
    val placedOnce: Boolean = false,
    val built: Boolean = false,
    val windowOpen: Boolean = false,
    val handsLost: Boolean = false,
    val audioFailed: Boolean = false,
) {
    val beatRunning: Boolean
        get() = follow == Follow.COUNTIN || follow == Follow.FOLLOWING

    /** The design state id (QA logs, debug `goto`); SP / SM = Full Space placing / moving. */
    val stateId: String
        get() =
            when {
                !built || (!placedOnce && place == PlaceMode.NONE) -> "S00"
                place == PlaceMode.PLACING -> "SP"
                place == PlaceMode.MOVING -> "SM"
                confirm == Confirm.QUIT -> "S08"
                tab == Tab.SETTINGS && howTo -> "S07H"
                tab == Tab.SETTINGS -> "S07"
                tab == Tab.FOLLOW && follow == Follow.COUNTIN -> "S04"
                tab == Tab.FOLLOW && follow == Follow.FOLLOWING -> "S05"
                tab == Tab.FOLLOW && follow == Follow.RESULT -> "S06"
                tab == Tab.FOLLOW -> "S03"
                welcome -> "S01"
                else -> "S02"
            }
}

/** A floating text the scene shows above the fish (v0.1.1: varied lines, looks, combo tags, milestones). */
sealed interface FloatReq {
    val big: Boolean

    /** A pool line ([io.embodit.muyufish.domain.FloatPool], strings float_<line>) with its own look; [comboTag] = the fast-streak count shown under it. */
    data class Text(val line: Int, override val big: Boolean, val look: io.embodit.muyufish.domain.FloatLook, val comboTag: Int? = null) : FloatReq

    /** A judged beat: 0 准, −1 早了, +1 晚了. */
    data class Judge(val dir: Int) : FloatReq {
        override val big = false
    }

    /** The result score (big, stays 2 s at the top). */
    data class Score(val score: Int) : FloatReq {
        override val big = true
    }

    /** Today's count reached a milestone (10, 33, 108 …): big gold, a ring and a flash. */
    data class Milestone(val count: Int) : FloatReq {
        override val big = true
    }
}

sealed interface Ev {
    data class GoTab(val tab: Tab) : Ev
    data object WelcomeOk : Ev
    data object ShowWelcome : Ev
    data class HowTo(val open: Boolean) : Ev
    data class PickText(val index: Int) : Ev
    data class PickTimbre(val timbre: Timbre) : Ev
    data class SetVolume(val step: Int) : Ev
    data object MuteToggle : Ev
    data object AskReset : Ev
    data object CancelReset : Ev
    data object ConfirmReset : Ev
    data class PickTempo(val bpm: Int) : Ev
    data object StartBeat : Ev
    data object StopBeat : Ev
    data object Again : Ev
    data object ChangeSpeed : Ev
    data class SetLang(val lang: Lang) : Ev
    data class Reduced(val on: Boolean) : Ev
    data object Replace : Ev
    data object Recall : Ev
    data object AskQuit : Ev
    data object CancelQuit : Ev
    data object ConfirmQuit : Ev
    data object TagTap : Ev
    data class Background(val on: Boolean) : Ev
    data class WindowClosed(val closed: Boolean) : Ev
    data class Turn(val deg: Float) : Ev
    data object PlaceHere : Ev
    data object PutBack : Ev
}

/**
 * The app's single state machine (design `states[]`). Window buttons, 3D taps, physical strikes and the debug broadcast
 * all call [onEvent] / [onStrike] (same path). The scene drives the beat clock every frame ([stepBeat]) and shows what
 * [floats] and [lamp] say. Main thread only.
 */
object MuController {
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private var store: Store? = null
    var audio: MuAudio? = null
        private set
    var activity: Activity? = null
        private set
    private var started = false
    val tally = Tally()

    /** Floating texts waiting for the scene. */
    val floats = ArrayDeque<FloatReq>()

    /** Scene hooks (set by the scene). */
    var sceneHooks: SceneHooks? = null

    interface SceneHooks {
        fun startPlacing(fromSettings: Boolean)
        fun putBack(): Boolean
        fun turn(deg: Float)
        fun placeHere()
        fun timbreChanged()
        fun beatStarted()
        fun releaseAll()
    }

    fun start(context: Context) {
        activity = findActivity(context) ?: activity
        if (started) return
        started = true
        val st = Store(context)
        store = st
        val p = st.prefs()
        val (today, total, day) = st.counts()
        tally.today = today
        tally.total = total
        tally.day = day
        if (tally.rollTo(today())) st.saveCounts(0, total, tally.day, 0L, force = true)
        _state.value = UiState(prefs = p, best = st.best(), lastResult = st.lastResult(), today = tally.today, total = tally.total, welcome = !p.firstRunDone)
        val a = MuAudio(context.applicationContext)
        audio = a
        a.setGain(Volume.gain(p))
        if (!a.start()) set("audio") { it.copy(audioFailed = true) }
        MuLog.i("MU/STATE controller start prefs=$p today=${tally.today} total=${tally.total}")
    }

    private fun findActivity(c: Context): Activity? {
        var x: Context? = c
        while (x is ContextWrapper) {
            if (x is Activity) return x
            x = x.baseContext
        }
        return null
    }

    inline fun set(why: String, f: (UiState) -> UiState) {
        val before = state.value
        val after = f(before)
        if (after == before) return
        update(after)
        if (after.stateId != before.stateId) MuLog.i("MU/STATE ${before.stateId} -> ${after.stateId} ($why)")
    }

    fun update(s: UiState) {
        _state.value = s
    }

    fun today(): String = java.time.LocalDate.now().toString()

    private fun savePrefs(p: Prefs) {
        store?.save(p)
        audio?.setGain(Volume.gain(p))
    }

    fun onEvent(e: Ev) {
        val s = state.value
        MuLog.i("MU/UI ev=$e state=${s.stateId}")
        when (e) {
            is Ev.GoTab -> {
                if (e.tab == s.tab) return
                if (s.beatRunning) cancelBeat("tab")
                val follow = if (state.value.follow == Follow.RESULT && e.tab != Tab.FOLLOW) Follow.PICK else state.value.follow
                if (s.welcome) markWelcomeSeen()
                set("tab") { it.copy(tab = e.tab, confirm = Confirm.NONE, howTo = false, welcome = false, follow = follow) }
            }
            Ev.WelcomeOk -> if (s.welcome) {
                markWelcomeSeen()
                set("welcome ok") { it.copy(welcome = false) }
            }
            Ev.ShowWelcome -> set("welcome") { it.copy(welcome = true, tab = Tab.TAP, confirm = Confirm.NONE, howTo = false) }
            is Ev.HowTo -> if (s.tab == Tab.SETTINGS) set("howto") { it.copy(howTo = e.open, confirm = Confirm.NONE) }
            is Ev.PickText -> {
                val p = s.prefs.copy(floatText = e.index.coerceIn(0, 5))
                savePrefs(p)
                set("text") { it.copy(prefs = p) }
            }
            is Ev.PickTimbre -> if (!s.beatRunning && e.timbre != s.prefs.timbre) {
                val p = s.prefs.copy(timbre = e.timbre)
                savePrefs(p)
                set("timbre") { it.copy(prefs = p) }
                sceneHooks?.timbreChanged()
            }
            is Ev.SetVolume -> {
                val p = s.prefs.copy(volumeStep = e.step.coerceIn(1, 3))
                savePrefs(p)
                set("volume") { it.copy(prefs = p) }
            }
            Ev.MuteToggle -> {
                val p = s.prefs.copy(muted = !s.prefs.muted)
                savePrefs(p)
                set("mute") { it.copy(prefs = p) }
            }
            Ev.AskReset -> if (s.tab == Tab.TAP && s.today > 0) set("reset?") { it.copy(confirm = Confirm.RESET) }
            Ev.CancelReset -> if (s.confirm == Confirm.RESET) set("keep") { it.copy(confirm = Confirm.NONE) }
            Ev.ConfirmReset -> if (s.confirm == Confirm.RESET) {
                tally.clearToday()
                store?.saveCounts(0, tally.total, tally.day, SystemClock.elapsedRealtime(), force = true)
                set("reset") { it.copy(confirm = Confirm.NONE, today = 0) }
            }
            is Ev.PickTempo -> if (s.follow == Follow.PICK || s.follow == Follow.RESULT) {
                val bpm = if (e.bpm in BeatJudge.TEMPOS) e.bpm else 60
                val p = s.prefs.copy(lastTempo = bpm)
                savePrefs(p)
                previewUntilNs = SystemClock.elapsedRealtimeNanos() + (2 * 60_000_000_000L / bpm)
                previewStartNs = SystemClock.elapsedRealtimeNanos()
                set("tempo") { it.copy(prefs = p) }
            }
            Ev.StartBeat -> if (s.follow == Follow.PICK || s.follow == Follow.RESULT) startBeat(s.prefs.lastTempo, null)
            Ev.Again -> if (s.follow == Follow.RESULT) startBeat(s.prefs.lastTempo, null)
            Ev.ChangeSpeed -> if (s.follow == Follow.RESULT) set("change") { it.copy(follow = Follow.PICK, result = null) }
            Ev.StopBeat -> if (s.beatRunning) cancelBeat("stop")
            is Ev.SetLang -> {
                val p = s.prefs.copy(lang = e.lang)
                savePrefs(p)
                set("lang") { it.copy(prefs = p) }
            }
            is Ev.Reduced -> {
                val p = s.prefs.copy(reducedMotion = e.on)
                savePrefs(p)
                set("rm") { it.copy(prefs = p) }
            }
            Ev.Replace -> if (!s.beatRunning) {
                set("replace") { it.copy(confirm = Confirm.NONE, howTo = false) }
                sceneHooks?.startPlacing(true)
            }
            Ev.Recall -> io.embodit.muyufish.ui.window.WindowCtl.recall("settings")
            Ev.AskQuit -> if (s.tab == Tab.SETTINGS) set("quit?") { it.copy(confirm = Confirm.QUIT, howTo = false) }
            Ev.CancelQuit -> if (s.confirm == Confirm.QUIT) set("cancel") { it.copy(confirm = Confirm.NONE) }
            Ev.ConfirmQuit -> if (s.confirm == Confirm.QUIT) quit()
            Ev.TagTap -> {
                io.embodit.muyufish.ui.window.WindowCtl.reopen("tag")
                set("tag") { it.copy(tab = Tab.TAP, confirm = Confirm.NONE, howTo = false) }
            }
            is Ev.Background -> if (e.on) {
                if (s.beatRunning) cancelBeat("background")
                store?.saveCounts(tally.today, tally.total, tally.day, SystemClock.elapsedRealtime(), force = true)
                audio?.pause()
            } else {
                audio?.resume()
                if (tally.rollTo(today())) set("newday") { it.copy(today = 0) }
            }
            is Ev.WindowClosed -> {
                if (e.closed) {
                    if (s.beatRunning) cancelBeat("window")
                    if (s.confirm != Confirm.NONE) set("cancel") { it.copy(confirm = Confirm.NONE) }
                    if (s.welcome) {
                        markWelcomeSeen()
                        set("welcome seen") { it.copy(welcome = false) }
                    }
                }
                set("window") { it.copy(windowOpen = !e.closed) }
            }
            is Ev.Turn -> if (s.place == PlaceMode.PLACING) sceneHooks?.turn(e.deg)
            Ev.PlaceHere -> if (s.place == PlaceMode.PLACING) sceneHooks?.placeHere()
            Ev.PutBack -> if (s.place == PlaceMode.PLACING && s.canPutBack) sceneHooks?.putBack()
        }
    }

    private fun markWelcomeSeen() {
        val s = state.value
        if (s.prefs.firstRunDone) return
        val p = s.prefs.copy(firstRunDone = true)
        store?.save(p)
        set("first run done") { it.copy(prefs = p) }
    }

    // ============================================================================================ strikes

    /** What a strike did (the scene animates from it). */
    data class Outcome(val counted: Boolean, val sounded: Boolean, val big: Boolean, val hit: BeatHit?)

    /**
     * One strike from any input (mallet, hand, controller, tap, lamp, debug, beat inject): sound, count, floating text,
     * and the beat judge when a run is going. [atNs] = when it happened (elapsedRealtimeNanos) — the judge's time.
     */
    fun onStrike(timbre: Timbre, zone: Zone, velocity: Float, source: String, atNs: Long = SystemClock.elapsedRealtimeNanos(), sampleNanoTime: Long = System.nanoTime()): Outcome {
        val s = state.value
        if (!s.built) return Outcome(false, false, false, null)
        val sounded = audio?.strike(timbre, zone, velocity, sampleNanoTime, source) ?: false
        val nowMs = atNs / 1_000_000L
        val big = tally.hit(nowMs, today(), allowBig = !s.beatRunning)
        store?.saveCounts(tally.today, tally.total, tally.day, SystemClock.elapsedRealtime())
        var hit: BeatHit? = null
        val run = beat
        if (run != null && s.beatRunning) {
            val t = run.timeMs(atNs)
            hit = run.judge.strike(t)
            MuLog.i("MU/BEAT strike t=$t hit=$hit m=${"%.1f".format(run.judge.median)}")
        }
        val req: FloatReq =
            when (hit) {
                is BeatHit.Matched -> FloatReq.Judge(if (hit.mark == Mark.GOOD) 0 else if (hit.e < 0) -1 else 1)
                else -> {
                    val line = io.embodit.muyufish.domain.FloatPool.fixedLine(s.prefs.floatText) ?: linePick.next()
                    val fast = nowMs - lastStrikeMs <= io.embodit.muyufish.domain.ComboTag.FAST_GAP_MS
                    fastCombo = if (fast) fastCombo + 1 else 1
                    val tag = fastCombo.takeIf { !s.beatRunning && io.embodit.muyufish.domain.ComboTag.shows(it) }
                    FloatReq.Text(line, big, io.embodit.muyufish.domain.Looks.next(rnd, tintPick, fastCombo), tag)
                }
            }
        lastStrikeMs = nowMs
        val milestone = hit !is BeatHit.Matched && io.embodit.muyufish.domain.Milestones.hit(tally.today)
        // v0.1.2 (QA #2 q2-2): a milestone tap shows only the milestone, never its normal +1 on top
        if (!milestone && floats.size < 12) floats.addLast(req)
        if (milestone) {
            milestoneAtMs = android.os.SystemClock.elapsedRealtime()
            milestoneGrand = io.embodit.muyufish.domain.Milestones.grand(tally.today)
            floats.addLast(FloatReq.Milestone(tally.today))
            MuLog.i("MU/MILESTONE today=${tally.today} grand=$milestoneGrand")
        }
        val wasWelcome = s.welcome
        if (wasWelcome) markWelcomeSeen()
        set("strike") {
            it.copy(
                today = tally.today,
                total = tally.total,
                welcome = false,
                marks = if (hit is BeatHit.Matched && run != null) run.judge.marks.toList() else it.marks,
            )
        }
        MuLog.i("MU/STRIKE zone=${zone.id} v=${"%.2f".format(velocity)} src=$source sounded=$sounded big=$big today=${tally.today} total=${tally.total}")
        return Outcome(true, sounded, big, hit)
    }

    private val rnd = kotlin.random.Random(System.nanoTime())
    private val linePick = io.embodit.muyufish.domain.NoRepeat(io.embodit.muyufish.domain.FloatPool.SIZE, rnd)
    private val tintPick = io.embodit.muyufish.domain.NoRepeat(io.embodit.muyufish.domain.Looks.TINTS, rnd)
    private var lastStrikeMs = Long.MIN_VALUE / 2
    private var fastCombo = 0

    /** When the last milestone happened (the scene flashes the lamp / spot and grows a ring for ~1 s). */
    var milestoneAtMs = 0L
        private set
    var milestoneGrand = false
        private set

    /** Debug `combo 9`. */
    fun setCombo(n: Int) = tally.setCombo(n, SystemClock.elapsedRealtimeNanos() / 1_000_000L)

    /** Debug `count <today> <total>` and `newday`. */
    fun setCounts(today: Int, total: Int, day: String = today()) {
        tally.today = today
        tally.total = total
        tally.day = day
        store?.saveCounts(today, total, day, 0L, force = true)
        if (tally.rollTo(today())) store?.saveCounts(0, total, tally.day, 0L, force = true)
        set("count") { it.copy(today = tally.today, total = tally.total) }
    }

    fun setBest(bpm: Int, score: Int) {
        store?.saveBest(bpm, score)
        set("best") { it.copy(best = store?.best() ?: it.best) }
    }

    // ============================================================================================ beat runs

    /**
     * A running beat: beat 0 at [t0Ns] (elapsedRealtimeNanos). Virtual runs (debug `beat inject`) carry their own clock
     * [vclockMs] and a list of strike times; [holdMs] stops the virtual clock at a beat until `beat resume`.
     */
    class BeatRun(val bpm: Int, val t0Ns: Long, val virtual: Boolean) {
        val judge = BeatJudge(bpm)
        var vclockMs: Long = -judge.beatTime(BeatJudge.COUNT_IN).let { it }
        val queue = ArrayDeque<Long>()
        var holdMs: Long? = null
        var lastTickBeat = Int.MIN_VALUE

        fun timeMs(atNs: Long): Long = if (virtual) vclockMs else Math.floorDiv(atNs - t0Ns, 1_000_000L)

        fun nowMs(nowNs: Long): Long = if (virtual) vclockMs else Math.floorDiv(nowNs - t0Ns, 1_000_000L)
    }

    var beat: BeatRun? = null
        private set

    /** Debug `beat hold <k|cN>` for the next inject. */
    var pendingHold: String? = null

    private var previewStartNs = 0L
    private var previewUntilNs = 0L
    private var resultAtNs = 0L

    private fun startBeat(bpm: Int, virtualTimes: List<Long>?) {
        val now = SystemClock.elapsedRealtimeNanos()
        val period = 60_000_000_000L / bpm
        val run = BeatRun(bpm, now + LEAD_NS + BeatJudge.COUNT_IN * period, virtualTimes != null)
        if (virtualTimes != null) {
            run.queue.addAll(virtualTimes)
            run.vclockMs = -BeatJudge(bpm).beatTime(BeatJudge.COUNT_IN) - 1
            pendingHold?.let { h ->
                val k = if (h.startsWith("c")) (h.drop(1).toIntOrNull() ?: 1) - 5 else h.toIntOrNull() ?: 0
                run.holdMs = run.judge.beatTime(k)
            }
            pendingHold = null
        }
        beat = run
        sceneHooks?.beatStarted()
        set("beat start") { it.copy(tab = Tab.FOLLOW, follow = Follow.COUNTIN, result = null, newBest = false, beatShown = 1, marks = List(BeatJudge.BEATS) { null }, confirm = Confirm.NONE, welcome = false) }
        MuLog.i("MU/BEAT start bpm=$bpm virtual=${virtualTimes != null} strikes=${virtualTimes?.size} hold=${run.holdMs}")
        if (run.virtual) stepBeat(now)
    }

    /** Debug `beat inject <bpm> <list>`: same judge, virtual clock (design `beatMode.injectGrammar`). */
    fun inject(bpm: Int, tokens: List<String>) {
        val b = if (bpm in BeatJudge.TEMPOS) bpm else 60
        if (state.value.beatRunning) cancelBeat("inject")
        val p = state.value.prefs.copy(lastTempo = b)
        savePrefs(p)
        set("tempo") { it.copy(prefs = p) }
        startBeat(b, BeatInject.parse(b, tokens))
    }

    /** Debug `beat start <bpm>`: a real-time run (for a person tapping along). */
    fun beatStart(bpm: Int) {
        if (state.value.beatRunning) cancelBeat("restart")
        val p = state.value.prefs.copy(lastTempo = if (bpm in BeatJudge.TEMPOS) bpm else 60)
        savePrefs(p)
        set("tempo") { it.copy(prefs = p) }
        startBeat(p.lastTempo, null)
    }

    fun resumeHold() {
        val run = beat ?: return
        run.holdMs = null
        stepBeat(SystemClock.elapsedRealtimeNanos())
    }

    fun cancelBeat(why: String) {
        if (beat == null && !state.value.beatRunning) return
        beat = null
        MuLog.i("MU/BEAT cancel $why (nothing saved)")
        set("beat cancel $why") { it.copy(follow = Follow.PICK, beatShown = 0, marks = List(BeatJudge.BEATS) { null }) }
    }

    /**
     * One frame of the running beat (the wall clock or the virtual clock): count-in ticks, the beat shown, virtual
     * strikes, the end. Never frame-counted (D55).
     */
    fun stepBeat(nowNs: Long) {
        val run = beat ?: return
        if (run.virtual) {
            val hold = run.holdMs
            val end = run.judge.endMs
            while (run.queue.isNotEmpty()) {
                val t = run.queue.first()
                val k = kotlin.math.floor(t / run.judge.periodMs + 0.5).toLong()
                val beatT = run.judge.beatTime(k.toInt())
                if (hold != null && beatT > hold) break
                run.queue.removeFirst()
                run.vclockMs = t
                onStrike(state.value.prefs.timbre, Zone.CENTER, 0.8f, "inject", run.t0Ns + t * 1_000_000L)
            }
            run.vclockMs = hold ?: end
            ticks(run)
            showBeat(run)
            if (hold == null) finishBeat(run)
            return
        }
        ticks(run)
        showBeat(run)
        if (run.nowMs(nowNs) >= run.judge.endMs) finishBeat(run)
    }

    private fun ticks(run: BeatRun) {
        val t = run.nowMs(SystemClock.elapsedRealtimeNanos())
        val k = kotlin.math.floor(t / run.judge.periodMs).toInt()
        if (k != run.lastTickBeat && k in -BeatJudge.COUNT_IN..-1 && t >= run.judge.beatTime(k)) {
            run.lastTickBeat = k
            if (!run.virtual) audio?.tick()
        }
    }

    private fun showBeat(run: BeatRun) {
        val t = run.nowMs(SystemClock.elapsedRealtimeNanos())
        val k = kotlin.math.floor(t / run.judge.periodMs + 1e-6).toInt()
        val follow = if (k < 0) Follow.COUNTIN else Follow.FOLLOWING
        val shown = if (k < 0) (k + BeatJudge.COUNT_IN + 1).coerceIn(1, 4) else (k + 1).coerceIn(1, BeatJudge.BEATS)
        val s = state.value
        if (s.follow != follow || s.beatShown != shown) set("beat") { it.copy(follow = follow, beatShown = shown) }
    }

    private fun finishBeat(run: BeatRun) {
        val r = run.judge.finish()
        beat = null
        val old = state.value.best[r.bpm]
        val newBest = r.score > (old ?: 0)
        if (newBest) store?.saveBest(r.bpm, r.score)
        store?.saveLastResult(r)
        resultAtNs = SystemClock.elapsedRealtimeNanos()
        if (!run.virtual) {
            audio?.tick()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ audio?.tick() }, 120)
        }
        floats.addLast(FloatReq.Score(r.score))
        MuLog.i("MU/BEAT result bpm=${r.bpm} score=${r.score} good=${r.good} near=${r.near} off=${r.off} extra=${r.extra} offset=${r.offsetMs} streak=${r.longestGood} newBest=$newBest")
        set("beat result") { it.copy(follow = Follow.RESULT, result = r, lastResult = r, newBest = newBest, best = store?.best() ?: it.best, marks = run.judge.marks.toList()) }
    }

    /**
     * The lamp's brightness now (0…1; design `beatMode.lamp`): count-in and following — full on each beat, 180 ms ease
     * out; result — on for 2 s; Rhythm page — 20 % standby, a quiet 2-blink preview after picking a speed; else off.
     * Returns brightness and the lamp's 1.0–1.06 scale pulse.
     */
    fun lamp(nowNs: Long): Pair<Float, Float> {
        val s = state.value
        val run = beat
        if (run != null && s.beatRunning) {
            val t = run.nowMs(nowNs).toDouble()
            val k = kotlin.math.floor(t / run.judge.periodMs + 1e-6).toInt()
            val since = t - run.judge.beatTime(k)
            if (k >= -BeatJudge.COUNT_IN && since >= 0) {
                val held = run.virtual && run.holdMs != null
                val a = if (held) 1f else (1f - (since / 180.0).toFloat()).coerceIn(0f, 1f)
                val e = a * a * (3 - 2 * a)
                val pulse = if (since < 120) 1f + 0.06f * kotlin.math.sin((since / 120.0 * Math.PI)).toFloat() else 1f
                return Pair(0.2f + 0.8f * e, if (s.prefs.reducedMotion) 1f else pulse)
            }
            return Pair(0.2f, 1f)
        }
        if (s.follow == Follow.RESULT && nowNs - resultAtNs < 2_000_000_000L) return Pair(1f, 1f)
        if (nowNs < previewUntilNs) {
            val period = 60_000_000_000L / s.prefs.lastTempo
            val since = (nowNs - previewStartNs) % period
            val a = (1f - since / 180e6f).coerceIn(0f, 1f)
            return Pair(0.2f + 0.5f * a, 1f)
        }
        return if (s.tab == Tab.FOLLOW) Pair(0.2f, 1f) else Pair(0f, 1f)
    }

    private fun quit() {
        MuLog.i("MU/STATE quit")
        beat = null
        store?.saveCounts(tally.today, tally.total, tally.day, SystemClock.elapsedRealtime(), force = true)
        runCatching { sceneHooks?.releaseAll() }
        audio?.release()
        audio = null
        io.embodit.muyufish.ui.window.WindowCtl.quit(activity)
    }

    /** Lead time before the first count-in beat after [开始]. */
    private const val LEAD_NS = 600_000_000L
}
