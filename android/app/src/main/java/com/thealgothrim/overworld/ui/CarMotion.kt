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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.thealgothrim.overworld.theme.Skin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.spec
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
 * Overworld turning on in the car, a different way in each world. The name comes up first over the
 * world's darkest colour with an accent line drawing out under it, then the map opens the way that
 * world would open it:
 * - GTA V: a radar ping, a ring sent out from the car with the map opening in a circle behind it.
 * - Red Dead: the map unrolled, a soft edge drawn left to right with a red rule at its edge.
 * - GTA VI: a sunset wipe, diagonal from the bottom-left with a pink glow along its edge.
 * - Algothrim: a stage light, a crimson scan line sweeping down with the map lit behind it.
 * About 1.8 s, once a session, only while parked (rule SA-1); the car moving cuts it at once.
 *
 * The name card is in debug builds only (reels and the game HUD's look). Play's review flagged the
 * car surface in November for drawing "something other than a map or driving-related information"
 * (NF-2), so the Play build opens the map with the world's own reveal and no words on it.
 */
@Composable
fun CarStartUp(
    theme: OverworldTheme,
    parked: Boolean,
    /**
     * Where the car's arrow is on the screen (the camera's padding moves it off the middle), or null
     * while the map hasn't reached the car yet.
     */
    arrowAt: () -> Offset? = { null },
) {
  // Decided at the first frame: a car already moving gets the map straight away.
  val play = remember { (CarMotion.startUpDue && parked).also { CarMotion.startUpDue = false } }
  if (!play) return
  var done by remember { mutableStateOf(false) }
  if (done) return
  val stillParked by rememberUpdatedState(parked)
  val name = remember { Animatable(0f) }
  val line = remember { Animatable(0f) }
  val open = remember { Animatable(0f) }
  val wipe = theme.skin
  // With the game HUD (debug builds only, for reels), never in a Play build: see the note above.
  val named = remember { com.thealgothrim.overworld.AppModule.themeStore.carGameHud.value }
  // The ping's centre, taken once as the map opens: the arrow, where the camera has settled it.
  var origin by remember { mutableStateOf<Offset?>(null) }
  LaunchedEffect(Unit) {
    // Play build: no name card to read, so the veil opens as soon as the camera is on the car.
    if (named) {
      coroutineScope {
      launch { name.animateTo(1f, tween(Motion.LONG, easing = Motion.Enter)) }
      launch {
        delay(Motion.SHORT.toLong())
        line.animateTo(1f, tween(650, easing = Motion.Emphasized))
      }
      }
      delay(200)
    }
    // A cold start can still be finding the car: hold the veil until the camera is on it (the map
    // under it then has somewhere to open onto), and let the camera's padding ease into place.
    kotlinx.coroutines.withTimeoutOrNull(2_500) {
      androidx.compose.runtime.snapshotFlow { arrowAt() != null }.first { it }
      delay(Motion.MEDIUM.toLong())
    }
    origin = arrowAt()
    open.animateTo(1f, tween(if (wipe == Skin.GTA) 950 else 850, easing = if (wipe == Skin.GTA) Motion.Enter else Motion.Emphasized))
    done = true
  }
  // Moving off mid-way: no animation while driving, so the map shows at once.
  LaunchedEffect(Unit) {
    androidx.compose.runtime.snapshotFlow { stillParked }.collect { if (!it) done = true }
  }

  val spec = theme.spec
  val accent = spec.accent
  Box(
      Modifier.fillMaxSize()
          // Its own layer, so the opening can cut the veil away (DstOut) to the map below.
          .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
          .drawWithContent {
            drawContent()
            openVeil(wipe, open.value, accent, origin, loud = named)
          }
          .background(theme.carCard),
      contentAlignment = Alignment.Center,
  ) {
    if (named) Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        // The name steps back as the map opens; the wipes carry it off with the veil.
        modifier = Modifier.graphicsLayer { alpha = (1f - open.value * if (wipe == Skin.GTA) 2.5f else 1.2f).coerceIn(0f, 1f) },
    ) {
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
              .background(accent)
      )
    }
  }
}

/**
 * Cuts the veil away as the world opens ([p] 0 to 1), with each world's edge drawn on what's left.
 * [loud]: the glowing bands (debug builds, for reels). The Play build keeps every edge a thin line,
 * so nothing on the car screen reads as decoration rather than the map opening (rule NF-2).
 */
private fun DrawScope.openVeil(skin: Skin, p: Float, accent: Color, arrow: Offset?, loud: Boolean) {
  if (p <= 0f) return
  val w = size.width
  val h = size.height
  val soft = 60.dp.toPx()
  when (skin) {
    Skin.GTA -> {
      // The radar ping: from the car's arrow, a circle out to the farthest corner.
      val c = arrow?.takeIf { it.x in 0f..w && it.y in 0f..h } ?: Offset(w / 2f, h / 2f)
      val far = kotlin.math.hypot(maxOf(c.x, w - c.x), maxOf(c.y, h - c.y)) + soft
      val r = (p * far).coerceAtLeast(1f)
      val edge = (r / (r + soft)).coerceIn(0f, 0.999f)
      drawRect(Brush.radialGradient(0f to Color.Black, edge to Color.Black, 1f to Color.Transparent, center = c, radius = r + soft), blendMode = BlendMode.DstOut)
      // The ping's ring runs ahead of the opening and fades as it reaches the edges.
      drawCircle(accent.copy(alpha = (1f - p) * 0.9f), radius = r + soft * 0.6f, center = c, style = Stroke(3.dp.toPx()))
    }
    Skin.RDR -> {
      // The map unrolled from the left, a thin red rule along the paper's edge.
      val x = p * (w + soft) - soft
      drawRect(Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = x, endX = x + soft), blendMode = BlendMode.DstOut)
      drawRect(accent.copy(alpha = 0.85f * (1f - p * 0.5f)), topLeft = Offset(x + soft - 2.dp.toPx(), 0f), size = Size(2.dp.toPx(), h))
    }
    Skin.GTA6 -> {
      // A sunset wipe, bottom-left to top-right, the edge glowing pink.
      val dir = Offset(1f, -0.62f).let { it / it.getDistance() }
      val length = w * dir.x + h * -dir.y + soft
      val d = p * (length + soft) - soft
      val origin = Offset(0f, h)
      val a = origin + dir * d
      val b = origin + dir * (d + soft)
      drawRect(Brush.linearGradient(0f to Color.Black, 1f to Color.Transparent, start = a, end = b), blendMode = BlendMode.DstOut)
      if (loud) {
        val glow = accent.copy(alpha = 0.75f * (1f - p * 0.6f))
        drawRect(Brush.linearGradient(0f to Color.Transparent, 0.5f to glow, 1f to Color.Transparent, start = a + dir * (soft * 0.4f), end = b + dir * (soft * 0.6f)))
      } else {
        // A thin pink line along the edge, across the whole screen.
        val mid = a + dir * (soft * 0.5f)
        val along = Offset(-dir.y, dir.x) * (w + h)
        drawLine(accent.copy(alpha = 0.85f * (1f - p * 0.5f)), mid - along, mid + along, strokeWidth = 2.dp.toPx())
      }
    }
    Skin.ALGO -> {
      // A stage light: a crimson scan line sweeping down, the map lit behind it.
      val y = p * (h + soft) - soft
      drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = y, endY = y + soft), blendMode = BlendMode.DstOut)
      val bar = y + soft * 0.8f
      if (loud) drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.6f to accent.copy(alpha = 0.5f), 1f to Color.Transparent, startY = bar - 24.dp.toPx(), endY = bar + 6.dp.toPx()))
      drawRect(accent.copy(alpha = 0.95f), topLeft = Offset(0f, bar), size = Size(w, 2.dp.toPx()))
    }
  }
}
