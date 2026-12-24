package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.tr
import com.thealgothrim.overworld.ui.skin.Shade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import com.thealgothrim.overworld.R
import com.thealgothrim.overworld.AppModule
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import com.thealgothrim.overworld.theme.GameFonts
import com.thealgothrim.overworld.ui.gta.Gta
import com.thealgothrim.overworld.ui.gta.GtaText
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.stadiamaps.ferrostar.core.annotation.Speed
import com.stadiamaps.ferrostar.core.isNavigating
import com.thealgothrim.overworld.HazardAhead
import com.thealgothrim.overworld.map.RoadFeaturePainter
import com.thealgothrim.overworld.theme.Skin
import com.thealgothrim.overworld.traffic.RoadFeatureKind
import com.thealgothrim.overworld.traffic.TrafficEta
import com.thealgothrim.overworld.ui.rdr.Rdr
import com.thealgothrim.overworld.ui.vi.Vi
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.skinPanel
import kotlin.math.roundToInt

/** Time-to-go colour: the theme's normal colour when clear, amber / red with traffic, like Google. */
fun SkinSpec.trafficColor(eta: TrafficEta?): Color =
    when (eta?.level) {
      null -> fg // no live data: don't claim the roads are clear
      1 -> Color(0xFFFFB020)
      2 -> if (gta) Color(0xFFFF4B3E) else Color(0xFFE0301E)
      else -> good
    }

/** "+6 min of traffic", or null when clear or unknown. */
fun trafficNote(eta: TrafficEta?): String? {
  val delay = eta?.delaySeconds ?: return null
  if (delay < 60) return null
  return tr("+{0} of traffic", formatDuration(delay))
}

/** A line between the parts of one HUD card (turn, "Then", alert), like Google's turn card. */
@Composable
fun CardDivider(spec: SkinSpec, modifier: Modifier = Modifier) {
  Box(
      modifier.fillMaxWidth()
          .padding(horizontal = when (spec.skin) { Skin.GTA -> 0.dp; Skin.GTA6, Skin.ALGO -> 16.dp; Skin.RDR -> 5.dp })
          .height(1.dp)
          .background(when (spec.skin) { Skin.GTA -> Color(0x24FFFFFF); Skin.GTA6, Skin.ALGO -> Shade.White12; Skin.RDR -> Rdr.Grey.copy(alpha = 0.35f) })
  )
}

/**
 * The alert row at the foot of the turn card: "Stationary traffic ahead", then "500 m  ·  +4 min".
 * Drawn inside the card (no panel of its own) so the card reads as one piece.
 */
@Composable
fun HazardRow(spec: SkinSpec, hazard: HazardAhead, modifier: Modifier = Modifier, textSize: TextUnit = 17.sp, icon: Dp = 34.dp) {
  val feature = hazard.feature
  val painter = RoadFeaturePainter(feature.kind, spec.skin)
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Canvas(Modifier.size(icon)) { with(painter) { draw(size) } }
    Spacer(Modifier.width(14.dp))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      val what =
          when (feature.kind) {
            RoadFeatureKind.SPEED_CAMERA -> tr("Speed camera")
            // TomTom names the queue ("Stationary traffic", "Queuing traffic"); say that instead of
            // "Traffic jam" plus the same thing again underneath.
            RoadFeatureKind.JAM -> feature.description?.takeIf { it.isNotBlank() && it.length < 28 } ?: tr("Traffic jam")
            else -> feature.kind.label
          }
      SkinText(tr("{0} ahead", what), spec.body, textSize, spec.fg, Modifier.announces())
      val delay = feature.delaySeconds.takeIf { it >= 60 }?.let { "+${formatDuration(it)}" }
      val limit = if (feature.kind == RoadFeatureKind.SPEED_CAMERA) feature.limit.longLabel() else null
      SkinText(listOfNotNull(formatDistance(hazard.distance), limit, delay).joinToString("  ·  "), spec.body, textSize * 0.8f, spec.sub)
    }
  }
}

/** Over the limit once the speed is this far past it (so 55 on a 50 road), like Google's warning. */
private const val OVER_BY = 5

/** A speed older than this (no new fix) is hidden. */
private const val STALE_SPEED_MS = 3_000L

/**
 * The car's speed (km/h) and the road's limit right now. The speed comes from GPS, or on a test
 * drive is worked out from the simulated movement; the limit from the route's annotations.
 */
data class SpeedNow(val kmh: Int?, val limit: Int?) {
  companion object {
    /** From km/h, in the chosen units: mph with [miles], the limit to the nearest 5 like a real sign. */
    fun of(kmh: Int?, limit: Int?, miles: Boolean): SpeedNow =
        if (miles) SpeedNow(kmh?.let(::displaySpeed), limit?.let { (displaySpeed(it) / 5.0).roundToInt() * 5 }) else SpeedNow(kmh, limit)
  }

  /** Past the limit by [OVER_BY] or more: the speed and the sign's ring turn red. */
  val over: Boolean
    get() = kmh != null && limit != null && kmh >= limit + OVER_BY
}

/** The road's limit in km/h from the route, null when unknown (or [DebugUi.limit]). */
fun roadLimitKmh(uiState: NavigationUiState): Int? =
    DebugUi.limit.value ?: (uiState.currentAnnotation?.speed as? Speed.Value)?.let {
      if (it.unit.name.contains("MILE", ignoreCase = true)) (it.value * 1.609).roundToInt() else it.value.roundToInt()
    }

@Composable
fun rememberSpeedNow(uiState: NavigationUiState): SpeedNow {
  val estimate by AppModule.viewModel.estimatedKmh.collectAsState()
  // No fix for 3 s (a tunnel, GPS lost): the last speed isn't the car's any more, so it goes until
  // the next fix. It used to stay up, 51 km/h through a stop in the GPS gap.
  val fresh by produceState(true, uiState.location?.timestamp) {
    value = true
    delay(STALE_SPEED_MS)
    value = false
  }
  val forcedSpeed by DebugUi.speed.collectAsState()
  val kmh = forcedSpeed ?: if (!fresh) null else uiState.location?.speed?.value?.let { (it * 3.6).roundToInt().coerceAtLeast(0) } ?: estimate
  // Read here so a forced limit redraws at once.
  DebugUi.limit.collectAsState().value
  val units by AppModule.prefs.units.collectAsState()
  return SpeedNow.of(kmh, roadLimitKmh(uiState), units.miles)
}

/** The red of each game's over-limit sign ring, for the speed too. */
internal fun SkinSpec.overRed(): Color = when (skin) { Skin.GTA -> Gta.Alert; Skin.GTA6 -> Vi.Alert; Skin.RDR -> Rdr.Red; Skin.ALGO -> com.thealgothrim.overworld.ui.algo.Algo.Alert }

private fun SkinSpec.hudWhite(): Color = when (skin) { Skin.GTA -> Gta.White; Skin.GTA6 -> Vi.White; Skin.RDR -> Rdr.White; Skin.ALGO -> com.thealgothrim.overworld.ui.algo.Algo.White }

private fun SkinSpec.speedFont() = when (skin) { Skin.GTA -> GameFonts.condensed; Skin.GTA6 -> Vi.condensedBold; Skin.RDR -> GameFonts.lino; Skin.ALGO -> com.thealgothrim.overworld.ui.algo.Algo.displayBold }

private fun SkinSpec.unitFont() = when (skin) { Skin.GTA -> GameFonts.condensed; Skin.GTA6 -> Vi.condensed; Skin.RDR -> GameFonts.hapna; Skin.ALGO -> com.thealgothrim.overworld.ui.algo.Algo.sansSemiBold }

/**
 * The speed, everywhere it shows (phone and car): one circle in the world's own sign art with the
 * live speed as the big number inside, and the road's limit as a smaller sign overlapping its
 * lower-right rim. Over the limit the circle takes the world's red sign and the number turns red,
 * fading across like the signs. No limit known: the circle alone. Settings > Navigation turns the
 * speed and the limit off on their own; on a walk neither shows.
 */
@Composable
fun SpeedBadge(spec: SkinSpec, uiState: NavigationUiState, modifier: Modifier = Modifier, size: Dp = 64.dp) {
  val walking = AppModule.viewModel.tripMode.collectAsState().value == com.thealgothrim.overworld.routing.TravelMode.WALK && uiState.isNavigating()
  if (walking) return
  SpeedCircle(spec, rememberSpeedNow(uiState), size, modifier.padding(horizontal = 4.dp))
}

/** The circle's size on the car screen: a glance-size dial, a little bigger than the phone's. */
val CAR_SPEED_CIRCLE = 76.dp

/** Where the badge centres, as a share of the dial: past the 45-degree rim point (0.854), so it
 * clears the dial's number and its "KM/H" while still overlapping the ring. */
private const val BADGE_AT = 0.93f

@Composable
fun SpeedCircle(spec: SkinSpec, speed: SpeedNow, size: Dp, modifier: Modifier = Modifier) {
  val showSpeed by AppModule.prefs.showSpeed.collectAsState()
  val showLimit by AppModule.prefs.showLimit.collectAsState()
  val kmh = speed.kmh.takeIf { showSpeed }
  val limit = speed.limit.takeIf { showLimit }
  if (kmh == null) {
    // No speed (none yet, or the setting is off): the limit sign on its own, as before.
    if (limit != null) LimitSign(spec, limit, speed.over, size * 0.72f, modifier)
    return
  }
  // The badge is the old limit sign at about its old size (33 dp on a 64 dp dial), not a token.
  val badge = size * 0.52f
  // Lower right, overlapping the rim (see BADGE_AT).
  val reach = size * BADGE_AT + badge / 2
  Box(modifier.size(if (limit != null) reach else size)) {
    SpeedDial(spec, kmh, speed.over, size)
    if (limit != null) {
      val at = size * BADGE_AT - badge / 2
      // A dark collar cuts the badge out of the circle's rim so the two read as separate signs.
      Box(Modifier.padding(start = at, top = at).size(badge).background(Shade.Black80, CircleShape).padding(1.5.dp)) {
        LimitSign(spec, limit, speed.over, badge - 3.dp, Modifier)
      }
    }
  }
}

/**
 * The circle itself: the world's blank limit sign with the live speed in it, set exactly as the
 * numbers on Gaurav's signs are (same font, same box, same place: see [signNumber]), so the dial
 * and the limit badge on its rim read as one set. GTA V's "LIMIT" and "KM/H" both stay, as on his
 * signs (Gaurav, 18 Dec: without "LIMIT" the dial looked empty and its number wide).
 */
@Composable
private fun SpeedDial(spec: SkinSpec, kmh: Int, over: Boolean, size: Dp) {
  val redness by animateFloatAsState(if (over) 1f else 0f, tween(350), label = "speed")
  val blank =
      when (spec.skin) {
        Skin.GTA -> R.drawable.limit_blank_gta to R.drawable.limit_blank_gta_over
        Skin.GTA6 -> R.drawable.limit_blank_gta6 to R.drawable.limit_blank_gta6_over
        Skin.RDR, Skin.ALGO -> R.drawable.limit_blank_rdr to R.drawable.limit_blank_rdr_over
      }
  val normal = ImageBitmap.imageResource(blank.first)
  val red = ImageBitmap.imageResource(blank.second)
  val face = rememberSignFace(spec)
  Canvas(Modifier.size(size)) {
    val d = this.size.minDimension
    if (spec.algo) {
      drawAlgoSign(spec, kmh.toString(), redness, d, face)
      return@Canvas
    }
    val box = androidx.compose.ui.unit.IntSize(d.toInt(), d.toInt())
    drawImage(normal, dstSize = box, filterQuality = FilterQuality.High)
    if (redness > 0f) drawImage(red, dstSize = box, alpha = redness, filterQuality = FilterQuality.High)
    val ink = if (spec.rdr) Rdr.SignCream else Color.White
    signNumber(spec, kmh.toString(), d, face, androidx.compose.ui.graphics.lerp(ink, spec.overRed(), redness), centre = dialCentre(spec))
  }
}

/** Gaurav's signs (tools/signs/, cut by tools/make_limit_signs.py): (normal, over the limit). */
private val GTA6_SIGNS =
    mapOf(
        10 to (R.drawable.limit_gta6_10 to R.drawable.limit_gta6_10_over),
        20 to (R.drawable.limit_gta6_20 to R.drawable.limit_gta6_20_over),
        30 to (R.drawable.limit_gta6_30 to R.drawable.limit_gta6_30_over),
        40 to (R.drawable.limit_gta6_40 to R.drawable.limit_gta6_40_over),
        50 to (R.drawable.limit_gta6_50 to R.drawable.limit_gta6_50_over),
        60 to (R.drawable.limit_gta6_60 to R.drawable.limit_gta6_60_over),
        70 to (R.drawable.limit_gta6_70 to R.drawable.limit_gta6_70_over),
        80 to (R.drawable.limit_gta6_80 to R.drawable.limit_gta6_80_over),
        90 to (R.drawable.limit_gta6_90 to R.drawable.limit_gta6_90_over),
        100 to (R.drawable.limit_gta6_100 to R.drawable.limit_gta6_100_over),
        110 to (R.drawable.limit_gta6_110 to R.drawable.limit_gta6_110_over),
        120 to (R.drawable.limit_gta6_120 to R.drawable.limit_gta6_120_over),
    )
private val GTA_SIGNS =
    mapOf(
        10 to (R.drawable.limit_gta_10 to R.drawable.limit_gta_10_over),
        20 to (R.drawable.limit_gta_20 to R.drawable.limit_gta_20_over),
        30 to (R.drawable.limit_gta_30 to R.drawable.limit_gta_30_over),
        40 to (R.drawable.limit_gta_40 to R.drawable.limit_gta_40_over),
        50 to (R.drawable.limit_gta_50 to R.drawable.limit_gta_50_over),
        60 to (R.drawable.limit_gta_60 to R.drawable.limit_gta_60_over),
        70 to (R.drawable.limit_gta_70 to R.drawable.limit_gta_70_over),
        80 to (R.drawable.limit_gta_80 to R.drawable.limit_gta_80_over),
        90 to (R.drawable.limit_gta_90 to R.drawable.limit_gta_90_over),
        100 to (R.drawable.limit_gta_100 to R.drawable.limit_gta_100_over),
        110 to (R.drawable.limit_gta_110 to R.drawable.limit_gta_110_over),
        120 to (R.drawable.limit_gta_120 to R.drawable.limit_gta_120_over),
    )
private val RDR_SIGNS =
    mapOf(
        10 to (R.drawable.limit_rdr_10 to R.drawable.limit_rdr_10_over),
        20 to (R.drawable.limit_rdr_20 to R.drawable.limit_rdr_20_over),
        30 to (R.drawable.limit_rdr_30 to R.drawable.limit_rdr_30_over),
        40 to (R.drawable.limit_rdr_40 to R.drawable.limit_rdr_40_over),
        50 to (R.drawable.limit_rdr_50 to R.drawable.limit_rdr_50_over),
        60 to (R.drawable.limit_rdr_60 to R.drawable.limit_rdr_60_over),
        70 to (R.drawable.limit_rdr_70 to R.drawable.limit_rdr_70_over),
        80 to (R.drawable.limit_rdr_80 to R.drawable.limit_rdr_80_over),
        90 to (R.drawable.limit_rdr_90 to R.drawable.limit_rdr_90_over),
        100 to (R.drawable.limit_rdr_100 to R.drawable.limit_rdr_100_over),
        110 to (R.drawable.limit_rdr_110 to R.drawable.limit_rdr_110_over),
        120 to (R.drawable.limit_rdr_120 to R.drawable.limit_rdr_120_over),
    )

/**
 * Where the art puts its number, as shares of the sign (measured by tools/make_limit_signs.py):
 * centre x, centre y, ink height, ink width, for two- and three-digit limits.
 */
/** The GTA art's numbers are a heavy, wide sans; Barlow SemiBold is the closest bundled face. */
private val GTA_SIGN_FONT = androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(R.font.barlow_semibold))
/** The GTA VI art's numbers are a bold grotesk, like Inter Bold. */
private val GTA6_SIGN_FONT = androidx.compose.ui.text.font.FontFamily(androidx.compose.ui.text.font.Font(R.font.inter_bold))

/**
 * Where the live speed sits in its dial, down from the top. The limit signs' own places (below) are
 * up to 3% off the ring's middle, which showed on the car's screen (Gaurav's Curvv drive, 23 Dec):
 * GTA VI's number rode high, GTA V's and Red Dead's low. The dial centres its number on the ring;
 * GTA V's goes midway between "LIMIT" and "KM/H", or it would touch "LIMIT".
 */
private fun dialCentre(spec: SkinSpec): Offset = Offset(0.5f, if (spec.skin == Skin.GTA) 0.51f else 0.5f)

private data class NumberBox(val x: Float, val y: Float, val height: Float, val width: Float)
private val GTA_NUMBER = NumberBox(0.501f, 0.521f, 0.412f, 0.522f) to NumberBox(0.501f, 0.513f, 0.415f, 0.618f)
private val RDR_NUMBER = NumberBox(0.502f, 0.509f, 0.448f, 0.413f) to NumberBox(0.502f, 0.508f, 0.420f, 0.520f)
private val GTA6_NUMBER = NumberBox(0.506f, 0.469f, 0.330f, 0.492f) to NumberBox(0.502f, 0.483f, 0.325f, 0.613f)
// Algothrim has no drawn set: centred in its ring, about the GTA numbers' size.
private val ALGO_NUMBER = NumberBox(0.5f, 0.5f, 0.40f, 0.50f) to NumberBox(0.5f, 0.5f, 0.37f, 0.60f)

/**
 * The limit sign, exactly as Gaurav drew it for each game (10 to 120 km/h), fading to his red
 * version when over the limit. A limit his set doesn't have (25, 65...) is drawn on his sign with
 * the number painted out, at the size and place his numbers sit.
 */
@Composable
private fun LimitSign(spec: SkinSpec, limit: Int, over: Boolean, size: Dp, modifier: Modifier) {
  val redness by animateFloatAsState(if (over) 1f else 0f, tween(350), label = "limit")
  if (spec.algo) {
    AlgoLimitSign(spec, limit, redness, size, modifier)
    return
  }
  val art = when (spec.skin) { Skin.GTA -> GTA_SIGNS; Skin.GTA6 -> GTA6_SIGNS; Skin.RDR, Skin.ALGO -> RDR_SIGNS }[limit]
  val blank =
      when (spec.skin) {
        Skin.GTA -> R.drawable.limit_blank_gta to R.drawable.limit_blank_gta_over
        Skin.GTA6 -> R.drawable.limit_blank_gta6 to R.drawable.limit_blank_gta6_over
        Skin.RDR, Skin.ALGO -> R.drawable.limit_blank_rdr to R.drawable.limit_blank_rdr_over
      }
  val (normalId, overId) = art ?: blank
  val normal = ImageBitmap.imageResource(normalId)
  val red = ImageBitmap.imageResource(overId)
  val face = rememberSignFace(spec)
  Canvas(modifier.size(size)) {
    val d = this.size.minDimension.toInt()
    val box = androidx.compose.ui.unit.IntSize(d, d)
    drawImage(normal, dstSize = box, filterQuality = FilterQuality.High)
    if (redness > 0f) drawImage(red, dstSize = box, alpha = redness, filterQuality = FilterQuality.High)
    if (art != null) return@Canvas

    signNumber(spec, limit.toString(), d.toFloat(), face, if (spec.rdr) Rdr.SignCream else Color.White)
  }
}

/**
 * A number set as Gaurav's signs set theirs: it fills exactly the box the art's numbers fill
 * (height and width, measured by tools/make_limit_signs.py), bold and wide for the GTAs, tall and
 * narrow for Red Dead. For a limit his set doesn't have (25, 65...) and for the speed dial, which
 * passes its own [centre] (see [dialCentre]).
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.signNumber(
    spec: SkinSpec, digits: String, d: Float, face: android.graphics.Typeface, color: Color, centre: Offset? = null,
) {
  val place = when (spec.skin) { Skin.GTA -> GTA_NUMBER; Skin.GTA6 -> GTA6_NUMBER; Skin.RDR -> RDR_NUMBER; Skin.ALGO -> ALGO_NUMBER }.let { if (digits.length > 2) it.second else it.first }
  // Measured by the digits' own ink (Paint.getTextBounds). Compose's getPathForRange is the line's
  // box, ascent to descent, which set every number at about half the height of Gaurav's.
  val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
    typeface = face
    textSize = 100f
    this.color = color.toArgb()
  }
  val ink = android.graphics.Rect().also { paint.getTextBounds(digits, 0, digits.length, it) }
  val sy = place.height * d / ink.height()
  // One digit (a crawl at 5 km/h) keeps the two-digit height; its width follows its own shape.
  val sx = if (digits.length == 1) sy else (place.width * d / ink.width()).coerceIn(sy * 0.7f, sy * 1.3f)
  drawIntoCanvas { canvas ->
    val n = canvas.nativeCanvas
    n.save()
    n.translate((centre?.x ?: place.x) * d, (centre?.y ?: place.y) * d)
    n.scale(sx, sy)
    n.drawText(digits, -ink.exactCenterX(), -ink.exactCenterY(), paint)
    n.restore()
  }
}

/** The typeface each world's sign numbers are set in (see [signNumber]). */
@Composable
private fun rememberSignFace(spec: SkinSpec): android.graphics.Typeface {
  val context = androidx.compose.ui.platform.LocalContext.current
  return androidx.compose.runtime.remember(spec.skin) {
    when (spec.skin) {
      Skin.GTA -> runCatching { androidx.core.content.res.ResourcesCompat.getFont(context, R.font.barlow_semibold) }.getOrNull()
      Skin.GTA6 -> runCatching { androidx.core.content.res.ResourcesCompat.getFont(context, R.font.inter_bold) }.getOrNull()
      Skin.RDR -> runCatching { android.graphics.Typeface.createFromAsset(context.assets, "fonts/rdr-lino.ttf") }.getOrNull()
      Skin.ALGO -> runCatching { androidx.core.content.res.ResourcesCompat.getFont(context, R.font.montserrat_bold) }.getOrNull()
    } ?: android.graphics.Typeface.DEFAULT_BOLD
  }
}

/**
 * Algothrim's limit sign, drawn here (there's no hand-drawn set for it): a black disc with a crimson
 * rim and the number in white Montserrat; over the limit the disc fills crimson and the rim turns
 * white, fading across like the other worlds' signs.
 */
@Composable
private fun AlgoLimitSign(spec: SkinSpec, limit: Int, redness: Float, size: Dp, modifier: Modifier) {
  val face = rememberSignFace(spec)
  Canvas(modifier.size(size)) { drawAlgoSign(spec, limit.toString(), redness, this.size.minDimension, face) }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAlgoSign(
    spec: SkinSpec, digits: String, redness: Float, d: Float, face: android.graphics.Typeface,
) {
  val c = Offset(d / 2f, d / 2f)
  val ring = d * 0.11f
  val fill = androidx.compose.ui.graphics.lerp(com.thealgothrim.overworld.ui.algo.Algo.Ground, com.thealgothrim.overworld.ui.algo.Algo.Crimson, redness)
  val rim = androidx.compose.ui.graphics.lerp(com.thealgothrim.overworld.ui.algo.Algo.Crimson, Color.White, redness)
  drawCircle(fill, d / 2f, c)
  drawCircle(rim, d / 2f - ring / 2f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(ring))
  signNumber(spec, digits, d, face, Color.White)
}

/** A camera's limit for a small chip: "60", "~50" when guessed from the road's type, null unknown. */
fun com.thealgothrim.overworld.traffic.CameraLimit?.shortLabel(): String? = this?.kmh?.let { if (guessed) "~$it" else "$it" }

/** A camera's limit in words: "limit 60", "limit likely 50", "limit unknown". */
fun com.thealgothrim.overworld.traffic.CameraLimit?.longLabel(): String =
    when {
      this?.kmh == null -> tr("limit unknown")
      guessed -> tr("limit likely {0}", kmh)
      else -> tr("limit {0}", kmh)
    }
