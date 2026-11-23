package io.embodit.muyufish.ui.window

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import io.embodit.muyufish.R
import io.embodit.muyufish.domain.BeatJudge
import io.embodit.muyufish.domain.BeatResult
import io.embodit.muyufish.domain.Mark
import io.embodit.muyufish.domain.Timbre
import io.embodit.muyufish.platform.BackKeys
import io.embodit.muyufish.platform.Lang
import io.embodit.muyufish.platform.MuLog
import io.embodit.muyufish.ui.Confirm
import io.embodit.muyufish.ui.Ev
import io.embodit.muyufish.ui.Follow
import io.embodit.muyufish.ui.MuController
import io.embodit.muyufish.ui.PlaceMode
import io.embodit.muyufish.ui.Tab
import io.embodit.muyufish.ui.UiState
import io.embodit.muyufish.ui.components.GAP
import io.embodit.muyufish.ui.components.Key
import io.embodit.muyufish.ui.components.KeyKind
import io.embodit.muyufish.ui.components.LocalGzResources
import io.embodit.muyufish.ui.components.Segments
import io.embodit.muyufish.ui.components.SwitchRow
import io.embodit.muyufish.ui.components.EvenSpaced
import io.embodit.muyufish.ui.components.fits
import io.embodit.muyufish.ui.components.localizedResources
import io.embodit.muyufish.ui.components.rs
import io.embodit.muyufish.ui.debug.LocalProbePanel
import io.embodit.muyufish.ui.debug.probe
import io.embodit.muyufish.ui.theme.MuColors
import io.embodit.muyufish.ui.theme.MuTheme
import io.embodit.muyufish.ui.theme.MuType

/** Window size, dp (design `container.controlWindow`: 560 × 680, fixed). */
object WindowSize {
    const val W = 560f
    const val H = 680f
}

/** The control window (design `panels.control`): native TabBar 敲 / 跟拍 / 设置; the placing card while placing. */
@Composable
fun MuWindow() {
    val context = LocalContext.current
    val state by MuController.state.collectAsStateWithLifecycle()
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> WindowCtl.onLifecycle(e.name) }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(Unit) { BackKeys.sweep("window") }
    val converter = com.pico.spatial.ui.platform.LocalPhysicalLengthConverter.current
    LaunchedEffect(converter) {
        runCatching { converter.dpToLength(1000.dp, com.pico.spatial.ui.platform.LengthUnit.Meters) / 1000f }.getOrNull()?.takeIf { it in 0.0002f..0.005f }?.let {
            WindowCtl.dpM = it
            MuLog.i(MuLog.f("WINDOW dp=%.5f m (%.2f x %.2f m)", it, WindowSize.W * it, WindowSize.H * it))
        }
    }
    val resources = remember(state.prefs.lang, context) { localizedResources(context, state.prefs.lang) }
    CompositionLocalProvider(LocalGzResources provides resources, LocalProbePanel provides "window") {
        MuTheme {
            // D60: BACK / B at the window root go to the one handler; A / X / Y / ENTER / DPAD_CENTER are eaten
            val root =
                Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                    val n = e.nativeKeyEvent
                    if (BackKeys.route(n, "window")) true else n.keyCode in EATEN
                }
            Box(root) {
                val placing = state.place == PlaceMode.PLACING
                val tabs =
                    if (!state.built || placing || !state.placedOnce) null
                    else listOf(
                        TabItem(Tab.TAP.id, rs(R.string.tab_tap), R.drawable.ic_music_note),
                        TabItem(Tab.FOLLOW.id, rs(R.string.tab_follow), R.drawable.ic_timer),
                        TabItem(Tab.SETTINGS.id, rs(R.string.tab_settings), R.drawable.ic_settings),
                    )
                MainWindow(
                    tabs = tabs,
                    current = state.tab.id,
                    onSelect = { id -> BackKeys.sweep("tab"); ev(Ev.GoTab(Tab.entries.first { it.id == id })) },
                ) {
                    when {
                        !state.built || (!placing && !state.placedOnce) -> LoadingPage()
                        placing -> PlacingPage(state)
                        state.tab == Tab.TAP && state.welcome -> WelcomePage()
                        state.tab == Tab.TAP -> TapPage(state)
                        state.tab == Tab.FOLLOW -> FollowPage(state)
                        else -> SettingsPage(state)
                    }
                }
            }
        }
    }
}

private val EATEN = setOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER)

private val ev: (Ev) -> Unit = MuController::onEvent

/** D60: window controls never take focus (a controller A / B never lands on [退出]). */
private fun Modifier.noFocus(): Modifier = this.focusProperties { canFocus = false }

@Composable
private fun Title(text: String, name: String, big: Boolean = false) {
    Text(text, style = if (big) MuType.titleLarge else MuType.title, color = PicoTheme.colorScheme.labelPrimary, maxLines = 2, modifier = Modifier.probe(name), onTextLayout = fits("title/$name"))
}

@Composable
private fun Body(text: String, name: String, lines: Int = 2, small: Boolean = false, align: TextAlign = TextAlign.Start, dim: Boolean = false) {
    Text(
        text,
        style = if (small) MuType.label else MuType.bodySmall,
        color = if (dim) PicoTheme.colorScheme.labelSecondary else PicoTheme.colorScheme.labelPrimary,
        maxLines = lines,
        textAlign = align,
        modifier = Modifier.fillMaxWidth().probe(name),
        onTextLayout = fits("text/$name"),
    )
}

@Composable
private fun Content(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = EvenSpaced, content = content)
}

// ================================================================================================ S00 / placing / S01

@Composable
private fun LoadingPage() {
    Content { Title(rs(R.string.loading), "loading", big = true) }
}

/** Full Space placing (user 2026-11-22): one press places, the window is the plate; turning with the stick or the keys. */
@Composable
private fun PlacingPage(state: UiState) {
    Content {
        Title(rs(R.string.place_title), "place_title")
        Body(rs(if (state.e3) R.string.place_e3 else R.string.place_line), "place_line")
        Body(rs(R.string.place_stick), "place_stick", lines = 1, dim = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
            Key(rs(R.string.turn_left), "place_left", icon = R.drawable.ic_rotate_left, modifier = Modifier.weight(1f).noFocus()) { ev(Ev.Turn(15f)) }
            Key(rs(R.string.turn_right), "place_right", icon = R.drawable.ic_rotate_right, modifier = Modifier.weight(1f).noFocus()) { ev(Ev.Turn(-15f)) }
        }
        Key(rs(R.string.place_here), "place_here", KeyKind.PRIMARY, icon = R.drawable.ic_check, modifier = Modifier.fillMaxWidth().noFocus(), height = 72.dp) { ev(Ev.PlaceHere) }
        if (state.canPutBack) Key(rs(R.string.put_back), "place_back", icon = R.drawable.ic_replay, modifier = Modifier.fillMaxWidth().noFocus()) { ev(Ev.PutBack) }
    }
}

/** S01: three lines + a note + [知道了] (design `panels.welcome`). */
@Composable
private fun WelcomePage() {
    Content {
        Title(rs(R.string.welcome_title), "welcome_title")
        listOf(R.drawable.ic_touch_app to R.string.welcome_1, R.drawable.ic_music_note to R.string.welcome_2, R.drawable.ic_timer to R.string.welcome_3).forEachIndexed { i, (icon, line) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(painter = painterResource(icon), contentDescription = null, modifier = Modifier.size(30.dp), tint = PicoTheme.colorScheme.labelPrimary)
                Text(rs(line), style = MuType.body, color = PicoTheme.colorScheme.labelPrimary, maxLines = 2, modifier = Modifier.weight(1f).probe("welcome_$i"), onTextLayout = fits("welcome/$i"))
            }
        }
        Body(rs(R.string.welcome_note), "welcome_note", lines = 3, small = true, dim = true)
        Key(rs(R.string.welcome_ok), "welcome_ok", KeyKind.PRIMARY, icon = R.drawable.ic_check, modifier = Modifier.fillMaxWidth().noFocus(), height = 72.dp) { ev(Ev.WelcomeOk) }
    }
}

// ================================================================================================ S02 tap

/** 0 = rotate through the whole pool (default, v0.1.1); 1…5 = one fixed line (FloatPool.fixedLine). */
private val TEXTS = listOf(R.string.text_rotate, R.string.text_merit, R.string.text_worry, R.string.text_luck, R.string.text_stress, R.string.text_peace)

@Composable
private fun TapPage(state: UiState) {
    val asking = state.confirm == Confirm.RESET
    Content {
        if (state.handsLost) Body(rs(R.string.hands_lost), "hands_lost", dim = true)
        Column(Modifier.fillMaxWidth()) {
            Title(rs(R.string.tap_today, state.today), "tap_today", big = true)
            Body(rs(R.string.tap_total, state.total), "tap_total", lines = 1, dim = true)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Body(rs(R.string.tap_text_label), "tap_text_label", lines = 1, small = true)
            for (row in 0..1) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                    for (c in 0..2) {
                        val i = row * 3 + c
                        val sel = state.prefs.floatText == i
                        Key(rs(TEXTS[i]), "text_$i", if (sel) KeyKind.PRIMARY else KeyKind.NORMAL, modifier = Modifier.weight(1f).semantics { stateDescription = if (sel) "selected" else "" }.noFocus()) { ev(Ev.PickText(i)) }
                    }
                }
            }
        }
        TimbreRow(state)
        VolumeRow(state)
        if (!asking) {
            Key(rs(R.string.reset), "tap_reset", icon = R.drawable.ic_restart_alt, enabled = state.today > 0, modifier = Modifier.fillMaxWidth().noFocus()) { ev(Ev.AskReset) }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GAP)) {
                Text(rs(R.string.reset_ask, state.today), style = MuType.bodySmall, color = PicoTheme.colorScheme.labelPrimary, maxLines = 2, modifier = Modifier.weight(1f).probe("reset_ask"), onTextLayout = fits("tap/reset_ask"))
                Key(rs(R.string.reset_no), "reset_no", modifier = Modifier.width(120.dp).noFocus()) { ev(Ev.CancelReset) }
                Key(rs(R.string.reset_yes), "reset_yes", KeyKind.DANGER, modifier = Modifier.width(120.dp).noFocus()) { ev(Ev.ConfirmReset) }
            }
        }
    }
}

@Composable
private fun TimbreRow(state: UiState) {
    val locked = state.beatRunning
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Body(rs(R.string.tap_timbre_label) + if (locked) " · " + rs(R.string.timbre_locked) else "", "tap_timbre_label", lines = 1, small = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
            listOf(Timbre.SMALL to R.string.timbre_small, Timbre.MID to R.string.timbre_mid, Timbre.LARGE to R.string.timbre_large).forEach { (t, label) ->
                val sel = state.prefs.timbre == t
                Key(rs(label), "timbre_${t.id}", if (sel) KeyKind.PRIMARY else KeyKind.NORMAL, enabled = !locked, modifier = Modifier.weight(1f).noFocus()) { ev(Ev.PickTimbre(t)) }
            }
        }
    }
}

/** [静音] ↔ [开声音] + 低 / 中 / 高 (design: always in sight on the tap page, D15; also the first settings item). */
@Composable
private fun VolumeRow(state: UiState) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GAP)) {
        MuteKey(state, Modifier.width(176.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Segments(listOf(1 to rs(R.string.vol_low), 2 to rs(R.string.vol_mid), 3 to rs(R.string.vol_high)), state.prefs.volumeStep, "vol", itemWidth = 88) { ev(Ev.SetVolume(it)) }
        }
    }
}

@Composable
private fun MuteKey(state: UiState, modifier: Modifier) {
    val muted = state.prefs.muted
    Key(
        text = rs(if (muted) R.string.mute_off else R.string.mute_on),
        name = "mute",
        kind = if (muted) KeyKind.PRIMARY else KeyKind.NORMAL,
        icon = if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up,
        modifier = modifier.semantics { stateDescription = if (muted) "muted" else "sound on" }.noFocus(),
    ) { ev(Ev.MuteToggle) }
}

// ================================================================================================ S03–S06 rhythm

@Composable
private fun FollowPage(state: UiState) {
    when (state.follow) {
        Follow.PICK -> PickSpeed(state)
        Follow.COUNTIN, Follow.FOLLOWING -> Following(state)
        Follow.RESULT -> ResultCard(state)
    }
}

@Composable
private fun PickSpeed(state: UiState) {
    Content {
        Body(rs(R.string.follow_intro), "follow_intro")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Body(rs(R.string.follow_speed_label), "follow_speed_label", lines = 1, small = true)
            listOf(60 to R.string.speed_60, 90 to R.string.speed_90, 120 to R.string.speed_120).forEach { (bpm, label) ->
                val sel = state.prefs.lastTempo == bpm
                val best = state.best[bpm]
                val bestText = if (best != null) rs(R.string.speed_best, best) else rs(R.string.speed_none)
                Key(rs(label) + "   " + bestText, "speed_$bpm", if (sel) KeyKind.PRIMARY else KeyKind.NORMAL, modifier = Modifier.fillMaxWidth().noFocus()) { ev(Ev.PickTempo(bpm)) }
            }
        }
        Key(rs(R.string.follow_start), "follow_start", KeyKind.PRIMARY, icon = R.drawable.ic_play_arrow, modifier = Modifier.fillMaxWidth().noFocus(), height = 72.dp) { ev(Ev.StartBeat) }
        LastCard(state.lastResult)
    }
}

@Composable
private fun LastCard(r: BeatResult?) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MuColors.CardFill).heightIn(min = 72.dp), verticalArrangement = Arrangement.Center) {
        Spacer(Modifier.height(10.dp))
        Text(rs(R.string.follow_last), style = MuType.label, color = MuColors.CardInkDim, maxLines = 1, modifier = Modifier.padding16().probe("last_label"), onTextLayout = fits("follow/last_label"))
        val line = if (r == null) rs(R.string.follow_no_last) else rs(R.string.follow_last_fmt, rs(TIERS[r.tier]), r.score)
        Text(line, style = MuType.bodySmall, color = MuColors.CardInk, maxLines = 2, modifier = Modifier.padding16().probe("last_line"), onTextLayout = fits("follow/last_line"))
        Spacer(Modifier.height(10.dp))
    }
}

private fun Modifier.padding16(): Modifier = this.padding(horizontal = 16.dp)

private val TIERS = listOf(R.string.tier_0, R.string.tier_1, R.string.tier_2, R.string.tier_3)
private val SLOGANS = listOf(R.string.tier_0_s, R.string.tier_1_s, R.string.tier_2_s, R.string.tier_3_s)

@Composable
private fun Following(state: UiState) {
    val countIn = state.follow == Follow.COUNTIN
    Content {
        if (countIn) {
            Title(rs(R.string.follow_count_in), "follow_countin", big = true)
            Body(rs(R.string.follow_count_in_tip), "follow_countin_tip")
        } else {
            Title(rs(R.string.follow_beat, state.beatShown), "follow_beat", big = true)
        }
        BeatGrid(state.marks, if (countIn) -1 else state.beatShown - 1)
        Counts(state.marks)
        if (!countIn) Body(rs(R.string.follow_tip), "follow_tip")
        Key(rs(R.string.follow_stop), "follow_stop", icon = R.drawable.ic_stop, modifier = Modifier.fillMaxWidth().noFocus()) { ev(Ev.StopBeat) }
    }
}

/** 32 cells, 4 × 8 (design `judge.grid`): on it = filled, close = half, off = outline, not yet = empty. */
@Composable
private fun BeatGrid(marks: List<Mark?>, current: Int) {
    Column(Modifier.fillMaxWidth().probe("beat_grid"), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        for (r in 0 until 4) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (c in 0 until 8) {
                    val k = r * 8 + c
                    val m = marks.getOrNull(k)
                    val shape = RoundedCornerShape(6.dp)
                    var mod = Modifier.size(28.dp).clip(shape)
                    mod = when (m) {
                        Mark.GOOD -> mod.background(MuColors.GridGood)
                        Mark.NEAR -> mod.background(MuColors.GridEmpty).border(3.dp, MuColors.GridGood, shape).then(Modifier.background(Color.Transparent))
                        Mark.OFF -> mod.border(3.dp, MuColors.CardInkDim, shape)
                        null -> mod.background(MuColors.GridEmpty)
                    }
                    if (k == current) mod = mod.border(2.dp, PicoTheme.colorScheme.labelPrimary, shape)
                    Box(mod, contentAlignment = Alignment.BottomCenter) {
                        if (m == Mark.NEAR) Box(Modifier.fillMaxWidth().height(14.dp).background(MuColors.GridGood))
                    }
                }
            }
        }
    }
}

@Composable
private fun Counts(marks: List<Mark?>) {
    val good = marks.count { it == Mark.GOOD }
    val near = marks.count { it == Mark.NEAR }
    val off = marks.count { it == Mark.OFF }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
        listOf(R.string.count_good to good, R.string.count_near to near, R.string.count_off to off).forEachIndexed { i, (label, n) ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(MuColors.CardFill).heightIn(min = 72.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("$n", style = MuType.title, color = MuColors.CardInk, maxLines = 1, modifier = Modifier.probe("count_$i"), onTextLayout = fits("count/$i"))
                Text(rs(label), style = MuType.label, color = MuColors.CardInkDim, maxLines = 1, onTextLayout = fits("count/$i/label"))
            }
        }
    }
}

@Composable
private fun ResultCard(state: UiState) {
    val r = state.result ?: return PickSpeed(state)
    Content {
        Column(Modifier.fillMaxWidth()) {
            Title(rs(TIERS[r.tier]), "result_tier", big = true)
            Body(rs(SLOGANS[r.tier]), "result_slogan", lines = 1)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(rs(R.string.result_score), style = MuType.body, color = PicoTheme.colorScheme.labelSecondary, maxLines = 1, onTextLayout = fits("result/score_label"))
            Text("${r.score}", style = MuType.titleLarge, color = PicoTheme.colorScheme.labelPrimary, maxLines = 1, modifier = Modifier.probe("result_score"), onTextLayout = fits("result/score"))
            if (state.newBest) Text(rs(R.string.result_new_best), style = MuType.body, color = MuColors.Warning, maxLines = 1, modifier = Modifier.probe("result_new_best"), onTextLayout = fits("result/new_best"))
        }
        Counts(state.marks)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val off = r.offsetMs
            val offLine = when {
                kotlin.math.abs(off) < 20 -> rs(R.string.result_on_time)
                off > 0 -> rs(R.string.result_late, off)
                else -> rs(R.string.result_early, -off)
            }
            Body(offLine, "result_offset", lines = 1)
            Body(rs(R.string.result_streak, r.longestGood), "result_streak", lines = 1)
            Body(rs(R.string.result_best, state.best[r.bpm] ?: r.score), "result_best", lines = 1)
        }
        Body(rs(R.string.result_small), "result_small", small = true, dim = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
            Key(rs(R.string.result_again), "result_again", KeyKind.PRIMARY, icon = R.drawable.ic_replay, modifier = Modifier.weight(1f).noFocus()) { ev(Ev.Again) }
            Key(rs(R.string.result_change), "result_change", icon = R.drawable.ic_timer, modifier = Modifier.weight(1f).noFocus()) { ev(Ev.ChangeSpeed) }
        }
    }
}

// ================================================================================================ S07 / S08 settings

@Composable
private fun SettingsPage(state: UiState) {
    if (state.howTo) return HowToPage()
    val asking = state.confirm == Confirm.QUIT
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = EvenSpaced) {
            // the first item: sound on / off (brief 2026-11-22「静音放在设置页第一项」)
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GAP)) {
                Text(rs(R.string.set_mute), style = MuType.bodySmall, color = PicoTheme.colorScheme.labelPrimary, maxLines = 1, modifier = Modifier.weight(1f).probe("set_mute_label"), onTextLayout = fits("settings/mute"))
                MuteKey(state, Modifier.width(200.dp))
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GAP)) {
                Text(rs(R.string.set_lang), style = MuType.bodySmall, color = PicoTheme.colorScheme.labelPrimary, maxLines = 1, modifier = Modifier.weight(1f).probe("set_lang_label"), onTextLayout = fits("settings/lang"))
                Segments(listOf(Lang.SYSTEM to rs(R.string.lang_system), Lang.ZH to rs(R.string.lang_zh), Lang.EN to rs(R.string.lang_en)), state.prefs.lang, "lang", itemWidth = 96, enabled = !asking) { ev(Ev.SetLang(it)) }
            }
            SwitchRow(rs(R.string.set_rm), state.prefs.reducedMotion, "set_rm") { ev(Ev.Reduced(it)) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                Key(rs(R.string.set_howto), "set_howto", icon = R.drawable.ic_help, enabled = !asking, modifier = Modifier.weight(1f).noFocus()) { ev(Ev.HowTo(true)) }
                Key(rs(R.string.set_intro), "set_intro", icon = R.drawable.ic_info, enabled = !asking, modifier = Modifier.weight(1f).noFocus()) { ev(Ev.ShowWelcome) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                Key(rs(R.string.set_replace), "set_replace", icon = R.drawable.ic_open_with, enabled = !asking && !state.beatRunning, modifier = Modifier.weight(1f).noFocus()) { ev(Ev.Replace) }
                // D44 Full Space: the window comes back in front of you (close + open at the current gaze)
                Key(rs(R.string.set_recall), "set_recall", icon = R.drawable.ic_replay, enabled = !asking, modifier = Modifier.weight(1f).noFocus()) { ev(Ev.Recall) }
            }
            Body(rs(R.string.set_panel_tip), "set_panel_tip", small = true)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Body(rs(R.string.set_about, VERSION), "about", lines = 1, small = true, dim = true)
                Body(rs(R.string.set_about_small), "about_small", lines = 2, small = true, dim = true)
                Body(rs(R.string.set_about_source), "about_source", lines = 1, small = true, dim = true)
            }
        }
        Spacer(Modifier.height(12.dp))
        // [退出应用] fixed at the bottom of the first screen (D26 / gate exit-first-page); S08 opens in place
        if (!asking) {
            Key(rs(R.string.set_quit), "set_quit", KeyKind.DANGER, icon = R.drawable.ic_logout, modifier = Modifier.fillMaxWidth().noFocus()) { ev(Ev.AskQuit) }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GAP)) {
                Text(rs(R.string.quit_ask), style = MuType.body, color = PicoTheme.colorScheme.labelPrimary, maxLines = 2, modifier = Modifier.weight(1f).probe("quit_ask"), onTextLayout = fits("settings/quit_ask"))
                Key(rs(R.string.quit_no), "quit_no", modifier = Modifier.width(164.dp).noFocus()) { ev(Ev.CancelQuit) }
                Key(rs(R.string.quit_yes), "quit_yes", KeyKind.DANGER, modifier = Modifier.width(120.dp).noFocus()) { ev(Ev.ConfirmQuit) }
            }
        }
    }
}

private const val VERSION = "v0.1.2"

/** 怎么操作 (B19): one line per main action, hands and controller (strings how_to_*). */
@Composable
private fun HowToPage() {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(GAP)) {
            Key(rs(R.string.back), "howto_back", icon = R.drawable.ic_arrow_back, modifier = Modifier.noFocus()) { ev(Ev.HowTo(false)) }
            Text(rs(R.string.how_to_title), style = MuType.title, color = PicoTheme.colorScheme.labelPrimary, maxLines = 1, modifier = Modifier.probe("howto_title"), onTextLayout = fits("howto/title"))
        }
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = EvenSpaced) {
            listOf(
                Triple(R.drawable.ic_touch_app, R.string.how_to_tap_hand, R.string.how_to_tap_pad),
                Triple(R.drawable.ic_music_note, R.string.how_to_mallet_hand, R.string.how_to_mallet_pad),
                Triple(R.drawable.ic_open_with, R.string.how_to_move_hand, R.string.how_to_move_pad),
                Triple(R.drawable.ic_rotate_right, R.string.how_to_place_hand, R.string.how_to_place_pad),
                Triple(R.drawable.ic_timer, R.string.how_to_follow_hand, R.string.how_to_follow_pad),
            ).forEachIndexed { i, (icon, hand, pad) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(painter = painterResource(icon), contentDescription = null, modifier = Modifier.size(28.dp), tint = PicoTheme.colorScheme.labelPrimary)
                    Column(Modifier.weight(1f)) {
                        Text(rs(R.string.how_to_col_hand) + " · " + rs(hand), style = MuType.bodySmall, color = PicoTheme.colorScheme.labelPrimary, maxLines = 2, modifier = Modifier.probe("howto_$i"), onTextLayout = fits("howto/$i/hand"))
                        Text(rs(R.string.how_to_col_pad) + " · " + rs(pad), style = MuType.label, color = PicoTheme.colorScheme.labelSecondary, maxLines = 2, onTextLayout = fits("howto/$i/pad"))
                    }
                }
            }
        }
    }
}
