package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.ui.skin.Shade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import com.thealgothrim.overworld.ui.vi.outerShadow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.theme.Skin
import com.thealgothrim.overworld.ui.skin.spec

/**
 * What the car screen draws on the map beside Android Auto's own cards (every Play build): the
 * speedometer in the game's numerals and Gaurav's limit signs, as Android Auto's rule NF-2 allows
 * ("speed limit, road obstructions, etc. can be drawn on the safe area of the map").
 *
 * Nothing pops up beside it. A camera or jam ahead had a small card here with a star, a limit and a
 * distance, coming and going on its own: distracting (Gaurav, 25 Dec). Both are marked on the map,
 * a camera beeps from 500 m, and the circle turns red over the limit.
 *
 * In Android Auto's card column, just above its time card, where Google Maps keeps its speed.
 */
@Composable
fun CarDriveInfo(theme: OverworldTheme, uiState: NavigationUiState, modifier: Modifier = Modifier) {
  val spec = theme.spec
  val speed = rememberSpeedNow(uiState)
  DisposableEffect(Unit) { onDispose { CarHudBlocks.bottom = null } }
  Row(modifier.onGloballyPositioned { CarHudBlocks.bottom = it.boundsInRoot() }, verticalAlignment = Alignment.CenterVertically) {
    SpeedCircle(spec, speed, CAR_SPEED_CIRCLE, Modifier.padding(start = 6.dp, bottom = 4.dp))
  }
}

/**
 * Liquid glass for what Overworld draws over the car map: the world's dark tint, a sheen across the
 * top, a rim lit from above that fades down the sides, and a soft shadow outside it only. Tinted
 * rather than blurred: the map is a GL surface Compose can't blur behind, and a solid-enough tint
 * keeps the text readable at a glance over any map.
 */
fun Modifier.carGlass(skin: Skin, shape: Shape = RoundedCornerShape(20.dp)): Modifier {
  val tint =
      when (skin) {
        Skin.GTA -> com.thealgothrim.overworld.ui.gta.Gta.CarGlass
        Skin.GTA6 -> com.thealgothrim.overworld.ui.vi.Vi.CarGlass
        Skin.RDR -> com.thealgothrim.overworld.ui.rdr.Rdr.CarGlass
        Skin.ALGO -> com.thealgothrim.overworld.ui.algo.Algo.CarGlass
      }
  return this.outerShadow(shape, blur = 14.dp, drop = 3.dp, color = Shade.Black40)
      .clip(shape)
      .background(tint)
      .background(Brush.verticalGradient(0f to Color(0x2EFFFFFF), 0.45f to Color(0x08FFFFFF), 1f to Color.Transparent))
      .border(1.dp, Brush.verticalGradient(0f to Color(0x8CFFFFFF), 0.5f to Shade.White15, 1f to Shade.White08), shape)
}
