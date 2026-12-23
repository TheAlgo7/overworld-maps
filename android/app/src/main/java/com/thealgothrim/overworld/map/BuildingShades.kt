package com.thealgothrim.overworld.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.maplibre.compose.camera.CameraState
import org.maplibre.compose.expressions.ast.Expression
import org.maplibre.compose.expressions.dsl.asBoolean
import org.maplibre.compose.expressions.dsl.asNumber
import org.maplibre.compose.expressions.dsl.case
import org.maplibre.compose.expressions.dsl.condition
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.feature
import org.maplibre.compose.expressions.dsl.floor
import org.maplibre.compose.expressions.dsl.interpolate
import org.maplibre.compose.expressions.dsl.linear
import org.maplibre.compose.expressions.dsl.lt
import org.maplibre.compose.expressions.dsl.max
import org.maplibre.compose.expressions.dsl.neq
import org.maplibre.compose.expressions.dsl.plus
import org.maplibre.compose.expressions.dsl.rem
import org.maplibre.compose.expressions.dsl.switch
import org.maplibre.compose.expressions.dsl.times
import org.maplibre.compose.expressions.dsl.zoom
import org.maplibre.compose.expressions.value.ColorValue
import org.maplibre.compose.layers.Anchor
import org.maplibre.compose.layers.FillExtrusionLayer
import org.maplibre.compose.layers.FillLayer
import org.maplibre.compose.sources.VectorSource
import org.maplibre.compose.sources.getBaseSource
import org.maplibre.compose.util.MaplibreComposable

/**
 * GTA VI's two building shades, one per building, picked from its height (see [darkFor]). The
 * style picked it from each feature's id, but OpenFreeMap's tiles merge every building of one
 * height into one feature (341 houses in one South Beach tile), and each tile picks the merged
 * feature's id on its own: one building on a tile edge came with a dark id in one tile and a light
 * one in the next, and MapLibre draws the roofs in the strip the tiles share twice, so they striped
 * dark and light (Gaurav, 4 Dec, the site's South Beach drive; 6 of the 16 buildings across one
 * edge). The height is the same in every tile.
 *
 * Also, a tower mapped in parts (a podium, the tower, a crown) comes as several features of
 * different heights, so one building showed both shades (Gaurav, 3 Dec, downtown
 * Miami; 7 of 17 multi-part towers in one tile). The tiles carry nothing tying a part to its
 * building except the building's outline (hide_3d), so the parts are matched to the outline they
 * sit in here, and each takes the outline's shade.
 */
internal object BuildingShades {
  /** Debug builds: off to measure the map without the grouping (DEBUG_UI --ez grouped false). */
  @Volatile var enabled = true

  /** The two shades from a style's building-3d layer, or null when it has one colour (or none). */
  fun colours(styleJson: String): Pair<Color, Color>? =
      runCatching {
            val layers = JSONObject(styleJson).getJSONArray("layers")
            for (i in 0 until layers.length()) {
              val l = layers.getJSONObject(i)
              if (l.optString("id") != "building-3d") continue
              val c = l.getJSONObject("paint").optJSONArray("fill-extrusion-color") ?: return@runCatching null
              if (c.optString(0) != "case" || c.length() != 4) return@runCatching null
              return@runCatching parse(c.getString(2)) to parse(c.getString(3))
            }
            null
          }
          .getOrNull()

  private fun parse(hex: String) = Color(android.graphics.Color.parseColor(hex))

  /**
   * A building's own shade from its render_height and render_min_height (5 and 0 when missing):
   * dark for about two in five heights (round ones like 10, 20 and 30 m spread too), light for the
   * 5 m of an untagged house: the golden ratio's fraction spreads the heights, in whole numbers so
   * the map's expression ([heightPick], themes.js) makes the same sums exactly.
   */
  fun darkFor(height: Double, base: Double): Boolean {
    val k = floor(height).toLong() + floor(base).toLong() * 13
    return (k * 618_034 + 500_000) % 1_000_000 < 400_000
  }

  fun darkFor(f: Footprint): Boolean = darkFor(f.height, f.base)

  /** A building's shade, the size of the shape it was taken from (a bigger one wins later) and its [own] pick. */
  data class Shade(val dark: Boolean, val area: Double, val own: Boolean = dark)

  /** One building's id and outer rings, each ring as lon, lat, lon, lat... */
  /** [base] and [height] in metres (render_min_height, render_height); [raised] false for an outline drawn only flat (hide_3d). */
  class Footprint(val id: Long, val rings: List<DoubleArray>, val base: Double = 0.0, val height: Double = 5.0, val raised: Boolean = true)

  /**
   * Feature id to its shade, for every building in [footprints] that sits inside another: each
   * takes the shade of the largest shape its middle lies in (ties to the lower id). That covers a
   * tower mapped in parts inside its outline, and also two shapes mapped over each other at one
   * height, which flickered dark and light where their walls met (Gaurav, 3 Dec, Chhatarpur).
   *
   * Then raised pieces that overlap and stand together all take the shade of the biggest of them
   * (see [joinOverlapping]): a tower standing across two podiums, or two wings mapped over each
   * other, had its middle outside the others, kept its own shade, and the walls they share striped
   * dark and light as the car moved (Gaurav, 4 Dec, downtown Miami on the head unit).
   */
  fun group(footprints: List<Footprint>): Map<Long, Shade> {
    class Shape(val id: Long, val rings: List<DoubleArray>, val w: Double, val s: Double, val e: Double, val n: Double, val x: Double, val y: Double, val f: Footprint) {
      val area = (e - w) * (n - s)
    }
    val shapes = ArrayList<Shape>(footprints.size)
    for (f in footprints) {
      if (f.rings.isEmpty()) continue
      var w = Double.MAX_VALUE; var s = Double.MAX_VALUE; var e = -Double.MAX_VALUE; var n = -Double.MAX_VALUE
      for (r in f.rings) for (i in r.indices step 2) { w = minOf(w, r[i]); e = maxOf(e, r[i]); s = minOf(s, r[i + 1]); n = maxOf(n, r[i + 1]) }
      val first = f.rings[0]
      var x = 0.0; var y = 0.0
      for (i in first.indices step 2) { x += first[i]; y += first[i + 1] }
      val count = first.size / 2
      shapes += Shape(f.id, f.rings, w, s, e, n, x / count, y / count, f)
    }
    val out = HashMap<Long, Shade>()
    for (p in shapes) {
      var best: Shape? = null
      for (o in shapes) {
        if (o.id == p.id || p.x < o.w || p.x > o.e || p.y < o.s || p.y > o.n) continue
        if (best != null && (o.area < best.area || (o.area == best.area && o.id > best.id))) continue
        if (o.rings.any { inside(p.x, p.y, it) }) best = o
      }
      val root = best ?: continue
      if (root.area < p.area || (root.area == p.area && root.id > p.id)) continue
      out[p.id] = Shade(darkFor(root.f), root.area, darkFor(p.f))
    }
    val raised = shapes.filter { it.f.raised }
    for (members in joinOverlapping(raised.map { Box(it.id, it.w, it.s, it.e, it.n, it.f) })) {
      val lead = members.maxWith(compareBy<Box>({ it.area }, { -it.id }))
      val dark = out[lead.id]?.dark ?: darkFor(lead.f)
      // Bigger than any shade a member had, so the group's shade wins in GroupedBuildingLayers' merge, and the same every query.
      val area = members.maxOf { out[it.id]?.area ?: ((it.e - it.w) * (it.n - it.s)) } * GROUP_AREA_LEAD
      for (m in members) out[m.id] = Shade(dark, area, darkFor(m.f))
    }
    return out
  }

  /** A raised piece's bounding box and size, for [joinOverlapping]. */
  private class Box(val id: Long, val w: Double, val s: Double, val e: Double, val n: Double, val f: Footprint) {
    val area = areaM2(f)
    /** Each ring's own box (west, south, east, north): one feature can be hundreds of far apart houses. */
    val boxes = f.rings.map(::bounds)
  }

  private fun bounds(r: DoubleArray): DoubleArray {
    var w = Double.MAX_VALUE; var s = Double.MAX_VALUE; var e = -Double.MAX_VALUE; var n = -Double.MAX_VALUE
    var i = 0
    while (i < r.size) { w = minOf(w, r[i]); e = maxOf(e, r[i]); s = minOf(s, r[i + 1]); n = maxOf(n, r[i + 1]); i += 2 }
    return doubleArrayOf(w, s, e, n)
  }

  /**
   * The groups (two or more ids) of raised pieces joined where two overlap by [MIN_OVERLAP_M2] or
   * more and stand together for [MIN_SHARED_HEIGHT_M] or more. Measured on OpenFreeMap's zoom 14
   * tiles (4 Dec): downtown Miami went from 16 striped pairs to none and Midtown Manhattan from 21
   * to 1, with the share of dark buildings unchanged (0.43 to 0.40, 0.20 to 0.19).
   */
  private fun joinOverlapping(boxes: List<Box>): Collection<List<Box>> {
    val parent = HashMap<Long, Long>()
    fun find(id: Long): Long {
      var x = id
      while (true) {
        val p = parent[x] ?: return x
        if (p == x) return x
        parent[x] = parent[p] ?: p
        x = p
      }
    }
    val sorted = boxes.sortedBy { it.w }
    for (i in sorted.indices) {
      val a = sorted[i]
      for (j in i + 1 until sorted.size) {
        val b = sorted[j]
        if (b.w > a.e) break
        if (a.id == b.id || b.s > a.n || b.n < a.s) continue
        if (minOf(a.f.height, b.f.height) - maxOf(a.f.base, b.f.base) < MIN_SHARED_HEIGHT_M) continue
        val ra = find(a.id); val rb = find(b.id)
        if (ra == rb) continue
        if (if (a.area <= b.area) overlaps(a, b) else overlaps(b, a)) parent[ra] = rb
      }
    }
    return boxes.groupBy { find(it.id) }.values.filter { g -> g.distinctBy { it.id }.size > 1 }
  }

  private const val MIN_OVERLAP_M2 = 25.0
  private const val MIN_SHARED_HEIGHT_M = 3.0
  private const val GROUP_AREA_LEAD = 1.001

  private fun metresPerDegree(lat: Double) = 111_320.0 * cos(Math.toRadians(lat)) to 110_540.0

  /** A footprint's area in square metres (its outer rings). */
  private fun areaM2(f: Footprint): Double {
    var total = 0.0
    for (r in f.rings) {
      if (r.size < 6) continue
      val (mx, my) = metresPerDegree(r[1])
      var sum = 0.0
      var j = r.size - 2
      for (i in r.indices step 2) {
        sum += (r[j] * mx) * (r[i + 1] * my) - (r[i] * mx) * (r[j + 1] * my)
        j = i
      }
      total += kotlin.math.abs(sum) / 2
    }
    return total
  }

  /**
   * Whether [MIN_OVERLAP_M2] or more of [small] lies inside [big], by an 8 x 8 grid over each of
   * [small]'s rings. Plain loops, and only over rings whose boxes meet: tried on every ring of every
   * neighbour with an iterator a grid point, a dense city filled the app's memory (Play, 0.7.0).
   */
  private fun overlaps(small: Box, big: Box): Boolean {
    var total = 0.0
    val near = ArrayList<DoubleArray>()
    for (k in small.f.rings.indices) {
      val r = small.f.rings[k]
      val b = small.boxes[k]
      val w = b[0]; val s = b[1]; val e = b[2]; val n = b[3]
      near.clear()
      for (m in big.boxes.indices) { val o = big.boxes[m]; if (o[0] <= e && o[2] >= w && o[1] <= n && o[3] >= s) near += big.f.rings[m] }
      if (near.isEmpty()) continue
      val (mx, my) = metresPerDegree((s + n) / 2)
      val cell = (e - w) * mx * (n - s) * my / (GRID * GRID)
      for (gx in 0 until GRID) for (gy in 0 until GRID) {
        val x = w + (e - w) * (gx + 0.5) / GRID
        val y = s + (n - s) * (gy + 0.5) / GRID
        if (!inside(x, y, r)) continue
        for (m in near.indices) if (inside(x, y, near[m])) { total += cell; break }
      }
      if (total >= MIN_OVERLAP_M2) return true
    }
    return false
  }

  private const val GRID = 8

  /** The zoom 14 tiles (the zoom the buildings come at) that [box] covers, as west, east, north, south. */
  fun tiles(box: org.maplibre.spatialk.geojson.BoundingBox): List<Int> {
    val n = 1 shl 14
    fun x(lon: Double) = floor((lon + 180) / 360 * n).toInt().coerceIn(0, n - 1)
    fun y(lat: Double): Int {
      val r = Math.toRadians(lat.coerceIn(-85.05, 85.05))
      return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * n).toInt().coerceIn(0, n - 1)
    }
    return listOf(x(box.west), x(box.east), y(box.north), y(box.south))
  }

  /** [features] (MapLibre's own, read off the main thread) as footprints. */
  fun footprints(features: List<org.maplibre.geojson.Feature>): List<Footprint> =
      features.mapNotNull { f ->
        val id = f.id()?.toLongOrNull() ?: return@mapNotNull null
        val polygons =
            when (val g = f.geometry()) {
              is org.maplibre.geojson.Polygon -> listOf(g.coordinates())
              is org.maplibre.geojson.MultiPolygon -> g.coordinates()
              else -> return@mapNotNull null
            }
        val rings = polygons.mapNotNull { rings -> rings.firstOrNull()?.takeIf { it.size >= 3 }?.let { ring -> DoubleArray(ring.size * 2).also { a -> ring.forEachIndexed { i, pt -> a[2 * i] = pt.longitude(); a[2 * i + 1] = pt.latitude() } } } }
        if (rings.isEmpty()) return@mapNotNull null
        fun number(key: String) = runCatching { if (f.hasProperty(key)) f.getNumberProperty(key)?.toDouble() else null }.getOrNull()
        val flatOnly = runCatching { f.hasProperty("hide_3d") && f.getBooleanProperty("hide_3d") == true }.getOrDefault(false)
        Footprint(id, rings, base = number("render_min_height") ?: 0.0, height = number("render_height") ?: 5.0, raised = !flatOnly)
      }

  private fun inside(x: Double, y: Double, ring: DoubleArray): Boolean {
    var hit = false
    var j = ring.size - 2
    var i = 0
    while (i < ring.size) {
      val ax = ring[i]; val ay = ring[i + 1]; val bx = ring[j]; val by = ring[j + 1]
      if ((ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax) hit = !hit
      j = i
      i += 2
    }
    return hit
  }

}

/**
 * The style's flat and raised building layers (hidden in StyleCache.json), redrawn with every part of a building in its
 * outline's shade (see [BuildingShades]). Only for a style whose buildings come in two shades
 * (GTA VI); others keep the style's own layers.
 */
@Composable
@MaplibreComposable
fun GroupedBuildingLayers(styleJson: String?, camera: CameraState) {
  if (!BuildingShades.enabled) return
  val shades = remember(styleJson) { styleJson?.let(BuildingShades::colours) } ?: return
  val source = getBaseSource("omt") as? VectorSource ?: return
  val native = remember(source) { nativeSource(source) } ?: return
  // Part id to dark, kept across pans (most recent last) so a building never flips back.
  val known = remember(source) { object : LinkedHashMap<Long, BuildingShades.Shade>(1024, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, BuildingShades.Shade>?) = size > MAX_PARTS } }
  val query = remember(source) { BuildingQuery.buildings(native) }
  var groups by remember(source) { mutableStateOf<Map<Long, Boolean>>(emptyMap()) }
  val window = LocalView.current
  LaunchedEffect(source, camera, window) {
    // Asked again only when a new building tile (zoom 14, about 2 km across) comes into view. Keyed
    // on every 100 m the camera moved, a drive asked every second or two, and each query holds the
    // map's render thread 70 to 160 ms: 19 of 41 car stutters in a 40 s drive (3 Dec).
    snapshotFlow { if (camera.position.zoom < 13.5) null else camera.projection?.queryVisibleBoundingBox()?.let(BuildingShades::tiles) }
        .distinctUntilChanged()
        .collectLatest { at ->
          if (at == null) return@collectLatest
          // Once the camera rests, and again once its tiles are in.
          for (wait in longArrayOf(300, 1_500)) {
            delay(wait)
            // Out of its window (a car screen closing, say) the map has no render thread to answer.
            if (!window.isAttachedToWindow) continue
            // MapLibre's own query: plain Java features, waited for off the main thread (BuildingQuery).
            // The compose wrapper turned every building into JSON and back on the main thread, 0.7 to
            // 2.9 s a time in a debug build, freezing touch while the map was swiped and zoomed (Gaurav, 3 Dec).
            // One map at a time: the phone's and the car's together asked for twice the memory at once.
            val footprints = reading.withLock { query.features() } ?: continue
            // Running out of memory here leaves the buildings in their own shades, not the app closed.
            val found = withContext(Dispatchers.Default) { try { BuildingShades.group(footprints) } catch (e: OutOfMemoryError) { null } } ?: continue
            // Only a bigger container changes a building's shade, so one seen whole never flips back
            // when part of it scrolls out of the loaded tiles.
            var changed = false
            for ((id, shade) in found) {
              val had = known[id]
              if (had == null || shade.area > had.area * 1.0001) {
                if (had?.dark != shade.dark) changed = true
                known[id] = shade
              }
            }
            // Only the buildings whose shade differs from their own pick go into the colour
            // expression, which MapLibre re-runs over every building when it changes.
            if (changed) groups = known.entries.filter { (_, shade) -> shade.dark != shade.own }.associate { it.key to it.value.dark }
          }
        }
  }
  val (dark, light) = shades
  val byHeight: Expression<ColorValue> = switch(condition(heightPick() lt const(400_000), const(dark)), fallback = const(light))
  val colour: Expression<ColorValue> =
      if (groups.isEmpty()) byHeight
      else switch(featureId(), *groups.map { (id, d) -> case(id, const(if (d) dark else light)) }.toTypedArray(), fallback = byHeight)
  // Each above the style's own layer of the same kind, which it hides for this (StyleCache.json):
  // the flat one under the roads, the raised one over them. Raised under the roads, streets and
  // bridges were painted across the towers' walls (seen in the car, 3 Dec).
  Anchor.Above("building") {
    FillLayer(
        id = "ow-building",
        source = source,
        sourceLayer = "building",
        minZoom = 14f,
        maxZoom = 16f,
        color = colour,
        opacity = interpolate(linear(), zoom(), 14 to const(0f), 15 to const(0.9f)),
    )
  }
  Anchor.Above("building-3d") {
    // The same as themes.js's building-3d for GTA VI: real heights, 4 m at least, solid, no gradient.
    FillExtrusionLayer(
        id = "ow-building-3d",
        source = source,
        sourceLayer = "building",
        minZoom = 14.5f,
        filter = feature["hide_3d"].asBoolean(const(false)) neq const(true),
        color = colour,
        height = interpolate(linear(), zoom(), 14.5 to const(0f), 16 to max(const(4f), feature["render_height"].asNumber(const(5f)))),
        base = interpolate(linear(), zoom(), 14.5 to const(0f), 16 to feature["render_min_height"].asNumber(const(0f))),
        opacity = const(1f),
        verticalGradient = const(false),
    )
  }
}

/**
 * The MapLibre source under maplibre-compose's wrapper (its field is internal; proguard-rules.pro
 * keeps the name through R8).
 */
internal fun nativeSource(source: VectorSource): org.maplibre.android.style.sources.VectorSource? =
    runCatching { VectorSource::class.java.getDeclaredField("impl").apply { isAccessible = true }.get(source) as org.maplibre.android.style.sources.VectorSource }.getOrNull()

/** [BuildingShades.darkFor] as an expression: 0 to 999 999, dark under 400 000. */
private fun heightPick() =
    ((floor(feature["render_height"].asNumber(const(5f))) + floor(feature["render_min_height"].asNumber(const(0f))) * const(13)) * const(618_034) + const(500_000)) % const(1_000_000)

private fun featureId() = feature.id<org.maplibre.compose.expressions.value.NumberValue<Number>>().asNumber(const(0))

/** Held by the map whose buildings are being read (a few seconds at most, see [BuildingQuery]). */
private val reading = Mutex()

private const val MAX_PARTS = 6_000
