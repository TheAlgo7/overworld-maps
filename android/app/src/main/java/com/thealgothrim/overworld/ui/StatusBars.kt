package com.thealgothrim.overworld.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * The one say over the status bar's icons. The map in view decides (MainActivity), unless a surface
 * that fills the top of the screen is up: a menu, the car remote, the bar over the phone map while
 * the car is on. Each of those claims the bar while it's shown and the last one up wins.
 *
 * The menus used to set the icons themselves and put back what they found on closing. Switching GTA
 * VI from night to day inside Settings then left light icons on the day map after Back, and two
 * menus closed out of order put back the wrong one (Codex review, 5 Dec).
 */
internal object StatusBars {
  private class Claim(dark: Boolean) {
    var darkBehind by mutableStateOf(dark)
  }

  private val claims = mutableStateListOf<Claim>()

  /** Whether the topmost claiming surface is dark behind the bar; null when only the map is there. */
  val darkBehind: Boolean?
    get() = claims.lastOrNull()?.darkBehind

  /**
   * Claims the bar while in composition: [darkBehind] says the icons should be light. A claim keeps
   * its place in the stack when its colour changes, so it can't jump above a menu opened over it.
   */
  @Composable
  fun Over(darkBehind: Boolean) {
    val claim = remember { Claim(darkBehind) }
    SideEffect { claim.darkBehind = darkBehind }
    DisposableEffect(claim) {
      claims.add(claim)
      onDispose { claims.remove(claim) }
    }
  }
}
