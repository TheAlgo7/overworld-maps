package com.thealgothrim.overworld.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * The app's motion, one system for every world: Material's emphasized curves and its duration
 * ladder (150 / 250 / 300 / 450 ms), springs for anything a finger moves. Things come in on the
 * decelerating curve and leave faster on the accelerating one, so arriving reads as settling and
 * leaving gets out of the way. The map, the car screen and the trip's per-frame drawing don't use
 * any of it: they keep every frame they have.
 */
object Motion {
  val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
  val Enter = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
  val Exit = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

  const val SHORT = 150
  const val MEDIUM = 300
  const val LONG = 450
  /** A pick's colour moving to its new place. */
  const val CHOICE = 200

  /** Between the rows of a list coming in one after another, and the most rows that wait. */
  const val STAGGER = 35
  const val STAGGER_ROWS = 8
}

/**
 * A full-screen menu (Settings, You, the map index): it fades up from a touch smaller, the way a
 * game's pause menu opens over the paused world, and fades away a little faster.
 */
@Composable
fun MenuMotion(visible: Boolean, content: @Composable AnimatedVisibilityScope.() -> Unit) =
    AnimatedVisibility(
        visible,
        enter = fadeIn(tween(Motion.MEDIUM - 50, easing = Motion.Enter)) + scaleIn(tween(Motion.MEDIUM, easing = Motion.Enter), initialScale = 0.96f),
        exit = fadeOut(tween(Motion.SHORT, easing = Motion.Exit)) + scaleOut(tween(Motion.SHORT, easing = Motion.Exit), targetScale = 0.98f),
        label = "menu",
        content = content,
    )

/**
 * A card at the foot of the map (a prompt, an offer): it rises from below and drops away.
 * [covered]: something is opening over it (a sheet, a menu), so it goes at once instead of
 * fading out under the newcomer, where its words would show through.
 */
@Composable
fun CardMotion(visible: Boolean, covered: Boolean = false, content: @Composable AnimatedVisibilityScope.() -> Unit) =
    AnimatedVisibility(
        visible,
        enter = fadeIn(tween(Motion.MEDIUM - 50, easing = Motion.Enter)) + slideInVertically(tween(Motion.LONG, easing = Motion.Enter)) { it / 3 },
        exit = if (covered) ExitTransition.None
        else fadeOut(tween(Motion.SHORT, easing = Motion.Exit)) + slideOutVertically(tween(Motion.MEDIUM - 50, easing = Motion.Exit)) { it / 4 },
        label = "card",
        content = content,
    )

/**
 * Comes in once, when first shown: fades in while rising [rise] dp (and sliding [shift] dp) into place, after [order] rows
 * of [Motion.STAGGER] ms. For sheets and list rows whose leaving needs no animation. Drawn in the
 * draw phase only, so it costs no layout.
 */
fun Modifier.entrance(order: Int = 0, rise: Int = 14, shift: Int = 0): Modifier =
    this.then(
        Modifier.composedEntrance(order.coerceAtMost(Motion.STAGGER_ROWS) * Motion.STAGGER, rise, shift)
    )

private fun Modifier.composedEntrance(delayMs: Int, rise: Int, shift: Int): Modifier =
    composed {
      val progress = remember { Animatable(0f) }
      LaunchedEffect(Unit) {
        if (delayMs > 0) delay(delayMs.toLong())
        progress.animateTo(1f, tween(Motion.LONG, easing = Motion.Enter))
      }
      val px = with(LocalDensity.current) { rise.dp.toPx() }
      val sx = with(LocalDensity.current) { shift.dp.toPx() }
      graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * px
        translationX = (1f - p) * sx
      }
    }

/** A press that gives: the button sinks a little under the finger and springs back. */
@Stable
class Press(val source: MutableInteractionSource, private val scale: () -> Float) {
  val value: Float
    get() = scale()
}

/** [depth]: the scale held while pressed; full-width rows give less than buttons do. */
@Composable
fun rememberPress(depth: Float = 0.95f): Press {
  val source = remember { MutableInteractionSource() }
  val pressed by source.collectIsPressedAsState()
  val scale by animateFloatAsState(
      if (pressed) depth else 1f,
      spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
      label = "press",
  )
  return remember(source) { Press(source) { scale } }
}

/** Put first in a button's chain, so the face and its content sink together. */
fun Modifier.pressScale(press: Press): Modifier =
    graphicsLayer {
      val s = press.value
      scaleX = s
      scaleY = s
    }

/**
 * Plays again whenever [key] changes: the content fades up [rise] dp into place. For a card whose
 * words change in place (the next turn), so the new move reads as new without the card moving.
 * The first showing doesn't play: the card has its own way in.
 */
fun Modifier.swapIn(key: Any?, rise: Int = 10): Modifier =
    composed {
      // A fresh one per key, made while composing, so the new words are hidden in the very frame they
      // arrive (an effect resets a frame late, and the new move flashed once at full strength).
      val first = remember { booleanArrayOf(true) }
      val progress = remember(key) { Animatable(if (first[0]) 1f else 0f).also { first[0] = false } }
      LaunchedEffect(progress) { progress.animateTo(1f, tween(Motion.MEDIUM + 50, easing = Motion.Enter)) }
      val px = with(LocalDensity.current) { rise.dp.toPx() }
      graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * px
      }
    }

/**
 * A choice's fill, frame or ink (a world card, a tab, a detail turned on): eases across in 200 ms
 * when picked instead of swapping in one frame, so the eye follows the pick to its new place.
 */
@Composable
fun choiceColor(on: Boolean, onColor: Color, offColor: Color): Color =
    animateColorAsState(if (on) onColor else offColor, tween(Motion.CHOICE, easing = Motion.Emphasized), label = "choice").value

/** A choice's frame width or inset, eased with [choiceColor]. */
@Composable
fun choiceDp(on: Boolean, onDp: Dp, offDp: Dp): Dp =
    animateDpAsState(if (on) onDp else offDp, tween(Motion.CHOICE, easing = Motion.Emphasized), label = "choiceDp").value
