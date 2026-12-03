package com.thealgothrim.overworld.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.maplibre.compose.camera.CameraState
import org.maplibre.compose.expressions.ast.Expression
import org.maplibre.compose.expressions.dsl.asBoolean
import org.maplibre.compose.expressions.dsl.asNumber
import org.maplibre.compose.expressions.dsl.case
import org.maplibre.compose.expressions.dsl.condition
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.expressions.dsl.div
import org.maplibre.compose.expressions.dsl.feature
import org.maplibre.compose.expressions.dsl.floor
import org.maplibre.compose.expressions.dsl.interpolate
import org.maplibre.compose.expressions.dsl.linear
import org.maplibre.compose.expressions.dsl.lt
import org.maplibre.compose.expressions.dsl.max
import org.maplibre.compose.expressions.dsl.neq
import org.maplibre.compose.expressions.dsl.rem
import org.maplibre.compose.expressions.dsl.switch
import org.maplibre.compose.expressions.dsl.zoom
import org.maplibre.compose.expressions.value.ColorValue
import org.maplibre.compose.layers.Anchor
import org.maplibre.compose.layers.FillExtrusionLayer
import org.maplibre.compose.layers.FillLayer
import org.maplibre.compose.sources.VectorSource
import org.maplibre.compose.sources.getBaseSource
import org.maplibre.compose.util.MaplibreComposable

/**
 * GTA VI's two building shades, one per building. The style picks the shade from each feature's
 * OpenStreetMap id, but a tower mapped in parts (a podium, the tower, a crown) comes as several
 * features with ids of their own, so one building showed both shades (Gaurav, 3 Dec, downtown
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

  /** The style's own pick for a feature: dark for about two in five ids. Kept in step with themes.js. */
  fun darkById(id: Long): Boolean = (id / 10) % 10 < 4

  /** A building's shade and the size of the shape it was taken from (a bigger one wins later). */
  data class Shade(val dark: Boolean, val area: Double)

  /** One building's id and outer rings, each ring as lon, lat, lon, lat... */
  class Footprint(val id: Long, val rings: List<DoubleArray>)

  /**
   * Feature id to its shade, for every building in [footprints] that sits inside another: each
   * takes the shade of the largest shape its middle lies in (ties to the lower id). That covers a
   * tower mapped in parts inside its outline, and also two shapes mapped over each other at one
   * height, which flickered dark and light where their walls met (Gaurav, 3 Dec, Chhatarpur).
   */
  fun group(footprints: List<Footprint>): Map<Long, Shade> {
    class Shape(val id: Long, val rings: List<DoubleArray>, val w: Double, val s: Double, val e: Double, val n: Double, val x: Double, val y: Double) {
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
      shapes += Shape(f.id, f.rings, w, s, e, n, x / count, y / count)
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
      out[p.id] = Shade(darkById(root.id), root.area)
    }
    return out
  }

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
        if (rings.isEmpty()) null else Footprint(id, rings)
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
  // The MapLibre source under maplibre-compose's wrapper (its field is internal; release builds
  // aren't shrunk, so the name holds).
  val native = remember(source) { runCatching { VectorSource::class.java.getDeclaredField("impl").apply { isAccessible = true }.get(source) as org.maplibre.android.style.sources.VectorSource }.getOrNull() } ?: return
  // Part id to dark, kept across pans (most recent last) so a building never flips back.
  val known = remember(source) { object : LinkedHashMap<Long, BuildingShades.Shade>(1024, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<Long, BuildingShades.Shade>?) = size > MAX_PARTS } }
  var groups by remember(source) { mutableStateOf<Map<Long, Boolean>>(emptyMap()) }
  LaunchedEffect(source, camera) {
    // Asked again only when a new building tile (zoom 14, about 2 km across) comes into view. Keyed
    // on every 100 m the camera moved, a drive asked every second or two, and each query holds the
    // main thread 70 to 160 ms while the map draws: 19 of 41 car stutters in a 40 s drive (3 Dec).
    snapshotFlow { if (camera.position.zoom < 13.5) null else camera.projection?.queryVisibleBoundingBox()?.let(BuildingShades::tiles) }
        .distinctUntilChanged()
        .collectLatest { at ->
          if (at == null) return@collectLatest
          // Once the camera rests, and again once its tiles are in.
          for (wait in longArrayOf(300, 1_500)) {
            delay(wait)
            // MapLibre's own query: plain Java features, read off the main thread. The compose
            // wrapper turned every building into JSON and back on the main thread, 0.7 to 2.9 s a
            // time in a debug build, freezing touch while the map was swiped and zoomed (Gaurav, 3 Dec).
            val features = runCatching { native.querySourceFeatures(arrayOf("building"), null) }.onFailure { android.util.Log.w("OwBuildings", "query failed", it) }.getOrNull() ?: continue
            val found = withContext(Dispatchers.Default) { BuildingShades.group(BuildingShades.footprints(features)) }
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
            if (changed) groups = known.entries.filter { (id, shade) -> shade.dark != BuildingShades.darkById(id) }.associate { it.key to it.value.dark }
          }
        }
  }
  val (dark, light) = shades
  val byId: Expression<ColorValue> =
      switch(
          condition((floor(featureId() / const(10f)) % const(10)) lt const(4), const(dark)),
          fallback = const(light),
      )
  val colour: Expression<ColorValue> =
      if (groups.isEmpty()) byId
      else switch(featureId(), *groups.map { (id, d) -> case(id, const(if (d) dark else light)) }.toTypedArray(), fallback = byId)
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

private fun featureId() = feature.id<org.maplibre.compose.expressions.value.NumberValue<Number>>().asNumber(const(0))

private const val MAX_PARTS = 6_000
