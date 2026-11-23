package io.embodit.muyufish.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import io.embodit.muyufish.domain.Target
import io.embodit.muyufish.domain.Timbre
import io.embodit.muyufish.domain.Zone
import io.embodit.muyufish.platform.Lang
import io.embodit.muyufish.platform.MuLog
import io.embodit.muyufish.platform.input.InputSource
import io.embodit.muyufish.ui.Confirm
import io.embodit.muyufish.ui.Ev
import io.embodit.muyufish.ui.Follow
import io.embodit.muyufish.ui.MuController
import io.embodit.muyufish.ui.Tab
import io.embodit.muyufish.ui.components.TextFit
import io.embodit.muyufish.ui.scene.ActiveScene
import io.embodit.muyufish.ui.window.PANEL_ID
import io.embodit.muyufish.ui.window.PANEL_TAG
import io.embodit.muyufish.ui.window.WindowCtl

/**
 * Debug builds only (design `stateModel.debug`):
 * `adb shell am broadcast -a io.embodit.muyufish.DEBUG -p io.embodit.muyufish --es cmd "<command words>"`.
 * Every command goes through the same entries as real input: taps → MuScene.tap (BoardInput's listener),
 * buttons → MuController.onEvent, beat inject → the same judge on a virtual clock. Bad words are logged, never thrown.
 * The list and the QA shot recipes: AGENTS.md.
 */
class DebugCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val cmd = intent.getStringExtra("cmd") ?: return
        main.post { runCatching { run(cmd.trim().split(Regex("\\s+")), intent) }.onFailure { MuLog.w("CMD $cmd failed: $it") } }
    }

    private fun run(w: List<String>, i: Intent) {
        val scene = ActiveScene.current
        val a1 = w.getOrNull(1)
        val a2 = w.getOrNull(2)
        MuLog.i("CMD ${w.joinToString(" ")}")
        when (w[0]) {
            "goto" -> goto(a1 ?: return)
            "strike" -> scene?.tap(when (a1) { "left" -> Target.ZONE_LEFT; "right" -> Target.ZONE_RIGHT; "lamp" -> Target.LAMP; else -> Target.ZONE_CENTER }, InputSource.UNKNOWN)
            "tap" -> scene?.tap(io.embodit.muyufish.domain.targetOf(a1 ?: return), InputSource.of(null))
            "swing" -> scene?.debugSwing(Zone.of(a1) ?: Zone.CENTER, a2 != "hand")
            "rest" -> scene?.debugRest(Zone.of(a1) ?: Zone.CENTER, a2?.toLongOrNull() ?: 3000L)
            "mallet" -> if (a1 == "up") scene?.tap(Target.MALLET, InputSource.UNKNOWN)
            "timbre" -> ev(Ev.PickTimbre(Timbre.of(a1)))
            "beat" -> beat(w.drop(1))
            "combo" -> MuController.setCombo(a1?.toIntOrNull() ?: 9)
            "count" -> MuController.setCounts(a1?.toIntOrNull() ?: 0, a2?.toIntOrNull() ?: 0)
            "newday" -> MuController.setCounts(MuController.state.value.today, MuController.state.value.total, java.time.LocalDate.now().minusDays(1).toString())
            "reset" -> ev(if (a1 == "cancel") Ev.CancelReset else Ev.AskReset)
            "best" -> MuController.setBest(a1?.toIntOrNull() ?: 60, a2?.toIntOrNull() ?: 0)
            "text" -> ev(Ev.PickText(a1?.toIntOrNull() ?: 0))
            "mute" -> if ((a1 == "on") != MuController.state.value.prefs.muted) ev(Ev.MuteToggle)
            "vol" -> ev(Ev.SetVolume(when (a1) { "low" -> 1; "mid" -> 2; else -> 3 }))
            "lang" -> ev(Ev.SetLang(when (a1) { "zh" -> Lang.ZH; "en" -> Lang.EN; else -> Lang.SYSTEM }))
            "reduced" -> ev(Ev.Reduced(a1 == "on"))
            "closepanel" -> WindowCtl.navigator?.closeWindowContainer(PANEL_ID, PANEL_TAG)
            "reopen" -> scene?.tap(Target.TAG, InputSource.UNKNOWN) ?: WindowCtl.reopen("debug")
            "window" -> if (a1 == "open") WindowCtl.openWindow("debug")
            "tab" -> ev(Ev.GoTab(Tab.entries.firstOrNull { it.id == a1 } ?: Tab.TAP))
            "quit" -> if (a1 == "ask") { ev(Ev.GoTab(Tab.SETTINGS)); ev(Ev.AskQuit) } else if (a1 == "yes") ev(Ev.ConfirmQuit) else ev(Ev.CancelQuit)
            "howto" -> { ev(Ev.GoTab(Tab.SETTINGS)); ev(Ev.HowTo(a1 != "off")) }
            "replace" -> ev(Ev.Replace)
            "place" -> scene?.debugPlace(a1?.toFloatOrNull() ?: 0f, a2?.toFloatOrNull() ?: -0.5f, w.getOrNull(3)?.toFloatOrNull())
            "placehere" -> ev(Ev.PlaceHere)
            "turn" -> ev(Ev.Turn(a1?.toFloatOrNull() ?: 15f))
            "move" -> scene?.debugMove(a1?.toFloatOrNull() ?: 0f, a2?.toFloatOrNull() ?: 0f)
            "stick" -> scene?.controllers?.debugStick(a1?.toFloatOrNull() ?: 1f, a2?.toLongOrNull() ?: 500L)
            "freeze" -> scene?.frozen = a1?.takeIf { it != "off" }
            "replay" -> replay(a1 ?: "input-log.txt")
            "fit" -> MuLog.i(TextFit.summary())
            "fitreset" -> TextFit.reset()
            "dump" -> MuLog.i(scene?.dump() ?: "DUMP no scene")
            else -> MuLog.w("CMD unknown: ${w[0]}")
        }
        @Suppress("UNUSED_VARIABLE") val unused = i
    }

    private fun ev(e: Ev) = MuController.onEvent(e)

    /** goto S00…S08 (design `stateModel.debug`): through the same events a person would use. */
    private fun goto(s: String) {
        val st = MuController.state.value
        if (st.beatRunning) MuController.cancelBeat("goto")
        if (st.confirm == Confirm.QUIT) ev(Ev.CancelQuit)
        if (st.confirm == Confirm.RESET) ev(Ev.CancelReset)
        when (s) {
            "S01" -> ev(Ev.ShowWelcome)
            "S02" -> { ev(Ev.GoTab(Tab.TAP)); if (MuController.state.value.welcome) ev(Ev.WelcomeOk) }
            "S03" -> { ev(Ev.GoTab(Tab.FOLLOW)); if (MuController.state.value.follow == Follow.RESULT) ev(Ev.ChangeSpeed) }
            "S04" -> { ev(Ev.GoTab(Tab.FOLLOW)); MuController.pendingHold = "c1"; MuController.inject(st.prefs.lastTempo, listOf("0x32")) }
            "S05" -> { ev(Ev.GoTab(Tab.FOLLOW)); MuController.pendingHold = "11"; MuController.inject(st.prefs.lastTempo, listOf("0x32")) }
            "S06" -> { ev(Ev.GoTab(Tab.FOLLOW)); MuController.inject(60, listOf("0x24", "missx8")) }
            "S07" -> { ev(Ev.GoTab(Tab.SETTINGS)); ev(Ev.HowTo(false)) }
            "S08" -> { ev(Ev.GoTab(Tab.SETTINGS)); ev(Ev.HowTo(false)); ev(Ev.AskQuit) }
            else -> MuLog.w("CMD goto: unknown $s")
        }
    }

    private fun beat(w: List<String>) {
        when (w.getOrNull(0)) {
            "inject" -> {
                ev(Ev.GoTab(Tab.FOLLOW))
                MuController.inject(w.getOrNull(1)?.toIntOrNull() ?: 60, w.drop(2))
            }
            "hold" -> MuController.pendingHold = w.getOrNull(1)
            "resume" -> MuController.resumeHold()
            "cancel" -> MuController.cancelBeat("debug")
            "start" -> { ev(Ev.GoTab(Tab.FOLLOW)); MuController.beatStart(w.getOrNull(1)?.toIntOrNull() ?: 60) }
            else -> MuLog.w("CMD beat: ${w.joinToString(" ")}")
        }
    }

    /** replay <file>: the input log's TAP lines back through the same tap entry (resolveLogged → MuScene.tap). */
    private fun replay(name: String) {
        val scene = ActiveScene.current ?: return
        val f = java.io.File(scene.filesDir() ?: return, name)
        if (!f.isFile) return MuLog.w("CMD replay: no ${f.absolutePath}")
        var n = 0
        f.forEachLine { line ->
            val t = io.embodit.muyufish.platform.input.InputReplay.targetOfLine(line) ?: return@forEachLine
            main.postDelayed({ scene.tap(t, InputSource.UNKNOWN) }, 250L * n++)
        }
        MuLog.i("CMD replay $n taps from ${f.name}")
    }

    companion object {
        private val main = Handler(Looper.getMainLooper())
    }
}
