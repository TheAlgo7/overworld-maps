package com.thealgothrim.overworld.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.spec
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Motion on the car screen, within Android Auto's rule SA-1: nothing on the screen moves while
 * driving but the map. Its one exception, canvas animation while parked, is all this uses: the
 * world coming up as Overworld opens, and the themed lists sliding in. Moving, they just appear.
 */
object CarMotion {
  /** Slower than this (m/s), with no trip on, counts as parked: a walking pace at most. */
  const val PARKED_MS = 1.0

  /** Set as each car session opens its map: the next car map plays the start-up once. */
  @Volatile var startUpDue = false

  /** Parked, as far as the phone can tell: no trip on and not moving. */
  fun parked(uiState: NavigationUiState): Boolean =
      !uiState.isNavigating() && (uiState.location?.speed?.value ?: 0.0) < PARKED_MS
}

/**
 * Overworld turning on in the car, like a game loading into its world: the screen in the world's
 * darkest colour, its name rising in over a short accent line that draws out, then the veil lifts
 * off the map. About 1.4 s, once a session, only while parked; the car moving cuts it at once.
 */
@Composable
fun CarStartUp(theme: OverworldTheme, parked: Boolean) {
  // Decided at the first frame: a car already moving gets the map straight away.
  val play = remember { (CarMotion.startUpDue && parked).also { CarMotion.startUpDue = false } }
  if (!play) return
  var done by remember { mutableStateOf(false) }
  if (done) return
  val stillParked by rememberUpdatedState(parked)
  val veil = remember { Animatable(1f) }
  val name = remember { Animatable(0f) }
  val line = remember { Animatable(0f) }
  LaunchedEffect(Unit) {
    coroutineScope {
      launch { name.animateTo(1f, tween(Motion.LONG, easing = Motion.Enter)) }
      launch {
        delay(Motion.SHORT.toLong())
        line.animateTo(1f, tween(700, easing = Motion.Emphasized))
      }
    }
    delay(150)
    veil.animateTo(0f, tween(Motion.LONG + 50, easing = Motion.Emphasized))
    done = true
  }
  // Moving off mid-way: no animation while driving, so the map shows at once.
  LaunchedEffect(Unit) {
    androidx.compose.runtime.snapshotFlow { stillParked }.collect { if (!it) done = true }
  }

  val spec = theme.spec
  Box(Modifier.fillMaxSize().graphicsLayer { alpha = veil.value }.background(theme.carCard), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
      SkinText(
          spec.title(theme.name), spec.title, spec.titleSize(34.sp, 38.sp), spec.fg,
          Modifier.graphicsLayer {
            alpha = name.value
            translationY = (1f - name.value) * 18.dp.toPx()
          },
          spacing = spec.titleSpacing,
      )
      Spacer(Modifier.height(14.dp))
      Box(
          Modifier.width(140.dp).height(3.dp)
              .graphicsLayer {
                scaleX = line.value
                transformOrigin = TransformOrigin(0.5f, 0.5f)
              }
              .background(spec.accent)
      )
    }
  }
}
