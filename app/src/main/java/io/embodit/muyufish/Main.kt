package io.embodit.muyufish

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import io.embodit.muyufish.ui.MuScreen
import io.embodit.muyufish.ui.theme.MuTheme
import io.embodit.muyufish.ui.window.MuWindow
import io.embodit.muyufish.ui.window.PANEL_ID
import io.embodit.muyufish.ui.window.WindowSize

/**
 * App entry (user 2026-11-22: Full Space, like the zither app): the default Stage is Mixed (manifest
 * pico.spatial.stage.style = 1, passthrough): the tray, the wooden fish and the mallet sit on your real desk; all 2D
 * content is one system Planar window (560 x 680 dp, design `container.controlWindow`) with the native TabBar; the
 * system moves / closes / minimises it (D21).
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultStage { MuTheme { MuScreen() } }
        WindowContainer(
            PANEL_ID,
            form = Form.Planar,
            defaultSize = WindowContainerSize(width = WindowSize.W.dp, height = WindowSize.H.dp),
        ) {
            // fixed size (design controlWindow 560 x 680)
            Box(Modifier.windowConstraints(minWidth = WindowSize.W.dp, minHeight = WindowSize.H.dp, maxWidth = WindowSize.W.dp, maxHeight = WindowSize.H.dp)) { MuWindow() }
        }
    }
