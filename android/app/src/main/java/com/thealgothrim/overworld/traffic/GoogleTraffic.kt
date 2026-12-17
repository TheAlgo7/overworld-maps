package com.thealgothrim.overworld.traffic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.thealgothrim.overworld.routing.TileRoad
import com.thealgothrim.overworld.theme.Skin
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import uniffi.ferrostar.GeographicCoordinate

/**
 * Live traffic from Google Maps' own map tiles, the ones its website draws: no key, no account, no
 * bill (TomTom's free tier ran dry, and Gaurav wants nothing that can cost money). Only the traffic
 * lines are asked for, every other map feature styled off. Not a documented API, like GoogleMaps:
 * when Google refuses, there is simply no traffic.
 *
 * Google draws each direction as its own line, set off to the left of the way it drives (India
 * keeps left) and sized for Google's wide roads. Shown as they come, they ran beside our thinner
 * roads, and beside the route a red line sat on the other carriageway (Gaurav, 17 Dec: "random
 * red line on other lane where i am not even on"). So the tiles are only read, never shown: from
 * zoom 14 each of our own roads (the map's tiles, see VectorTiles) takes the colour Google gives its
 * side of the road, drawn down the road's middle, and the route and the roads alongside it are
 * left out. The route itself changes colour instead, from [laneSpans].
 */
object GoogleTraffic : Interceptor {
  /** The route on the map, kept clear of the layer: it carries its own traffic (see the ViewModel). */
  @Volatile var route: List<GeographicCoordinate> = emptyList()

  /** One zoom-14 tile's roads, from the map's own tiles (set in AppModule). */
  @Volatile var roads: ((Int, Int) -> List<TileRoad>)? = null

  /** The layer's tiles, one URL per Google tile server. `ow` names the skin and never leaves the phone. */
  fun tiles(skin: Skin): List<String> = (0..3).map { "${url(it)}&x={x}&y={y}&z={z}&ow=${skin.name}" }

  private fun url(server: Int) = "https://mt$server.google.com/vt?lyrs=h,traffic&scale=2&apistyle=s.t%3A0%7Cp.v%3Aoff"

  /** Jammed, slow, busy. Red Dead's jams are burnt orange like its route traffic (17 Dec). */
  fun colours(skin: Skin): IntArray =
      if (skin == Skin.RDR) intArrayOf(0xFF9E3D08.toInt(), 0xFFCC5500.toInt(), 0xFFC47A12.toInt())
      else intArrayOf(0xFF8F0E1A.toInt(), 0xFFFF3B30.toInt(), 0xFFFFB020.toInt())

  override fun intercept(chain: Interceptor.Chain): Response {
    val request = chain.request()
    val skin = request.url.queryParameter("ow")
    if (skin == null || !request.url.host.endsWith("google.com")) return chain.proceed(request)
    val response = chain.proceed(request.newBuilder().url(request.url.newBuilder().removeAllQueryParameters("ow").build()).build())
    if (!response.isSuccessful) return response
    val bytes = response.body.bytes()
    val z = request.url.queryParameter("z")?.toIntOrNull()
    val x = request.url.queryParameter("x")?.toIntOrNull()
    val y = request.url.queryParameter("y")?.toIntOrNull()
    val colours = colours(runCatching { Skin.valueOf(skin) }.getOrDefault(Skin.GTA))
    val painted = if (z == null || x == null || y == null) null else runCatching { paint(bytes, z, x, y, colours) }.getOrNull()
    return response.newBuilder().body((painted ?: EMPTY).toResponseBody("image/png".toMediaType())).build()
  }

  private fun paint(png: ByteArray, z: Int, x: Int, y: Int, colours: IntArray): ByteArray? {
    val tile = BitmapFactory.decodeByteArray(png, 0, png.size) ?: return null
    val w = tile.width
    val h = tile.height
    val px = IntArray(w * h)
    tile.getPixels(px, 0, w, 0, 0, w, h)
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val scale = w / 256.0
    val clear = corridor(z, y, w)
    val onRoute = routeSegments(z, x, y, w, clear)
    val find = roads
    if (z >= 14 && find != null) {
      val shift = z - 14
      drawOnRoads(canvas, px, w, h, z, x, y, find(x shr shift, y shr shift), onRoute, clear, colours, scale)
    } else {
      // Zoomed out the roads are hairlines and our tiles too many to read: Google's lines repainted
      // as they are, with the route's corridor wiped.
      recolour(px, colours)
      out.setPixels(px, 0, w, 0, 0, w, h)
      if (onRoute.isNotEmpty()) {
        val wipe =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
              xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
              style = Paint.Style.STROKE
              strokeWidth = 2f * clear.toFloat()
              strokeCap = Paint.Cap.ROUND
            }
        for (s in onRoute) canvas.drawLine(s[0].toFloat(), s[1].toFloat(), s[2].toFloat(), s[3].toFloat(), wipe)
      }
    }
    return ByteArrayOutputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
  }

  /** Our roads in Google's colours for their side of the road, each down the road's middle. */
  private fun drawOnRoads(
      canvas: Canvas,
      px: IntArray,
      w: Int,
      h: Int,
      z: Int,
      x: Int,
      y: Int,
      roads: List<TileRoad>,
      onRoute: List<DoubleArray>,
      clear: Double,
      colours: IntArray,
      scale: Double,
  ) {
    val reach = reach(z)
    val paints =
        IntArray(3) { it }.map { level ->
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colours[2 - level]
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
          }
        }
    // Busy first, jams last, so the worst shows where they meet.
    val runs = Array(3) { ArrayList<Pair<Path, Float>>() }
    for (road in roads) {
      val pts = road.line.map { tilePixel(it.lat, it.lng, z, x, y, w) }
      if (pts.all { it[0] < -reach || it[0] > w + reach || it[1] < -reach || it[1] > h + reach }) continue
      val samples = ArrayList<DoubleArray>() // x, y, level
      for (i in 0 until pts.lastIndex) {
        val a = pts[i]
        val b = pts[i + 1]
        val len = hypot(b[0] - a[0], b[1] - a[1])
        if (len < 0.5) continue
        val dx = (b[0] - a[0]) / len
        val dy = (b[1] - a[1]) / len
        val steps = max(1, (len / STEP_PX).toInt())
        for (k in 0 until steps) {
          val t = k.toDouble() / steps
          val sx = a[0] + (b[0] - a[0]) * t
          val sy = a[1] + (b[1] - a[1]) * t
          val level =
              if (beside(sx, sy, dx, dy, onRoute, clear, clear * CROSS_M / CLEAR_M)) 0
              else {
                // Left of the way it's drawn is that direction's line; a two-way road takes the worse side.
                val left = side(px, w, h, sx, sy, dy, -dx, reach)
                when (road.oneway) {
                  1 -> left
                  -1 -> side(px, w, h, sx, sy, -dy, dx, reach)
                  else -> max(left, side(px, w, h, sx, sy, -dy, dx, reach))
                }
              }
          samples += doubleArrayOf(sx, sy, level.toDouble())
        }
      }
      pts.lastOrNull()?.let { samples += doubleArrayOf(it[0], it[1], samples.lastOrNull()?.get(2) ?: 0.0) }
      val levels = smooth(IntArray(samples.size) { samples[it][2].toInt() })
      val width = (0.55 * roadWidth(road.cls, z.toDouble()) * scale).toFloat().coerceAtLeast(2f)
      var i = 0
      while (i < levels.size) {
        val l = levels[i]
        if (l <= 0) { i++; continue }
        var j = i
        while (j + 1 < levels.size && levels[j + 1] == l) j++
        // A run shorter than a few road widths read as a stray dot, not traffic.
        if (j - i >= MIN_RUN) {
          val path = Path().apply {
            moveTo(samples[i][0].toFloat(), samples[i][1].toFloat())
            for (k in i + 1..min(j + 1, samples.lastIndex)) lineTo(samples[k][0].toFloat(), samples[k][1].toFloat())
          }
          runs[l - 1] += path to width
        }
        i = j + 1
      }
    }
    for (level in 0 until 3) for ((path, width) in runs[level]) canvas.drawPath(path, paints[level].apply { strokeWidth = width })
  }

  /**
   * The traffic in the car's own lane along [route] (its first [upTo] metres), read from Google's
   * tiles on the side the car drives: the spans the route line is coloured by when Google's own
   * route doesn't run on our road. Null when Google's tiles don't answer. [keepLeft]: Google draws
   * each direction's line on the side it drives, the left in India and the UK, the right in the
   * Americas, so the wrong side read the oncoming lane's jams as ours.
   */
  suspend fun laneSpans(route: List<GeographicCoordinate>, http: OkHttpClient, upTo: Double = 15_000.0, keepLeft: Boolean = true): List<TrafficSpan>? =
      withContext(Dispatchers.IO) {
        if (route.size < 2) return@withContext null
        val z = LANE_ZOOM
        val line = RouteLine(route)
        val end = min(line.length, upTo)
        val tiles = HashMap<Long, IntArray?>()
        var size = 512
        fun pixels(tx: Int, ty: Int): IntArray? =
            tiles.getOrPut((tx.toLong() shl 32) or (ty.toLong() and 0xFFFFFFFFL)) {
              runCatching {
                    val request = Request.Builder().url("${url((tx + ty) and 3)}&x=$tx&y=$ty&z=$z").header("User-Agent", "Mozilla/5.0").build()
                    http.newCall(request).execute().use { r -> if (r.isSuccessful) r.body.bytes() else null }
                  }
                  .getOrNull()
                  ?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                  ?.let { b -> size = b.width; IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) } }
            }
        val reach = reach(z)
        val along = ArrayList<Double>()
        val levels = ArrayList<Int>()
        var missing = 0
        var d = 0.0
        while (d < end) {
          val p = line.at(d)
          val b = Math.toRadians(line.bearingAt(d))
          val (wx, wy) = worldPixel(p.lat, p.lng, z, size)
          val tx = floor(wx / size).toInt()
          val ty = floor(wy / size).toInt()
          val px = pixels(tx, ty)
          if (px == null) missing++
          val dx = sin(b)
          val dy = -cos(b)
          levels +=
              if (px == null) 0
              else if (keepLeft) side(px, size, size, wx - tx * size, wy - ty * size, dy, -dx, reach)
              else side(px, size, size, wx - tx * size, wy - ty * size, -dy, dx, reach)
          along += d
          d += LANE_STEP_M
        }
        if (along.isEmpty() || missing > along.size / 2) return@withContext null
        val smooth = smooth(levels.toIntArray())
        val spans = ArrayList<TrafficSpan>()
        var i = 0
        while (i < smooth.size) {
          val l = smooth[i]
          if (l <= 0) { i++; continue }
          var j = i
          while (j + 1 < smooth.size && smooth[j + 1] == l) j++
          val from = along[i]
          val to = along[j] + LANE_STEP_M
          val last = spans.lastOrNull()
          if (last != null && last.level == l && from - last.to < 30.0) spans[spans.lastIndex] = last.copy(to = to)
          else spans += TrafficSpan(from, to, l)
          i = j + 1
        }
        spans.filter { it.to - it.from >= 40.0 }
      }

  /**
   * The level of the nearest Google line from (x, y) along (nx, ny): 0 moving (or none within
   * [reach] pixels), 1 busy, 2 slow, 3 jammed. Starts a little the other way, for a line drawn a
   * pixel or two off our road.
   */
  internal fun side(px: IntArray, w: Int, h: Int, x: Double, y: Double, nx: Double, ny: Double, reach: Int): Int {
    for (k in -3..reach) {
      val sx = (x + nx * k).roundToInt()
      val sy = (y + ny * k).roundToInt()
      if (sx !in 0 until w || sy !in 0 until h) continue
      val l = levelOf(px[sy * w + sx])
      if (l >= 0) return l
    }
    return 0
  }

  /** One of Google's pixels: -1 nothing (clear, or the dark edge round a line), 0 moving, 1 busy, 2 slow, 3 jammed. */
  internal fun levelOf(c: Int): Int {
    if (c ushr 24 < 100) return -1
    val r = c shr 16 and 255
    val g = c shr 8 and 255
    val b = c and 255
    if (max(r, max(g, b)) < 60) return -1
    return when {
      g >= r -> 0
      r > 200 && g > 120 -> 1
      r > 200 -> 2
      r > g + 40 -> 3
      else -> -1
    }
  }

  /**
   * Google's traffic colours, in place, to [colours] (jammed, slow, busy): green (moving) goes,
   * amber is busy, red slow, dark red jammed. Each pixel keeps its own alpha, so edges stay smooth.
   */
  internal fun recolour(px: IntArray, colours: IntArray) {
    for (i in px.indices) {
      val c = px[i]
      val a = c ushr 24
      if (a == 0) continue
      val r = c shr 16 and 255
      val g = c shr 8 and 255
      val to =
          when {
            g >= r -> 0
            r > 200 && g > 120 -> colours[2]
            r > 200 -> colours[1]
            r > g + 40 -> colours[0]
            else -> 0
          }
      px[i] = if (to == 0) 0 else (a shl 24) or (to and 0xFFFFFF)
    }
  }

  /** Each level replaced by the commonest in the five around it, so a stray pixel doesn't break a jam into dashes. */
  internal fun smooth(levels: IntArray): IntArray =
      IntArray(levels.size) { i ->
        val counts = IntArray(4)
        for (k in max(0, i - 2)..min(levels.lastIndex, i + 2)) counts[levels[k].coerceIn(0, 3)]++
        val best = counts.indices.maxByOrNull { counts[it] }!!
        if (counts[best] == counts[levels[i].coerceIn(0, 3)]) levels[i] else best
      }

  /**
   * Whether (x, y), heading (dx, dy), runs along the route within [near] pixels (the route's road or
   * the one beside it), or is within [close] of it at any angle: a cross street's last metres, which
   * left a dash on the route line.
   */
  private fun beside(x: Double, y: Double, dx: Double, dy: Double, onRoute: List<DoubleArray>, near: Double, close: Double): Boolean {
    for (s in onRoute) {
      val ex = s[2] - s[0]
      val ey = s[3] - s[1]
      val len2 = ex * ex + ey * ey
      if (len2 < 1e-6) continue
      val t = (((x - s[0]) * ex + (y - s[1]) * ey) / len2).coerceIn(0.0, 1.0)
      val d = hypot(x - (s[0] + ex * t), y - (s[1] + ey * t))
      if (d > near) continue
      if (d < close) return true
      if (abs(dx * ex + dy * ey) / kotlin.math.sqrt(len2) > 0.8) return true
    }
    return false
  }

  /** The route's segments that come near this tile, in its pixels. */
  private fun routeSegments(z: Int, x: Int, y: Int, w: Int, clear: Double): List<DoubleArray> {
    val r = route
    if (r.size < 2) return emptyList()
    val pad = clear + 8.0
    val out = ArrayList<DoubleArray>()
    var prev = tilePixel(r[0].lat, r[0].lng, z, x, y, w)
    for (i in 1 until r.size) {
      val p = tilePixel(r[i].lat, r[i].lng, z, x, y, w)
      if (max(prev[0], p[0]) >= -pad && min(prev[0], p[0]) <= w + pad && max(prev[1], p[1]) >= -pad && min(prev[1], p[1]) <= w + pad) {
        out += doubleArrayOf(prev[0], prev[1], p[0], p[1])
      }
      prev = p
    }
    return out
  }

  /**
   * How far either side of the route the layer stays clear, in tile pixels: [CLEAR_M] on the ground
   * at every zoom. Counted in pixels it shrank to 15 m close to the car, and the other carriageway
   * kept its red line beside the route (DHU, 17 Dec).
   */
  private fun corridor(z: Int, y: Int, w: Int): Double {
    val n = (1 shl z).toDouble()
    val lat = kotlin.math.atan(kotlin.math.sinh(PI * (1 - 2 * (y + 0.5) / n)))
    val metresPerPixel = 40_075_016.7 * cos(lat) / (n * w)
    return max(reach(z) + 4.0, CLEAR_M / metresPerPixel)
  }

  /** How far from a road its Google line can sit, in tile pixels (Google's roads widen with zoom). */
  internal fun reach(z: Int): Int = (12 * 1.4.pow(z - 14) + 4).roundToInt().coerceIn(10, 70)

  /** Our map's road width in screen pixels at [z] (the car styles' road-* layers). */
  internal fun roadWidth(cls: String, z: Double): Double {
    val stops =
        when (cls) {
          "motorway" -> doubleArrayOf(1.875, 4.6875, 14.84375, 34.375)
          "trunk", "primary" -> doubleArrayOf(1.5625, 4.0625, 13.28125, 29.6875)
          "secondary", "tertiary" -> doubleArrayOf(0.9375, 2.8125, 10.15625, 23.4375)
          "minor" -> doubleArrayOf(0.0, 1.25, 6.25, 17.1875)
          else -> doubleArrayOf(0.0, 0.0, 3.4375, 9.375)
        }
    val zooms = doubleArrayOf(10.0, 13.0, 16.0, 18.0)
    if (z >= 18) return stops[3] * 2.0.pow(z - 18)
    if (z <= 10) return stops[0]
    val i = (1..3).first { z <= zooms[it] } - 1
    val t = (1.5.pow(z - zooms[i]) - 1) / (1.5.pow(zooms[i + 1] - zooms[i]) - 1)
    return stops[i] + (stops[i + 1] - stops[i]) * t
  }

  private fun worldPixel(lat: Double, lng: Double, z: Int, size: Int): Pair<Double, Double> {
    val n = (1 shl z).toDouble() * size
    val r = Math.toRadians(lat)
    return (lng + 180.0) / 360.0 * n to (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * n
  }

  private fun tilePixel(lat: Double, lng: Double, z: Int, x: Int, y: Int, size: Int): DoubleArray {
    val (wx, wy) = worldPixel(lat, lng, z, size)
    return doubleArrayOf(wx - x.toDouble() * size, wy - y.toDouble() * size)
  }

  /** Pixels between samples along a road. */
  private const val STEP_PX = 3.0
  /** Samples in the shortest run drawn (about 15 px). */
  private const val MIN_RUN = 5
  /** The route's road and the carriageway or service road beside it. */
  private const val CLEAR_M = 40.0
  /** Any road, at any angle, this close to the route is left to the route line. */
  private const val CROSS_M = 25.0
  private const val LANE_ZOOM = 15
  private const val LANE_STEP_M = 12.0

  /** A clear 1 x 1 PNG: shown when a tile can't be read, never Google's own lines. */
  private val EMPTY: ByteArray by lazy {
    ByteArrayOutputStream().use { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
  }
}
