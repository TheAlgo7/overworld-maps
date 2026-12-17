package com.thealgothrim.overworld.ui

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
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
  return "+${formatDuration(delay)} of traffic"
}

/** A line between the parts of one HUD card (turn, "Then", alert), like Google's turn card. */
@Composable
fun CardDivider(spec: SkinSpec, modifier: Modifier = Modifier) {
  Box(
      modifier.fillMaxWidth()
          .padding(horizontal = when (spec.skin) { Skin.GTA -> 0.dp; Skin.GTA6, Skin.ALGO -> 16.dp; Skin.RDR -> 5.dp })
          .height(1.dp)
          .background(when (spec.skin) { Skin.GTA -> Color(0x24FFFFFF); Skin.GTA6, Skin.ALGO -> Color(0x1FFFFFFF); Skin.RDR -> Rdr.Grey.copy(alpha = 0.35f) })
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
            RoadFeatureKind.SPEED_CAMERA -> "Speed camera"
            // TomTom names the queue ("Stationary traffic", "Queuing traffic"); say that instead of
            // "Traffic jam" plus the same thing again underneath.
            RoadFeatureKind.JAM -> feature.description?.takeIf { it.isNotBlank() && it.length < 28 } ?: "Traffic jam"
            else -> feature.kind.label
          }
      SkinText("$what ahead", spec.body, textSize, spec.fg)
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
  /** Past the limit by [OVER_BY] or more: the speed and the sign's ring turn red. */
  val over: Boolean
    get() = kmh != null && limit != null && kmh >= limit + OVER_BY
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
  val kmh = if (!fresh) null else uiState.location?.speed?.value?.let { (it * 3.6).roundToInt().coerceAtLeast(0) } ?: estimate
  val limit = (uiState.currentAnnotation?.speed as? Speed.Value)?.let {
    if (it.unit.name.contains("MILE", ignoreCase = true)) (it.value * 1.609).roundToInt() else it.value.roundToInt()
  }
  // Both in the chosen units (mph with miles), the limit to the nearest 5 like a real sign.
  val units by AppModule.prefs.units.collectAsState()
  if (units.miles) return SpeedNow(kmh?.let(::displaySpeed), limit?.let { (displaySpeed(it) / 5.0).roundToInt() * 5 })
  return SpeedNow(kmh, limit)
}

/** The red of each game's over-limit sign ring, for the speed too. */
internal fun SkinSpec.overRed(): Color = when (skin) { Skin.GTA -> Color(0xFFE8262B); Skin.GTA6 -> Color(0xFFF92F45); Skin.RDR -> Color(0xFFCC0000); Skin.ALGO -> Color(0xFFFF3B5F) }

private fun SkinSpec.hudWhite(): Color = when (skin) { Skin.GTA -> Gta.White; Skin.GTA6 -> Vi.White; Skin.RDR -> Rdr.White; Skin.ALGO -> com.thealgothrim.overworld.ui.algo.Algo.White }

private fun SkinSpec.speedFont() = when (skin) { Skin.GTA -> GameFonts.condensed; Skin.GTA6 -> Vi.condensedBold; Skin.RDR -> GameFonts.lino; Skin.ALGO -> com.thealgothrim.overworld.ui.algo.Algo.displayBold }

private fun SkinSpec.unitFont() = when (skin) { Skin.GTA -> GameFonts.condensed; Skin.GTA6 -> Vi.condensed; Skin.RDR -> GameFonts.hapna; Skin.ALGO -> com.thealgothrim.overworld.ui.algo.Algo.sansSemiBold }

/**
 * Speed on the phone, floating on the map with no box: the current speed in outlined numerals
 * (like the street name) with the road's limit sign beside it, in the theme's own sign. Over the
 * limit, the sign's ring and the speed turn red.
 */
@Composable
fun SpeedBadge(spec: SkinSpec, uiState: NavigationUiState, modifier: Modifier = Modifier) {
  val speed = rememberSpeedNow(uiState)
  // Settings > Navigation: the speedometer and the limit sign each turn off on their own. On a
  // walk neither means anything.
  val walking = AppModule.viewModel.tripMode.collectAsState().value == com.thealgothrim.overworld.routing.TravelMode.WALK && uiState.isNavigating()
  if (walking) return
  val showSpeed by AppModule.prefs.showSpeed.collectAsState()
  val showLimit by AppModule.prefs.showLimit.collectAsState()
  val kmh = speed.kmh.takeIf { showSpeed }
  val limit = speed.limit.takeIf { showLimit }
  if (kmh == null && limit == null) return
  Row(modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    if (kmh != null) {
      SpeedReadout(spec, kmh, color = if (speed.over) spec.overRed() else spec.hudWhite(), height = 38.dp)
      if (limit != null) Spacer(Modifier.width(6.dp))
    }
    if (limit != null) LimitSign(spec, limit, speed.over, 36.dp, Modifier)
  }
}

/**
 * The car screen's speedometer: the speed in big outlined numerals with the unit beside it on the
 * same line, like a car's digital speedometer. It stands above the time card in the bottom-left
 * corner; red past the limit. Nothing when there's no speed yet.
 */
@Composable
fun Speedometer(spec: SkinSpec, speed: SpeedNow, modifier: Modifier = Modifier) {
  val showSpeed by AppModule.prefs.showSpeed.collectAsState()
  if (!showSpeed) return
  val kmh = speed.kmh ?: return
  val measurer = rememberTextMeasurer()
  val density = androidx.compose.ui.platform.LocalDensity.current
  val outline = with(density) { (if (spec.rdr) 1.5.dp else 2.dp).toPx() }
  val text = kmh.toString()
  val number = measurer.measure(text, TextStyle(fontFamily = spec.speedFont(), fontSize = 30.sp))
  val unitText = speedUnit(spec.rdr)
  val unit = measurer.measure(unitText, TextStyle(fontFamily = spec.unitFont(), fontSize = 12.sp))
  // Placed by the letters' own outlines: line boxes carry uneven space above and below.
  val numberInk = number.multiParagraph.getPathForRange(0, text.length).getBounds()
  val unitInk = unit.multiParagraph.getPathForRange(0, unitText.length).getBounds()
  val gap = with(density) { 6.dp.toPx() }
  val width = with(density) { (numberInk.width + gap + unitInk.width + outline * 2).toDp() }
  val height = with(density) { (numberInk.height + outline * 2).toDp() }
  val fill = if (speed.over) spec.overRed() else spec.hudWhite()
  Canvas(modifier.width(width).height(height)) {
    // Number and unit stand on one line (their ink bottoms).
    val foot = size.height - outline
    val numberAt = Offset(outline - numberInk.left, foot - numberInk.bottom)
    val unitAt = Offset(outline + numberInk.width + gap - unitInk.left, foot - unitInk.bottom)
    val edge = Stroke(width = outline * 2, join = androidx.compose.ui.graphics.StrokeJoin.Round)
    drawText(number, Color.Black, numberAt, drawStyle = edge)
    // The stroke style sticks to the laid-out text, so the fill has to be asked for explicitly.
    drawText(number, fill, numberAt, drawStyle = Fill)
    drawText(unit, Color.Black, unitAt, drawStyle = Stroke(width = 1.5.dp.toPx() * 2, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    drawText(unit, if (spec.rdr) Rdr.GreyLight else fill, unitAt, drawStyle = Fill)
  }
}

/** The road's limit sign on the car screen, in the theme's art; red ring past the limit. */
@Composable
fun SpeedLimitSign(spec: SkinSpec, speed: SpeedNow, modifier: Modifier = Modifier) {
  val showLimit by AppModule.prefs.showLimit.collectAsState()
  if (!showLimit) return
  val limit = speed.limit ?: return
  LimitSign(spec, limit, speed.over, 44.dp, modifier)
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

private data class NumberBox(val x: Float, val y: Float, val height: Float, val width: Float)
private val GTA_NUMBER = NumberBox(0.501f, 0.521f, 0.412f, 0.522f) to NumberBox(0.501f, 0.513f, 0.415f, 0.618f)
private val RDR_NUMBER = NumberBox(0.502f, 0.509f, 0.448f, 0.413f) to NumberBox(0.502f, 0.508f, 0.420f, 0.520f)
private val GTA6_NUMBER = NumberBox(0.506f, 0.469f, 0.330f, 0.492f) to NumberBox(0.502f, 0.483f, 0.325f, 0.613f)

/**
 * The phone's speed: the number over "km/h", outlined like the street name, drawn as one block
 * centred by the letters' own outlines so it lines up with the limit sign beside it (text line
 * boxes carry uneven space above and below, which left it sitting high).
 */
@Composable
private fun SpeedReadout(spec: SkinSpec, kmh: Int, color: Color, height: Dp) {
  val measurer = rememberTextMeasurer()
  val density = androidx.compose.ui.platform.LocalDensity.current
  val outline = with(density) { (if (spec.rdr) 1.5.dp else 2.dp).toPx() }
  // GTA VI: the mission HUD's bold condensed numerals, like its race timer.
  val number = measurer.measure(kmh.toString(), TextStyle(fontFamily = spec.speedFont(), fontSize = 21.sp))
  val unit = measurer.measure(speedUnit(spec.rdr), TextStyle(fontFamily = spec.unitFont(), fontSize = 9.sp))
  val numberInk = number.multiParagraph.getPathForRange(0, kmh.toString().length).getBounds()
  val unitInk = unit.multiParagraph.getPathForRange(0, unit.layoutInput.text.length).getBounds()
  val width = with(density) { (maxOf(numberInk.width, unitInk.width, 30.dp.toPx()) + outline * 2).toDp() }
  Canvas(Modifier.width(width).height(height)) {
    val gap = 3.dp.toPx()
    val block = numberInk.height + gap + unitInk.height
    val top = (size.height - block) / 2
    val numberAt = Offset(size.width / 2 - numberInk.center.x, top - numberInk.top)
    val unitAt = Offset(size.width / 2 - unitInk.center.x, top + numberInk.height + gap - unitInk.top)
    val edge = Stroke(width = outline * 2, join = androidx.compose.ui.graphics.StrokeJoin.Round)
    drawText(number, Color.Black, numberAt, drawStyle = edge)
    // The stroke style sticks to the laid-out text, so the fill has to be asked for explicitly.
    drawText(number, color, numberAt, drawStyle = Fill)
    drawText(unit, Color.Black, unitAt, drawStyle = Stroke(width = 1.5.dp.toPx() * 2, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    drawText(unit, if (spec.rdr) Rdr.GreyLight else spec.hudWhite(), unitAt, drawStyle = Fill)
  }
}

/**
 * The limit sign, exactly as Gaurav drew it for each game (10 to 120 km/h), fading to his red
 * version when over the limit. A limit his set doesn't have (25, 65...) is drawn on his sign with
 * the number painted out, at the size and place his numbers sit.
 */
@Composable
private fun LimitSign(spec: SkinSpec, limit: Int, over: Boolean, size: Dp, modifier: Modifier) {
  val redness by animateFloatAsState(if (over) 1f else 0f, tween(350), label = "limit")
  if (spec.algo) {
    AlgoLimitSign(limit, redness, size, modifier)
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
  val measurer = rememberTextMeasurer()
  Canvas(modifier.size(size)) {
    val d = this.size.minDimension.toInt()
    val box = androidx.compose.ui.unit.IntSize(d, d)
    drawImage(normal, dstSize = box, filterQuality = FilterQuality.High)
    if (redness > 0f) drawImage(red, dstSize = box, alpha = redness, filterQuality = FilterQuality.High)
    if (art != null) return@Canvas

    // An odd limit: the number fills exactly the box the art's numbers fill (height and width),
    // so it reads like the rest of the set: bold and wide for the GTAs, tall and narrow for Red Dead.
    val digits = limit.toString()
    val place = when (spec.skin) { Skin.GTA -> GTA_NUMBER; Skin.GTA6 -> GTA6_NUMBER; Skin.RDR, Skin.ALGO -> RDR_NUMBER }.let { if (digits.length > 2) it.second else it.first }
    val style =
        TextStyle(
            fontFamily = when (spec.skin) { Skin.GTA -> GTA_SIGN_FONT; Skin.GTA6 -> GTA6_SIGN_FONT; Skin.RDR, Skin.ALGO -> GameFonts.lino },
            color = if (spec.rdr) Color(0xFFE9DDC6) else Color.White,
            fontSize = 100.sp,
        )
    val layout = measurer.measure(digits, style)
    val ink = layout.multiParagraph.getPathForRange(0, digits.length).getBounds()
    val sy = place.height * d / ink.height
    val sx = (place.width * d / ink.width).coerceIn(sy * 0.7f, sy * 1.3f)
    val at = Offset(place.x * d, place.y * d)
    scale(sx, sy, pivot = at) { drawText(layout, topLeft = at - ink.center) }
  }
}

/**
 * Algothrim's limit sign, drawn here (there's no hand-drawn set for it): a black disc with a crimson
 * rim and the number in white Montserrat; over the limit the disc fills crimson and the rim turns
 * white, fading across like the other worlds' signs.
 */
@Composable
private fun AlgoLimitSign(limit: Int, redness: Float, size: Dp, modifier: Modifier) {
  val measurer = rememberTextMeasurer()
  val digits = limit.toString()
  Canvas(modifier.size(size)) {
    val d = this.size.minDimension
    val c = Offset(this.size.width / 2f, this.size.height / 2f)
    val ring = d * 0.11f
    val fill = androidx.compose.ui.graphics.lerp(Color(0xFF0A0A0B), com.thealgothrim.overworld.ui.algo.Algo.Crimson, redness)
    val rim = androidx.compose.ui.graphics.lerp(com.thealgothrim.overworld.ui.algo.Algo.Crimson, Color.White, redness)
    drawCircle(fill, d / 2f, c)
    drawCircle(rim, d / 2f - ring / 2f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(ring))
    val style = TextStyle(fontFamily = com.thealgothrim.overworld.ui.algo.Algo.sans, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Color.White, fontSize = 100.sp)
    val layout = measurer.measure(digits, style)
    val ink = layout.multiParagraph.getPathForRange(0, digits.length).getBounds()
    // The number fills about 40% of the sign's height, narrower for three digits.
    val k = minOf(d * 0.40f / ink.height, d * (if (digits.length > 2) 0.58f else 0.5f) / ink.width)
    scale(k, k, pivot = c) { drawText(layout, topLeft = c - ink.center) }
  }
}

/** A camera's limit for a small chip: "60", "~50" when guessed from the road's type, null unknown. */
fun com.thealgothrim.overworld.traffic.CameraLimit?.shortLabel(): String? = this?.kmh?.let { if (guessed) "~$it" else "$it" }

/** A camera's limit in words: "limit 60", "limit likely 50", "limit unknown". */
fun com.thealgothrim.overworld.traffic.CameraLimit?.longLabel(): String =
    when {
      this?.kmh == null -> "limit unknown"
      guessed -> "limit likely $kmh"
      else -> "limit $kmh"
    }
