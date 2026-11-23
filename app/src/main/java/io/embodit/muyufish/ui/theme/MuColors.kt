package io.embodit.muyufish.ui.theme

import androidx.compose.ui.graphics.Color

/** The design's colours (design-package `palette`, `appIcon`). The only file with colour literals. */
object MuColors {
    // keys and roles
    val Accent = Color(0xFFB0472A) // design-style: fixed-figma-color main button (white ink 5.6:1)
    val OnAccent = Color(0xFFFFFFFF) // design-style: fixed-figma-color ink on the main button
    val Success = Color(0xFF7CD68F) // design-style: fixed-figma-color combo / passable on dark cards (10:1 on CardFill)
    val Warning = Color(0xFFE69F00) // design-style: fixed-figma-color amber: target string, current line, level dots
    val Error = Color(0xFFD9534A) // design-style: fixed-figma-color error role
    val KeyFill = Color(0xFF3B3A36) // design-style: fixed-figma-color plain key on the glass (white ink 11:1)
    val KeyInk = Color(0xFFFFFFFF) // design-style: fixed-figma-color plain key ink
    val KeyFillLight = Color(0xFFEDE6D6) // design-style: fixed-figma-color plain key on the dark plate (OnFill ink 13:1)
    val OnFill = Color(0xFF1F1B16) // design-style: fixed-figma-color ink on light fills (amber, light keys)
    val DangerKey = Color(0xFF8E2433) // design-style: fixed-figma-color danger key fill, wine red (white ink ~9:1; the light coral rendered its dark ink at ~2.2:1)
    val BarBg = Color(0xFF2A2824) // design-style: fixed-figma-color inline bar background
    val BarInk = Color(0xFFF3EAD3) // design-style: fixed-figma-color inline bar text (13:1)
    val CardFill = Color(0xFF34322D) // design-style: fixed-figma-color song rows / result cells on the glass
    val CardInk = Color(0xFFF3EAD3) // design-style: fixed-figma-color text on cards (11.6:1)
    val CardInkDim = Color(0xFFCFC6B0) // design-style: fixed-figma-color secondary text on cards (8.4:1)
    // plates (design palette.plateInk: #1C1C1E 90 %)
    val PlateInk = Color(0xFF1C1C1E) // design-style: fixed-figma-color plate background
    val PlateText = Color(0xFFF3EAD3) // design-style: fixed-figma-color plate text (14:1)
    val PlateGood = Color(0xFF7CFF6B) // design-style: fixed-figma-color "到位" bright green on the plate (14:1)
    // the desk set (design assets: light raw wood + indigo cloth + warm white paper, colour left to the fish)
    val TrayWood = Color(0xFFC9A574) // design-style: fixed-figma-color light raw-wood tray
    val Cushion = Color(0xFF2F3F7A) // design-style: fixed-figma-color indigo cushion (also the icon background)
    val Gold = Color(0xFFD8B24A) // design-style: fixed-figma-color gold thread / big floating text
    val MalletHead = Color(0xFF2B2522) // design-style: fixed-figma-color dark rubber mallet head
    val MalletWood = Color(0xFFE0C9A0) // design-style: fixed-figma-color light wood handle
    val LampPaper = Color(0xFFFFF3D6) // design-style: fixed-figma-color warm white paper shade
    val LampBase = Color(0xFF4A2C1A) // design-style: fixed-figma-color dark wood lamp base / tag
    val FishStandIn = Color(0xFF6B2E1E) // design-style: fixed-figma-color old rosewood (only until the GLB loads)
    val Touch = Color(0xFFFFC94D) // design-style: fixed-figma-color contact glow spot
    val StrikeSpot = Color(0xFFFFE8A8) // design-style: fixed-figma-color polished strike spot on the fish
    val HandShell = Color(0xFFF3E6D3) // design-style: fixed-figma-color hand model, warm ivory
    val FloatInk = Color(0xFFFFF6E5) // design-style: fixed-figma-color floating text (warm white, dark outline)
    val FloatOutline = Color(0xFF2A1A10) // design-style: fixed-figma-color floating text outline
    val Shadow = Color(0xFF000000) // design-style: fixed-figma-color contact shadow (drawn at 30 %)
    val HoverRim = Color(0xFFFFFFFF) // design-style: fixed-figma-color tray outline while dragging
    // beat grid
    val GridGood = Color(0xFFE69F00) // design-style: fixed-figma-color beat cell "on it" (filled)
    val GridEmpty = Color(0xFF4A4740) // design-style: fixed-figma-color beat cell not yet played
}
