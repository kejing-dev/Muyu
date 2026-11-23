package io.embodit.muyufish.ui.window

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import io.embodit.muyufish.platform.MuLog
import io.embodit.muyufish.ui.Ev
import io.embodit.muyufish.ui.MuController
import kotlin.system.exitProcess
import kotlinx.coroutines.launch

/** Id and tag of the main window (tag != null: one reused instance). */
const val PANEL_ID = "MainWindow"
const val PANEL_TAG = "main"

/**
 * The main window's state shared by the Stage and the window (factory native-window-move §3.4, brush-tip skeleton).
 * v0.1.1 (D10 / D9 change, gate head-gated-ui): the window opens straight away, wherever the head looks; the system's
 * own window bar moves it. The readout plate's [面板] key beside the instrument opens / recalls it. Main thread only.
 */
object WindowCtl {
    var panelState by mutableStateOf("never")
        private set

    var navigator: SpatialNavigator? = null

    /** Metres per window dp, measured by the window (LocalPhysicalLengthConverter); 1.6 mm until then (N4). */
    @Volatile var dpM = 0.0016f

    private val main = Handler(Looper.getMainLooper())
    private var recallPending = false
    private var placingClose = false

    val open: Boolean
        get() = panelState != "never" && panelState != "ON_DESTROY" && panelState != "ON_STOP"

    fun openWindow(why: String) {
        MuLog.i("WINDOW ask why=$why state=$panelState (opens now)")
        openNow(why)
    }

    private fun openNow(why: String) {
        val nav = navigator ?: run {
            // the Stage hands the navigator over a moment after launch: try again shortly
            MuLog.w("WINDOW open why=$why: no navigator yet")
            main.postDelayed({ if (navigator != null && !open) openNow("$why/retry") }, 500)
            return
        }
        MuLog.i("WINDOW open why=$why state=$panelState")
        runCatching { nav.openWindowContainer(PANEL_ID, PANEL_TAG) }.onFailure { MuLog.w("WINDOW open failed: $it") }
    }

    /** Readout [面板] (T17): closed → open to the last page; open → close and open again in front. */
    fun chip() {
        if (open) recall("chip") else reopen("chip")
    }

    fun reopen(why: String) {
        if (panelState == "ON_STOP" && navigator?.let { runCatching { it.restoreWindowContainer(PANEL_ID, PANEL_TAG) }.getOrDefault(false) } == true) {
            MuLog.i("WINDOW restore why=$why")
            return
        }
        openWindow(why)
    }

    /** 叫回面前: close, then open again after ON_DESTROY (an open right after a close is swallowed, §3.5). */
    fun recall(why: String) {
        if (panelState == "never" || panelState == "ON_DESTROY") return openWindow(why)
        val nav = navigator ?: return
        recallPending = true
        MuLog.i("WINDOW recall why=$why: close, then open after ON_DESTROY")
        runCatching { nav.closeWindowContainer(PANEL_ID, PANEL_TAG) }.onFailure { MuLog.w("WINDOW close failed: $it"); recallPending = false }
    }

    /** 重新摆放 (T16): the window folds away while placing; it comes back when the instrument is placed. */
    fun closeForPlacing() {
        if (!open) return
        placingClose = true
        runCatching { navigator?.closeWindowContainer(PANEL_ID, PANEL_TAG) }
    }

    fun onLifecycle(event: String) {
        panelState = event
        MuLog.i("WINDOW lifecycle $event")
        when (event) {
            "ON_CREATE", "ON_START", "ON_RESUME" -> MuController.onEvent(Ev.WindowClosed(false))
            "ON_DESTROY", "ON_STOP" -> {
                if (!recallPending) MuController.onEvent(Ev.WindowClosed(true))
                if (event == "ON_DESTROY") placingClose = false
            }
        }
        if (event == "ON_DESTROY" && recallPending) {
            recallPending = false
            main.postDelayed({ openWindow("recall") }, 300)
        }
    }

    /** D26 / D44 exit: close the window, close the Stage, remove every task, end the process (theremin order). */
    fun quit(activity: Activity?) {
        MuLog.i("EXIT closeWindow + closeStage + finishAndRemoveTask + exitProcess")
        recallPending = false
        val nav = navigator
        runCatching { nav?.closeWindowContainer(PANEL_ID, PANEL_TAG) }
        main.postDelayed({
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch { runCatching { nav?.closeStage() }.onFailure { MuLog.w("EXIT closeStage: $it") } }
            val ctx: Context? = activity ?: nav?.let { null }
            runCatching {
                val am = (ctx ?: return@runCatching).getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                am.appTasks.forEach { t -> runCatching { t.finishAndRemoveTask() } }
            }.onFailure { MuLog.e("EXIT finishAndRemoveTask failed", it) }
            runCatching { activity?.finishAndRemoveTask() }
            main.postDelayed({ exitProcess(0) }, 400)
        }, 250)
    }
}
