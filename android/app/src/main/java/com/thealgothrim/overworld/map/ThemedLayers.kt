package com.thealgothrim.overworld.map

import android.util.DisplayMetrics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.thealgothrim.overworld.R
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.theme.Skin
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.maplibre.compose.expressions.dsl.asNumber
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.feature
import org.maplibre.compose.expressions.dsl.image
import org.maplibre.compose.expressions.dsl.interpolate
import org.maplibre.compose.expressions.dsl.linear
import org.maplibre.compose.expressions.dsl.zoom
import org.maplibre.compose.expressions.value.IconPitchAlignment
import org.maplibre.compose.expressions.value.IconRotationAlignment
import org.maplibre.compose.expressions.value.LineCap
import org.maplibre.compose.expressions.value.LineJoin
import org.maplibre.compose.expressions.value.SymbolAnchor
import org.maplibre.compose.layers.Anchor
import org.maplibre.compose.layers.LineLayer
import org.maplibre.compose.layers.SymbolLayer
import org.maplibre.compose.location.Location
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.GeoJsonOptions
import org.maplibre.compose.sources.Source
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.util.MaplibreComposable
import kotlin.math.roundToInt
import org.maplibre.spatialk.geojson.Feature
import org.maplibre.spatialk.geojson.FeatureCollection
import org.maplibre.spatialk.geojson.Point
import uniffi.ferrostar.GeographicCoordinate
import com.thealgothrim.overworld.traffic.TrafficSpan
import org.maplibre.compose.expressions.dsl.case
import org.maplibre.compose.expressions.dsl.switch
import org.maplibre.spatialk.units.extensions.inMeters

/** First label layer in every Overworld style; the route is drawn just under it. */
private const val FIRST_LABEL_LAYER = "label-water"
/** An empty marker layer just under the flyovers in every style (prototype/themes.js). */
private const val BRIDGES_LAYER = "bridges-start"

/**
 * MapLibre reads an icon's pixel ratio from the bitmap's density, which Android sets to the phone
 * screen's density, while MapLibre Compose draws the bitmap at the current display's density. On
 * the Android Auto surface those differ (car ~1x, phone ~3x) and icons came out a third of the
 * size. Scale the requested size so the icon lands at the intended dp on either display.
 */
@Composable
internal fun iconSize(size: Dp): Dp {
  val local = LocalDensity.current.density
  val bitmap = DisplayMetrics.DENSITY_DEVICE_STABLE / DisplayMetrics.DENSITY_DEFAULT.toFloat()
  return size * (bitmap / local)
}

private fun widthByZoom(at10: Float, at18: Float) =
    interpolate(linear(), zoom(), 10 to const(at10.dp), 18 to const(at18.dp))

// Everything here is composed again on every animation frame during a trip (the arrow glides
// between GPS fixes). A source handed a new data object sends it to MapLibre again, which re-cuts
// it into tiles, so each source keeps its data object until the data really changes. Sending the
// whole route 60 times a second is what held the map near 30 fps on a trip.

/**
 * The route while driving: only the road still to go, starting at the player marker. The road
 * already driven disappears, the way the waypoint route does in GTA V and on the RDR2 minimap.
 *
 * Two pieces: the far part from [NEAR_METRES] ahead to the end, sent to MapLibre once per
 * [NEAR_METRES] driven, and the short near part from the arrow to there, which follows the arrow
 * every frame. GTA VI's route fades in ahead of the arrow: its first [OverworldTheme.routeFade]
 * metres are a third piece, drawn with a gradient, and the far part starts beyond the fade's reach.
 *
 * [traffic] is cut the same way and drawn over each piece, so a jam starts where the route does.
 * It used to be its own line trimmed every 25 m, and in the Curvv a red jam ran on 25 m behind the
 * arrow.
 */
@Composable
@MaplibreComposable
fun ThemedRouteAhead(
    route: RoutePolyline,
    shown: DisplayedPosition,
    theme: OverworldTheme,
    car: Boolean,
    style: Any,
    /** Stretches on flyovers (metres along [route]): drawn over the bridge; the rest goes under bridges. */
    bridges: List<ClosedFloatingPointRange<Double>> = emptyList(),
    /** Slow and jammed stretches (metres along [route]). */
    traffic: List<TrafficSpan> = emptyList(),
) {
  val fade = theme.routeFade
  val step by remember(shown) { derivedStateOf { ((shown.along ?: 0.0) / NEAR_METRES).toInt() } }
  val cut = remember(route, step, fade) { minOf(route.length, (step + 1) * NEAR_METRES + fade) }
  val far = rememberGeoJsonSource(remember(route, cut) { GeoJsonData.JsonString(lineJson(route.slice(cut, route.length))) })
  val farTraffic = rememberGeoJsonSource(remember(route, cut, traffic) { trafficData(route, traffic, cut, route.length) })
  fun fadeEnd(along: Double) = minOf(along.coerceAtMost(cut) + fade, cut)
  fun nearData(along: Double) = GeoJsonData.JsonString(lineJson(route.slice(fadeEnd(along), cut)))
  fun fadeData(along: Double) = GeoJsonData.JsonString(lineJson(route.slice(along.coerceAtMost(cut), fadeEnd(along))))
  // Traffic on the solid route: from the arrow, or past GTA VI's fade (inside it, see fadeTrafficData).
  fun nearTrafficData(along: Double) = trafficData(route, traffic, fadeEnd(along), cut)
  // And inside the fade, easing in with it, drawn over the fading route.
  fun fadeTrafficData(along: Double) = trafficData(route, traffic, along.coerceAtMost(cut), fadeEnd(along), fadingIn = true)
  // Also fresh for a new map style: MapLibre gets these again when the style reloads.
  val startAlong = remember(route, cut, style) { Snapshot.withoutReadObservation { shown.along } ?: 0.0 }
  // The near pieces are handed to MapLibre straight from the animation, without composing anything.
  val near = rememberGeoJsonSource(remember(route, cut, style) { nearData(startAlong) }, options = GeoJsonOptions(synchronousUpdate = true))
  val nearTraffic =
      rememberGeoJsonSource(remember(route, cut, style, traffic) { nearTrafficData(startAlong) }, options = GeoJsonOptions(synchronousUpdate = true))
  val faded =
      if (fade > 0) {
        rememberGeoJsonSource(
            remember(route, cut, style) { fadeData(startAlong) },
            // Line metrics give the gradient its 0..1 along the piece.
            options = GeoJsonOptions(synchronousUpdate = true, lineMetrics = true),
        )
      } else null
  val fadeTraffic =
      if (fade > 0) rememberGeoJsonSource(remember(route, cut, style, traffic) { fadeTrafficData(startAlong) }, options = GeoJsonOptions(synchronousUpdate = true))
      else null
  // The route on flyovers, still ahead of the arrow (past the fade): drawn again over the bridges.
  // A little longer than the stretch the routing server calls a bridge: the map's own bridge can
  // start a few metres sooner, and the route showed a gap there.
  fun overBridges(along: Double): List<ClosedFloatingPointRange<Double>> {
    val from = fadeEnd(along).coerceAtLeast(along)
    return bridges
        .filter { it.endInclusive + BRIDGE_MARGIN_METRES > from }
        .map { maxOf(it.start - BRIDGE_MARGIN_METRES, from)..(it.endInclusive + BRIDGE_MARGIN_METRES) }
  }
  fun bridgeData(along: Double) =
      GeoJsonData.JsonString(featureCollection(overBridges(along).map { """{"type":"Feature","properties":{},"geometry":${lineGeometry(route.slice(it.start, it.endInclusive))}}""" }))
  fun bridgeTrafficData(along: Double) =
      GeoJsonData.JsonString(featureCollection(overBridges(along).flatMap { trafficFeatures(route, traffic, it.start, it.endInclusive) }))
  // Whether the stretch fading in ahead of the arrow runs onto a flyover. Then it goes over the
  // bridges too: under them, it vanished beneath the deck where the road went up, a gap in the
  // route at every ramp.
  val fadeOnBridge by
      remember(shown, bridges, fade) {
        derivedStateOf {
          val a = shown.along ?: 0.0
          fade > 0 && bridges.any { it.start - BRIDGE_MARGIN_METRES < a + fade && it.endInclusive + BRIDGE_MARGIN_METRES > a }
        }
      }
  val onBridges =
      if (bridges.isEmpty()) null
      else rememberGeoJsonSource(remember(route, bridges, style) { bridgeData(startAlong) }, options = GeoJsonOptions(synchronousUpdate = true))
  val bridgeTraffic =
      if (bridges.isEmpty()) null
      else rememberGeoJsonSource(remember(route, bridges, style, traffic) { bridgeTrafficData(startAlong) }, options = GeoJsonOptions(synchronousUpdate = true))
  LaunchedEffect(near, faded, onBridges, nearTraffic, fadeTraffic, bridgeTraffic, route, cut, traffic) {
    snapshotFlow { shown.along ?: 0.0 }
        .collect {
          near.setData(nearData(it))
          faded?.setData(fadeData(it))
          onBridges?.setData(bridgeData(it))
          if (traffic.isNotEmpty()) {
            nearTraffic.setData(nearTrafficData(it))
            fadeTraffic?.setData(fadeTrafficData(it))
            bridgeTraffic?.setData(bridgeTrafficData(it))
          }
        }
  }
  // Under the flyovers, so a bridge the car drives beneath crosses over the route like in the games.
  RouteLayers(listOf(near, far), "ow-trip", theme, car, anchor = BRIDGES_LAYER, traffic = listOf(nearTraffic, farTraffic))
  faded?.let {
    RouteLayers(emptyList(), "ow-trip-fade", theme, car, it, anchor = if (fadeOnBridge) FIRST_LABEL_LAYER else BRIDGES_LAYER, traffic = listOfNotNull(fadeTraffic))
  }
  onBridges?.let { RouteLayers(listOf(it), "ow-trip-bridge", theme, car, traffic = listOfNotNull(bridgeTraffic)) }
}

/** One distance for both pieces of the route ahead: 300 m is about 18 s at 60 km/h. */
private const val NEAR_METRES = 300.0

/** How much further the route is drawn over a flyover than the routing server's bridge stretch, each end. */
private const val BRIDGE_MARGIN_METRES = 12.0

/** How wide a theme draws its route, as a share of the road. */
private fun routeWidth(theme: OverworldTheme) =
    when (theme.skin) {
      // RDR2 inks its route inside the road, so the road's own ink shows along both edges.
      Skin.RDR -> 0.72f
      // GTA VI's ribbon runs down the middle of its broad roads, about a lane and a half wide.
      Skin.GTA6 -> 0.7f
      // GTA V's route is as wide as the road.
      Skin.GTA -> 1f
      // Algothrim's ribbon runs inside its graphite roads, the road showing along both edges.
      Skin.ALGO -> 0.78f
    }

/**
 * The themed route line over [sources], all casings under all lines so pieces of one route join
 * without a seam. [faded]: the piece just ahead of the arrow, drawn fading in (GTA VI). [traffic]:
 * the slow and jammed stretches of these pieces (see [trafficData]), recoloured on top.
 */
@Composable
@MaplibreComposable
private fun RouteLayers(
    sources: List<Source>,
    id: String,
    theme: OverworldTheme,
    car: Boolean,
    faded: Source? = null,
    anchor: String = FIRST_LABEL_LAYER,
    traffic: List<Source> = emptyList(),
) {
  val k = routeWidth(theme)
  val lineAt10 = (if (car) 4.5f else 3.5f) * k
  val lineAt18 = (if (car) 15f else 12f) * k
  val lineWidth = widthByZoom(lineAt10, lineAt18)
  // GTA VI: a thin brighter edge each side ([OverworldTheme.routeEdge] of the width); the others: a
  // classic outline. Opaque either way, so the route's pieces join without a seam where they overlap.
  val edge = theme.routeEdge
  val casingWidth =
      if (edge > 0f) widthByZoom(lineAt10 / (1 - 2 * edge), lineAt18 / (1 - 2 * edge))
      else widthByZoom((if (car) 7f else 5.5f) * k, (if (car) 22f else 18f) * k)
  Anchor.Below(anchor) {
    val glow = theme.routeGlow
    if (glow != null && !car) {
      sources.forEachIndexed { i, source ->
        LineLayer(
            id = "$id-glow-$i",
            source = source,
            color = const(glow.copy(alpha = 0.45f)),
            blur = const(8.dp),
            width = widthByZoom(10f, 34f),
            cap = const(LineCap.Round),
            join = const(LineJoin.Round),
        )
      }
    }
    if (theme.routeCasing.alpha > 0f) {
      sources.forEachIndexed { i, source ->
        LineLayer(
            id = "$id-casing-$i",
            source = source,
            color = const(theme.routeCasing),
            width = casingWidth,
            cap = const(LineCap.Round),
            join = const(LineJoin.Round),
        )
      }
      faded?.let {
        LineLayer(
            id = "$id-casing-fade",
            source = it,
            gradient = fadeIn(theme.routeCasing),
            width = casingWidth,
            cap = const(LineCap.Butt),
            join = const(LineJoin.Round),
        )
      }
    }
    if (theme.routeChalk) {
      // Red Dead: chalky red flecks with the map showing through, like the game's (captures 01,
      // 23-24; at the closest zoom it blends to #c45b4b on parchment). Square ends, so the route's
      // pieces meet without overlapping into a darker spot.
      // In the route's colour: red, or the yellow or blue picked in Settings > Route colour.
      // One layer per colour the world offers, each with its own fixed texture; Settings only shows
      // one and hides the rest. Changing the texture of a live layer mid-trip left the car screen
      // with no route, or one that came and went, and new layers per colour crashed on the shared
      // route source (DHU, 23 Nov).
      val lines = remember(theme.id) {
        com.thealgothrim.overworld.theme.ThemeStore.routeLines(theme.id).let { if (theme.routeLine in it) it else it + theme.routeLine }
      }
      lines.forEachIndexed { k, colour ->
        val chalk = remember(colour) { chalkPattern(colour) }
        val pattern = image(chalk)
        sources.forEachIndexed { i, source ->
          LineLayer(
              id = "$id-line-$i-c$k",
              source = source,
              pattern = pattern,
              width = lineWidth,
              cap = const(LineCap.Butt),
              join = const(LineJoin.Round),
              visible = colour == theme.routeLine,
          )
        }
      }
    } else {
      sources.forEachIndexed { i, source ->
        LineLayer(
            id = "$id-line-$i",
            source = source,
            color = const(theme.routeLine),
            width = lineWidth,
            cap = const(LineCap.Round),
            join = const(LineJoin.Round),
        )
      }
    }
    faded?.let {
      LineLayer(
          id = "$id-line-fade",
          source = it,
          gradient = fadeIn(theme.routeLine),
          width = lineWidth,
          // Square ends: a round cap would poke out solid in front of the arrow.
          cap = const(LineCap.Butt),
          join = const(LineJoin.Round),
      )
    }
    // Traffic, like Google's route line: the slow and jammed stretches recoloured across the
    // route's whole band. GTA V's casing is the route's own purple, so a red line only the inner
    // width left purple down both sides of every jam; GTA VI's thin edge takes a paler tint of the
    // traffic colour; Red Dead keeps its ink outline round it. Each stretch eases in and out of the
    // route's own colour (see trafficFeatures), so a jam blends in instead of starting on a hard edge.
    val wholeBand = edge == 0f && theme.routeCasing == theme.routeLine
    traffic.forEachIndexed { i, source ->
      if (edge > 0f) {
        LineLayer(
            id = "$id-traffic-edge-$i",
            source = source,
            color = trafficColour(theme, tint = 0.4f),
            opacity = feature["a"].asNumber(),
            width = casingWidth,
            cap = const(LineCap.Butt),
            join = const(LineJoin.Round),
        )
      }
      LineLayer(
          id = "$id-traffic-$i",
          source = source,
          color = trafficColour(theme),
          opacity = feature["a"].asNumber(),
          width = if (wholeBand) casingWidth else lineWidth,
          cap = const(LineCap.Butt),
          join = const(LineJoin.Round),
      )
    }
  }
}

/**
 * Red Dead's route texture: the route's colour (the game's red, COLOR_RED #CC0000, or its yellow
 * or blue from Settings > Route colour) in flecks of different strength,
 * a little lighter and darker in places, thinning out at both edges. MapLibre scales a line
 * pattern to the line's width, so it reads the same at every zoom.
 */
private fun chalkPattern(base: Color): ImageBitmap {
  val r0 = (base.red * 255).toInt()
  val g0 = (base.green * 255).toInt()
  val b0 = (base.blue * 255).toInt()
  fun mix(c: Int, to: Int, f: Float) = (c + (to - c) * f).toInt().coerceIn(0, 255)
  val w = 64
  val h = 16
  val rnd = java.util.Random(23)
  val pixels =
      IntArray(w * h) { i ->
        val y = i / w
        val fromEdge = minOf(y, h - 1 - y)
        val n = rnd.nextFloat()
        val (r, g, b) =
            when {
              // A few lighter and darker flecks of the route's colour (for red: about #D82E2E, #A80000).
              n < 0.12f -> Triple(mix(r0, 255, 0.18f), mix(g0, 255, 0.18f), mix(b0, 255, 0.18f))
              n > 0.9f -> Triple(mix(r0, 0, 0.18f), mix(g0, 0, 0.18f), mix(b0, 0, 0.18f))
              else -> Triple(r0, g0, b0)
            }
        // 55-100% strength, about 78% on average, sparser towards both edges: over the road's dark
        // ink a weaker red read as maroon, where the game's route reads red (capture 01).
        val solid = 0.55f + 0.45f * rnd.nextFloat()
        val edge = when (fromEdge) { 0 -> 0.35f; 1 -> 0.7f; else -> 1f }
        val a = (255 * (solid * edge).coerceIn(0f, 1f)).toInt()
        (a shl 24) or (r shl 16) or (g shl 8) or b
      }
  return android.graphics.Bitmap.createBitmap(pixels, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

/**
 * The last stretch off the road, from where the route meets the road to the waypoint: Red Dead's
 * thin dashed red line across open ground (capture 26); GTA VI's route broken into blocks as wide as
 * the route itself, short gaps between (launch captures 04, 46, 49: over water and off-road); and
 * Algothrim's the same in its crimson. In the route's colour, whichever Settings picked.
 */
@Composable
@MaplibreComposable
fun ThemedLastLeg(from: GeographicCoordinate, to: GeographicCoordinate, theme: OverworldTheme, car: Boolean) {
  val source = rememberGeoJsonSource(remember(from, to) { GeoJsonData.JsonString(lineJson(listOf(from, to))) })
  val blocks = theme.skin == Skin.GTA6 || theme.skin == Skin.ALGO
  val k = routeWidth(theme)
  Anchor.Below(FIRST_LABEL_LAYER) {
    LineLayer(
        id = "ow-last-leg",
        source = source,
        color = const(theme.routeLine),
        width =
            if (blocks) widthByZoom((if (car) 4.5f else 3.5f) * k, (if (car) 15f else 12f) * k)
            else widthByZoom(if (car) 1.6f else 1.3f, if (car) 4.2f else 3.4f),
        // In line widths: a block a little longer than the route is wide, a gap half as long.
        dasharray = const(if (blocks) listOf<Number>(1.3, 0.55) else listOf<Number>(3, 2)),
        cap = const(LineCap.Butt),
        join = const(LineJoin.Round),
    )
  }
}

/**
 * The colour of a traffic stretch from its "level": amber slow, red heavy, darkest where closed.
 * Red Dead and Algothrim have their own (their routes are red already). [tint]: mixed that far
 * towards white, for GTA VI's paler route edge.
 */
private fun trafficColour(theme: OverworldTheme, tint: Float = 0f) =
    // Red Dead's jam: burnt orange, darker where closed. Its crimson jam sat on the red route and
    // barely showed (Gaurav, 17 Dec: "use burnt orange for red dead jams"); maroon and black sank
    // into the ink roads before that (RDR2 - 09; review, 5 Dec).
    // Algothrim's route is already crimson, so its jams go amber to orange, the heaviest burnt
    // orange: the red jam was the route's own colour, nothing showed (Algothrim - 09).
    (when (theme.skin) {
          Skin.RDR -> listOf(Color(0xFFD08A1E), Color(0xFFCC5500), Color(0xFF9E3D08))
          Skin.ALGO -> listOf(Color(0xFFFFC233), Color(0xFFFF7A1A), Color(0xFFC24A00))
          else -> listOf(Color(0xFFFFB020), Color(0xFFFF3B30), Color(0xFF8F0E1A))
        })
        .map { const(lerp(it, Color.White, tint)) }
        .let { (slow, heavy, closed) -> switch(feature["level"].asNumber(), case(3, closed), case(2, heavy), fallback = slow) }

/** The slow and jammed stretches of [route] between [from] and [to] metres, one feature each with its level. */
private fun trafficData(route: RoutePolyline, spans: List<TrafficSpan>, from: Double, to: Double, fadingIn: Boolean = false) =
    GeoJsonData.JsonString(featureCollection(trafficFeatures(route, spans, from, to, fadingIn)))

/**
 * Each stretch in pieces: [TRAFFIC_FADE_M] at each end, centred on where the jam starts and stops,
 * in [TRAFFIC_FADE_STEPS] steps of rising strength ("a", the layer's opacity), and the middle solid.
 * A hard-edged block of colour on the route read harsh (Gaurav, 17 Dec: "merge traffic line color
 * to our route color softly"). Next to each other, a busy stretch fading out and a jam fading in
 * blend amber into red. A line gradient can't take each stretch's own colour, so it's steps.
 */
private fun trafficFeatures(
    route: RoutePolyline,
    spans: List<TrafficSpan>,
    from: Double,
    to: Double,
    /** [from]..[to] is GTA VI's fade ahead of the arrow: the traffic eases in with the route ([fadeInAlpha]). */
    fadingIn: Boolean = false,
): List<String> {
  val out = ArrayList<String>()
  fun add(s: Double, e: Double, level: Int, alpha: Double) {
    out += """{"type":"Feature","properties":{"level":$level,"a":${"%.3f".format(java.util.Locale.US, alpha)}},"geometry":${lineGeometry(route.slice(s, e))}}"""
  }
  fun piece(a: Double, b: Double, level: Int, alpha: Double) {
    val s = maxOf(a, from, 0.0)
    val e = minOf(b, to, route.length)
    if (e - s < 0.5) return
    if (!fadingIn || to - from < 1.0) return add(s, e, level, alpha)
    // In small steps, each as strong as the route's own fade is there: a jam reaching the arrow
    // stopped dead where GTA VI's fade ended (Gaurav, 17 Dec, the hard red edge at a signal).
    for ((x, y) in fadeSteps(from, to, s, e)) {
      val k = fadeInAlpha(((x + y) / 2 - from) / (to - from))
      if (k > 0.01) add(x, y, level, alpha * k)
    }
  }
  for (span in spans) {
    val a = span.from - TRAFFIC_FADE_M / 2
    val b = span.to + TRAFFIC_FADE_M / 2
    if (b < from || a > to) continue
    val fade = minOf(TRAFFIC_FADE_M, (b - a) / 2)
    val step = fade / TRAFFIC_FADE_STEPS
    for (i in 0 until TRAFFIC_FADE_STEPS) {
      val t = (i + 0.5) / TRAFFIC_FADE_STEPS
      val alpha = t * t * (3 - 2 * t)
      piece(a + i * step, a + (i + 1) * step, span.level, alpha)
      piece(b - (i + 1) * step, b - i * step, span.level, alpha)
    }
    piece(a + fade, b - fade, span.level, 1.0)
  }
  return out
}

/**
 * The part [s]..[e] of the fade [from]..[to], cut at the fade's own steps. Counted by step, never by
 * walking a position forward: worked out from the position, a step's end could round to where the
 * step began, and the walk stood still for ever, adding pieces until the memory ran out (0.7.2, in
 * GTA VI with a jam at the arrow).
 */
internal fun fadeSteps(from: Double, to: Double, s: Double, e: Double): List<Pair<Double, Double>> {
  val step = (to - from) / FADE_IN_STEPS
  return (0 until FADE_IN_STEPS).mapNotNull { i ->
    val a = maxOf(s, from + i * step)
    val b = minOf(e, if (i == FADE_IN_STEPS - 1) to else from + (i + 1) * step)
    if (b - a > 0.01) a to b else null
  }
}

/** How strong GTA VI's route is at [p] (0 at the arrow, 1 where the fade ends), as [fadeIn] draws it. */
private fun fadeInAlpha(p: Double): Double =
    when {
      p <= 0.15 -> 0.0
      p <= 0.55 -> 0.45 * (p - 0.15) / 0.4
      else -> 0.45 + 0.55 * (minOf(p, 1.0) - 0.55) / 0.45
    }

private const val FADE_IN_STEPS = 16

/** How far a traffic stretch takes to blend in or out of the route's colour, in metres. */
private const val TRAFFIC_FADE_M = 90.0
private const val TRAFFIC_FADE_STEPS = 9

private fun featureCollection(features: List<String>) = """{"type":"FeatureCollection","features":[${features.joinToString(",")}]}"""

/**
 * Clear at the arrow to [color] at the end of the piece, easing in like GTA VI's route does just
 * ahead of the player.
 */
private fun fadeIn(color: Color) =
    interpolate(
        linear(),
        feature.lineProgress(),
        0 to const(color.copy(alpha = 0f)),
        // Clear ground in front of the arrow first, as on the game's minimap (official trailer
        // k0520, k0977): rising from the arrow, a faint pink touched it on the car (review, 5 Dec).
        0.15 to const(color.copy(alpha = 0f)),
        0.55 to const(color.copy(alpha = color.alpha * 0.45f)),
        1 to const(color),
    )

private fun lineJson(points: List<GeographicCoordinate>): String =
    """{"type":"FeatureCollection","features":[{"type":"Feature","properties":{},"geometry":${lineGeometry(points)}}]}"""

private fun lineGeometry(points: List<GeographicCoordinate>): String {
  val coords = points.joinToString(",") { "[${it.lng},${it.lat}]" }
  return """{"type":"LineString","coordinates":[$coords]}"""
}

/** A whole route drawn at once, with its [traffic]: the directions preview. */
@Composable
@MaplibreComposable
fun ThemedRouteLine(points: List<GeographicCoordinate>, theme: OverworldTheme, car: Boolean, traffic: List<TrafficSpan> = emptyList()) {
  val source = rememberGeoJsonSource(remember(points) { GeoJsonData.JsonString(lineJson(points)) })
  val line = remember(points) { RoutePolyline(points) }
  val jams = rememberGeoJsonSource(remember(line, traffic) { trafficData(line, traffic, 0.0, line.length) })
  RouteLayers(listOf(source), "ow-route", theme, car, traffic = listOf(jams))
}

/**
 * The player marker: Gaurav's drawing of each game's blip (tools/blips/, built by
 * tools/make_pucks.py), turned to the way the car is heading. It stands flat to the screen like the
 * games' radar blips, so the tilted 3D map never squashes it, and it is sized against the route the
 * way the games size theirs (GTA V's arrow is about twice the route's width, GTA VI's disc a little
 * over three times).
 */
@Composable
@MaplibreComposable
fun ThemedPuck(
    shown: DisplayedPosition,
    theme: OverworldTheme,
    car: Boolean,
    style: Any,
    /**
     * Whether the camera follows the car heading-up. The arrow then stands fixed on the screen,
     * pointing straight up, and only the map turns, like Google's. Turned to the route's own
     * direction on the map instead, it went out of step with the camera and leaned into bends.
     */
    headingUp: () -> Boolean,
    /**
     * Whether the car is up on a flyover right now. Off one, the arrow goes under the bridges and
     * the raised buildings like the route does, so a flyover passes over it (Gaurav, 23 Nov: it
     * floated over the decks); on one, it stays over them. True when that can't be known (no trip).
     */
    overBridge: () -> Boolean = { true },
) {
  val screenUp = headingUp()
  // Moved every frame straight from the animation, without composing anything (see ThemedRouteAhead).
  val lastBearing = remember { doubleArrayOf(0.0) }
  fun puckData(location: Location, up: Boolean, compass: Double?): GeoJsonData {
    // Slow or standing on the phone: where the phone points (see PhoneCompass).
    val slow = (location.speed?.distancePerSecond?.inMeters ?: 0.0) < SLOW_MS
    val course = (if (!car && slow) compass else null) ?: location.courseDegrees ?: lastBearing[0]
    lastBearing[0] = course
    val bearing = if (up) 0.0 else course
    val position = location.position.value
    return GeoJsonData.Features(
        FeatureCollection(Feature(geometry = Point(position.longitude, position.latitude), properties = buildJsonObject { put("bearing", bearing) }))
    )
  }
  val source =
      rememberGeoJsonSource(
          remember(shown, style, screenUp) { Snapshot.withoutReadObservation { puckData(shown.location, screenUp, PhoneCompass.heading.value) } },
          options = GeoJsonOptions(synchronousUpdate = true),
      )
  LaunchedEffect(source, shown, screenUp) {
    snapshotFlow { shown.location to PhoneCompass.heading.value }.collect { (at, compass) -> source.setData(puckData(at, screenUp, compass)) }
  }
  val art =
      ImageBitmap.imageResource(
          when (theme.skin) {
            Skin.GTA -> R.drawable.puck_gta5
            Skin.RDR -> R.drawable.puck_rdr2
            Skin.GTA6 -> R.drawable.puck_gta6
            Skin.ALGO -> R.drawable.puck_algo
          }
      )
  val painter = remember(art) { ArtPainter(art) }
  val size =
      iconSize(
          when (theme.skin) {
            Skin.GTA -> if (car) 28.dp else 24.dp
            // The teardrop's square has room for its shadow, so it takes a little more.
            Skin.RDR -> if (car) 31.dp else 27.dp
            Skin.GTA6 -> if (car) 30.dp else 26.dp
            // His kite, a little bigger than GTA V's arrow: it is the brightest thing on a black map.
            Skin.ALGO -> if (car) 30.dp else 26.dp
          }
      )
  // Two copies on one source, one over everything and one under the bridges (and so under the
  // raised buildings), and only the right one shown: moving one layer between the two places
  // rebuilt it at every ramp, and it blinked.
  val over = overBridge()
  val icon = image(painter, size = DpSize(size, size), drawAsSdf = false)
  val rotation = const(if (screenUp) IconRotationAlignment.Viewport else IconRotationAlignment.Map)
  Anchor.Below(BRIDGES_LAYER) {
    SymbolLayer(
        id = "ow-puck-under",
        source = source,
        iconImage = icon,
        iconAnchor = const(SymbolAnchor.Center),
        iconRotate = feature["bearing"].asNumber(const(0f)),
        iconPitchAlignment = const(IconPitchAlignment.Viewport),
        iconRotationAlignment = rotation,
        iconAllowOverlap = const(true),
        iconIgnorePlacement = const(true),
        visible = !over,
    )
  }
  SymbolLayer(
      id = "ow-puck",
      source = source,
      iconImage = icon,
      iconAnchor = const(SymbolAnchor.Center),
      iconRotate = feature["bearing"].asNumber(const(0f)),
      iconPitchAlignment = const(IconPitchAlignment.Viewport),
      iconRotationAlignment = rotation,
      iconAllowOverlap = const(true),
      iconIgnorePlacement = const(true),
      visible = over,
  )
}

/**
 * Whether [along] metres along the route is up on one of its flyovers ([bridges], from the routing
 * server), with the same margin the route's own bridge pieces get at each end.
 */
fun onFlyover(along: Double, bridges: List<ClosedFloatingPointRange<Double>>): Boolean =
    bridges.any { along > it.start - BRIDGE_MARGIN_METRES && along < it.endInclusive + BRIDGE_MARGIN_METRES }

/** Whether a flyover on the route starts or ends within [NEAR_FLYOVER_METRES] of [along]: one can pass over the car. */
fun nearFlyover(along: Double, bridges: List<ClosedFloatingPointRange<Double>>): Boolean =
    bridges.any { along > it.start - NEAR_FLYOVER_METRES && along < it.endInclusive + NEAR_FLYOVER_METRES }

private const val NEAR_FLYOVER_METRES = 250.0

/** The waypoint marker: the theme's blip (GTA V four petals, RDR2 crossed ring, GTA VI pink dot, or a diamond). */
@Composable
@MaplibreComposable
fun ThemedDestination(at: GeographicCoordinate, theme: OverworldTheme, car: Boolean, id: String = "ow-destination") {
  val source =
      rememberGeoJsonSource(
          remember(at) { GeoJsonData.Features(FeatureCollection(Feature(geometry = Point(at.lng, at.lat), properties = buildJsonObject {}))) }
      )
  val painter =
      // Keyed on the colours too: the route colour setting recolours the marker.
      remember(theme.id, theme.blipShape, theme.blipFill, theme.blipStroke) {
        when (theme.blipShape) {
          "quatrefoil" -> QuatrefoilPainter(theme.blipFill, theme.blipCenter, theme.blipStroke)
          "crossring" -> CrossRingPainter(theme.blipFill, theme.blipStroke)
          "dot" -> DotPainter(theme.blipFill, theme.blipStroke)
          else -> DiamondPainter(theme.blipFill, theme.blipStroke)
        }
      }
  // About the player marker's size, as the games draw their waypoint blips; GTA VI's dot is smaller.
  val size =
      iconSize(
          when (theme.blipShape) {
            "quatrefoil" -> if (car) 26.dp else 22.dp
            "crossring" -> if (car) 28.dp else 24.dp
            "dot" -> if (car) 20.dp else 17.dp
            else -> if (car) 24.dp else 20.dp
          }
      )
  SymbolLayer(
      id = id,
      source = source,
      iconImage = image(painter, size = DpSize(size, size), drawAsSdf = false),
      iconAnchor = const(SymbolAnchor.Center),
      iconAllowOverlap = const(true),
      // Map labels under the waypoint step aside instead of printing through it.
      iconIgnorePlacement = const(false),
  )
}

/**
 * The GTA V waypoint, traced from its radar_waypoint sprite: four pointed petals in the waypoint
 * colour with black outlines around a dark ring.
 */
internal class QuatrefoilPainter(
    private val fill: Color,
    private val core: Color,
    private val stroke: Color,
) : Painter() {
  override val intrinsicSize: Size = Size.Unspecified

  override fun DrawScope.onDraw() {
    val c = Offset(size.width / 2f, size.height / 2f)
    val s = size.minDimension
    fun p(x: Float, y: Float) = Offset(c.x + x * s, c.y + y * s)
    // One petal pointing up; the others are the same shape rotated.
    val petal =
        Path().apply {
          val tip = p(0f, -0.46f)
          moveTo(tip.x, tip.y)
          val a = p(0.06f, -0.42f); val b = p(0.14f, -0.35f); val e = p(0.14f, -0.27f)
          cubicTo(a.x, a.y, b.x, b.y, e.x, e.y)
          val f = p(0.14f, -0.2f); val g = p(0.1f, -0.15f); val h = p(0.06f, -0.13f)
          cubicTo(f.x, f.y, g.x, g.y, h.x, h.y)
          p(-0.06f, -0.13f).let { lineTo(it.x, it.y) }
          val i = p(-0.1f, -0.15f); val j = p(-0.14f, -0.2f); val k = p(-0.14f, -0.27f)
          cubicTo(i.x, i.y, j.x, j.y, k.x, k.y)
          val l = p(-0.14f, -0.35f); val m = p(-0.06f, -0.42f)
          cubicTo(l.x, l.y, m.x, m.y, tip.x, tip.y)
          close()
        }
    val outline = Stroke(width = s * 0.08f, join = StrokeJoin.Round)
    for (turn in 0 until 4) rotate(turn * 90f, c) { drawPath(petal, stroke, style = outline) }
    for (turn in 0 until 4) rotate(turn * 90f, c) { drawPath(petal, fill) }
    drawCircle(stroke, s * 0.17f, c)
    drawCircle(core, s * 0.12f, c)
  }
}

/**
 * The RDR2 waypoint, traced from blip_code_waypoint: a hand-drawn X struck through a ring, in the
 * waypoint red with a dark edge.
 */
internal class CrossRingPainter(private val color: Color, private val stroke: Color) : Painter() {
  override val intrinsicSize: Size = Size.Unspecified

  override fun DrawScope.onDraw() {
    val s = size.minDimension
    val c = Offset(size.width / 2f, size.height / 2f)
    fun p(x: Float, y: Float) = Offset(c.x + x * s, c.y + y * s)
    val ring = s * 0.25f
    val line = s * 0.085f
    // Slightly uneven ends, like the ink-drawn blip.
    val a1 = p(-0.4f, -0.36f); val a2 = p(0.38f, 0.41f)
    val b1 = p(0.41f, -0.38f); val b2 = p(-0.37f, 0.39f)
    val edge = line + s * 0.07f
    drawCircle(stroke, ring, c, style = Stroke(width = edge))
    drawLine(stroke, a1, a2, strokeWidth = edge, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    drawLine(stroke, b1, b2, strokeWidth = edge, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    drawCircle(color, ring, c, style = Stroke(width = line))
    drawLine(color, a1, a2, strokeWidth = line, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    drawLine(color, b1, b2, strokeWidth = line, cap = androidx.compose.ui.graphics.StrokeCap.Round)
  }
}

/** The GTA VI waypoint, from the official minimap: a pink dot with a thin dark edge. */
internal class DotPainter(private val fill: Color, private val edge: Color) : Painter() {
  override val intrinsicSize: Size = Size.Unspecified

  override fun DrawScope.onDraw() {
    val s = size.minDimension
    val c = Offset(size.width / 2f, size.height / 2f)
    drawCircle(Color.Black.copy(alpha = 0.25f), s * 0.48f, c + Offset(0f, s * 0.03f))
    drawCircle(edge, s * 0.45f, c)
    drawCircle(fill, s * 0.37f, c)
  }
}

/**
 * A PNG drawn into whatever size MapLibre asks for, keeping its proportions (never stretched) and
 * centred. It is scaled down in halves first, so its outlines stay clean at the small sizes markers
 * are drawn at; one straight scale from 192 px left them ragged.
 */
internal class ArtPainter(private val art: ImageBitmap) : Painter() {
  override val intrinsicSize: Size = Size(art.width.toFloat(), art.height.toFloat())
  private var cached: ImageBitmap? = null

  override fun DrawScope.onDraw() {
    val fit = minOf(size.width / art.width, size.height / art.height)
    val w = (art.width * fit).roundToInt().coerceAtLeast(1)
    val h = (art.height * fit).roundToInt().coerceAtLeast(1)
    val scaled = cached?.takeIf { it.width == w && it.height == h } ?: downscale(art, w, h).also { cached = it }
    drawImage(scaled, topLeft = Offset((size.width - w) / 2f, (size.height - h) / 2f))
  }

  private fun downscale(src: ImageBitmap, w: Int, h: Int): ImageBitmap {
    var b = src.asAndroidBitmap()
    while (b.width / 2 >= w && b.height / 2 >= h) b = android.graphics.Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
    return android.graphics.Bitmap.createScaledBitmap(b, w, h, true).asImageBitmap()
  }
}

private class DiamondPainter(private val fill: Color, private val stroke: Color) : Painter() {
  override val intrinsicSize: Size = Size.Unspecified

  override fun DrawScope.onDraw() {
    val c = Offset(size.width / 2f, size.height / 2f)
    val r = size.minDimension * 0.42f
    val path =
        Path().apply {
          moveTo(c.x, c.y - r)
          lineTo(c.x + r, c.y)
          lineTo(c.x, c.y + r)
          lineTo(c.x - r, c.y)
          close()
        }
    drawPath(path, fill)
    drawPath(path, stroke, style = Stroke(width = size.minDimension * 0.09f, join = StrokeJoin.Round))
  }
}

/** About 5 km/h: slower, the phone's arrow points where the phone does (see PhoneCompass). */
private const val SLOW_MS = 1.5
