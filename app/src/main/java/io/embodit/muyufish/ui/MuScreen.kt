package io.embodit.muyufish.ui

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import io.embodit.muyufish.domain.Target
import io.embodit.muyufish.domain.targetOf
import io.embodit.muyufish.platform.BackKeys
import io.embodit.muyufish.platform.MuLog
import io.embodit.muyufish.platform.input.BoardInputListener
import io.embodit.muyufish.platform.input.InputSource
import io.embodit.muyufish.platform.input.TargetResolver
import io.embodit.muyufish.platform.input.boardInput
import io.embodit.muyufish.ui.components.LocalGzResources
import io.embodit.muyufish.ui.components.localizedResources
import io.embodit.muyufish.ui.debug.Probe
import io.embodit.muyufish.ui.scene.ActiveScene
import io.embodit.muyufish.ui.scene.MuFrameSystem
import io.embodit.muyufish.ui.scene.MuScene
import io.embodit.muyufish.ui.window.WindowCtl

/**
 * The Stage (Full Space, Mixed — user 2026-11-22「木鱼按古筝做」): wires [MuController] (state), [MuScene] (entities,
 * per-frame strikes and sound) and the one BoardInput layer (taps on the fish, the mallet, the lamp, the tag; drags on
 * the tray). The control window opens at once.
 */
@Composable
fun MuScreen() {
    val context = LocalContext.current
    remember(context) {
        Probe.enabled = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        MuController.start(context)
        true
    }
    val state by MuController.state.collectAsStateWithLifecycle()
    val scene = remember { MuScene() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(scene, lifecycle) {
        registerSystem<MuFrameSystem>()
        val observer =
            LifecycleEventObserver { _, event ->
                MuLog.i("MU/STATE lifecycle $event")
                when (event) {
                    Lifecycle.Event.ON_STOP -> {
                        MuController.onEvent(Ev.Background(true))
                        scene.pause()
                    }
                    Lifecycle.Event.ON_START -> {
                        MuController.onEvent(Ev.Background(false))
                        scene.resume()
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        MuController.activity?.let { BackKeys.wrap(it) }
                        BackKeys.sweep("resume")
                    }
                    else -> Unit
                }
            }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            unregisterSystem<MuFrameSystem>()
            scene.detach()
            MuLog.i("MU/STATE stage disposed")
        }
    }
    val navigator = LocalSpatialNavigator.current
    DisposableEffect(navigator) {
        WindowCtl.navigator = navigator
        onDispose { if (WindowCtl.navigator === navigator) WindowCtl.navigator = null }
    }
    val haptic = LocalHandControllerHaptic.current
    LaunchedEffect(scene, haptic) { scene.haptic = haptic }
    LaunchedEffect(Unit) {
        // D60: BACK / controller B never sends the Stage to the back: window closed → reopen it, otherwise nothing
        BackKeys.handler = { where ->
            MuLog.i("BACK $where window=${WindowCtl.panelState}")
            if (!WindowCtl.open) WindowCtl.reopen("back")
        }
        MuController.activity?.let { BackKeys.wrap(it) }
        BackKeys.sweep("stage")
    }
    val resources = remember(state.prefs.lang, context) { localizedResources(context, state.prefs.lang) }
    CompositionLocalProvider(LocalGzResources provides resources) { Stage(scene) }
}

/** Names → targets (domain/Targets.kt, a top-level function: replayed in InputReplayTest with resolvePath). */
private val resolver: TargetResolver<Target> = TargetResolver.byName(::targetOf)

@Composable
private fun Stage(scene: MuScene) {
    val context = LocalContext.current
    val listener =
        remember(scene) {
            object : BoardInputListener<Target> {
                override fun onTap(target: Target?, source: InputSource, position: com.pico.spatial.ui.geometry.Offset3D?) = scene.tap(target, source)

                // the tray: eye-hand / hand ray drags are taken here (the scene follows the tracked pinch); controller and
                // direct pinch are driven by the scene's own tracking (no double drive)
                override fun onDragStart(target: Target, source: InputSource): Boolean = target == Target.TRAY && scene.systemGrabStart(source)

                override fun onDragEnd() = scene.systemGrabEnd()

                override fun onDragCancel() = scene.systemGrabEnd()

                override fun onHover(target: Target?, source: InputSource) {
                    if (target != null) MuLog.i("MU/HOVER ${target.id} src=${source.label}")
                }
            }
        }
    SpatialView(
        modifier = Modifier.fillMaxSize().boardInput(resolver, listener),
        initial = { content, _ -> scene.attach(content, context) },
    )
    @Suppress("unused") val keep = ActiveScene.current
}
