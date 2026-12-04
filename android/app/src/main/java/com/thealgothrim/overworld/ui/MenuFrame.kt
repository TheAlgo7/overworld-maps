package com.thealgothrim.overworld.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.theme.Skin
import com.thealgothrim.overworld.ui.gta.GtaInstructionalButtons
import com.thealgothrim.overworld.ui.gta.GtaMenuHeader
import com.thealgothrim.overworld.ui.gta.GtaPrompt
import com.thealgothrim.overworld.ui.rdr.RdrMenuTitle
import com.thealgothrim.overworld.ui.rdr.RdrPrompt
import com.thealgothrim.overworld.ui.rdr.RdrPrompts
import com.thealgothrim.overworld.ui.vi.ViMenuHeader
import com.thealgothrim.overworld.ui.vi.ViPrompt
import com.thealgothrim.overworld.ui.vi.ViPrompts

/**
 * A full-screen game menu over the map, as the pause menu is drawn in each world: the dark scrim
 * that eats taps, the header (GTA V's banner, GTA VI's glass title, Red Dead's engraved one), the
 * page scrolling under it, and the Back prompt in the corner. Settings and You both use it.
 */
@Composable
fun PauseMenuFrame(theme: OverworldTheme, title: String, onClose: () -> Unit, violet: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
  // Every world's menu is dark, Red Dead's over its light parchment map too: light status bar
  // icons while it's open (they were black on near-black in Red Dead; review, 5 Dec).
  val view = androidx.compose.ui.platform.LocalView.current
  androidx.compose.runtime.DisposableEffect(view) {
    val window = (view.context as? android.app.Activity)?.window
    val bars = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
    val was = bars?.isAppearanceLightStatusBars
    bars?.isAppearanceLightStatusBars = false
    onDispose { if (bars != null && was != null) bars.isAppearanceLightStatusBars = was }
  }
  val scrim =
      when (theme.skin) {
        Skin.GTA -> Color(0xEB000000)
        // GTA VI's menus are solid: the pause menu's slate, or Settings' violet ([violet]).
        Skin.GTA6 -> com.thealgothrim.overworld.ui.vi.Vi.Slate
        Skin.RDR -> Color(0xF0080706)
        // Algothrim: the site's black stage, lit crimson from the top corner.
        Skin.ALGO -> Color.Black
      }
  Box(
      Modifier.fillMaxSize()
          .background(scrim)
          .then(if (violet && theme.skin == Skin.GTA6) Modifier.background(com.thealgothrim.overworld.ui.vi.Vi.Violet) else Modifier)
          .then(if (theme.skin == Skin.ALGO) Modifier.background(com.thealgothrim.overworld.ui.algo.Algo.Stage) else Modifier)
          .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
          .windowInsetsPadding(WindowInsets.safeDrawing)
  ) {
    // The page scrolls in a window that ends above the Back prompt, the way the games stop their
    // lists above the button bar. A blank space after the last row only helped at the very end:
    // mid-scroll, rows slid under the prompt ("MILES", "NEW LIST", a toggle's On; review, 5 Dec).
    Column(
        Modifier.align(Alignment.TopStart)
            .fillMaxWidth()
            .widthIn(max = 480.dp)
            .padding(bottom = PROMPT_ROOM)
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 16.dp, end = 16.dp)
    ) {
      when (theme.skin) {
        Skin.GTA -> GtaMenuHeader(title.uppercase())
        Skin.GTA6 -> ViMenuHeader(title, "Overworld", "")
        Skin.RDR -> RdrMenuTitle(title.uppercase(), "Overworld", "")
        Skin.ALGO -> com.thealgothrim.overworld.ui.algo.AlgoMenuHeader(title, "Overworld")
      }
      content()
      Spacer(Modifier.height(16.dp))
    }
    when (theme.skin) {
      Skin.GTA -> GtaInstructionalButtons(listOf(GtaPrompt("B", "Back", onClose)), Modifier.align(Alignment.BottomEnd).padding(16.dp))
      Skin.GTA6 -> ViPrompts(listOf(ViPrompt("B", "Back", onClose)), Modifier.align(Alignment.BottomEnd).padding(16.dp))
      Skin.RDR -> RdrPrompts(listOf(RdrPrompt("B", "Back", onClose)), Modifier.align(Alignment.BottomEnd).padding(bottom = 16.dp))
      Skin.ALGO ->
          com.thealgothrim.overworld.ui.algo.AlgoPrompts(
              listOf(com.thealgothrim.overworld.ui.algo.AlgoPrompt("B", "Back", onClose)),
              Modifier.align(Alignment.BottomEnd).padding(16.dp),
          )
    }
  }
}

/** The Back prompt's corner: 16 dp from the edge, the prompt's own 40 or so, and a gap above it. */
private val PROMPT_ROOM = 72.dp
