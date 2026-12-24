package com.thealgothrim.overworld.traffic

import com.thealgothrim.overworld.lang.Lang
import com.thealgothrim.overworld.lang.tr
import android.util.Log
import com.thealgothrim.overworld.BuildConfig
import com.thealgothrim.overworld.AppModule
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import uniffi.ferrostar.GeographicCoordinate

/** Things on or near the road worth showing: signals, cameras and live incidents. */
enum class RoadFeatureKind(val incident: Boolean, private val en: String) {
  TRAFFIC_LIGHT(false, "Traffic light"),
  SPEED_CAMERA(false, "Speed camera"),
  ACCIDENT(true, "Accident"),
  ROADWORKS(true, "Road works"),
  CLOSURE(true, "Road closed"),
  LANE_CLOSED(true, "Lane closed"),
  JAM(true, "Traffic jam"),
  BROKEN_DOWN(true, "Broken-down vehicle"),
  FLOODING(true, "Flooding"),
  HAZARD(true, "Hazard");

  val label: String
    get() = tr(en)
}

data class RoadFeature(
    val kind: RoadFeatureKind,
    val at: GeographicCoordinate,
    val description: String? = null,
    /** Delay in seconds the incident adds, when known. */
    val delaySeconds: Double = 0.0,
    /** 0 unknown, 1 minor, 2 moderate, 3 major, 4 closure. */
    val magnitude: Int = 0,
    /** Metres along the route where it sits; null when it is not on the route. */
    val along: Double? = null,
    /** A camera's limit, as known or guessed (see CameraBook.limit). */
    val limit: CameraLimit? = null,
    /** On the map, but no alert or chime: plain CCTV beside a main road. */
    val quiet: Boolean = false,
)

/** A stretch of the route in traffic, in metres along it. [level]: 1 slow, 2 heavy, 3 closed. */
data class TrafficSpan(val from: Double, val to: Double, val level: Int)

/** Live traffic for one route: travel time and the stretches in traffic. */
data class RouteTraffic(val eta: TrafficEta?, val spans: List<TrafficSpan>)

/** Travel time with live traffic for the rest of a trip. */
data class TrafficEta(val travelSeconds: Double, val delaySeconds: Double, val noTrafficSeconds: Double) {
  /** 0 = clear, 1 = some traffic, 2 = heavy, the way Google colours the time. */
  val level: Int
    get() {
      val ratio = if (noTrafficSeconds > 0) delaySeconds / noTrafficSeconds else 0.0
      return when {
        ratio < 0.15 -> 0
        ratio < 0.5 -> 1
        else -> 2
      }
    }
}

/**
 * Road data around a route.
 * - Traffic lights and speed cameras come from OpenStreetMap through the Overpass API (no key).
 * - Live traffic on every road: Google's own traffic tiles (GoogleTraffic), no key.
 * - Live time and jams on the route: Google's directions (OverworldRoutes.routeTraffic).
 * - TomTom (incidents, fallback route times) only with a key someone puts in local.properties:
 *   Play and GitHub builds carry none since 0.7.2, so nothing here can run up a bill.
 */
class TrafficService(private val http: OkHttpClient) {
  val tomtomKey: String = BuildConfig.TOMTOM_KEY
  private val hasTomTom: Boolean
    get() = tomtomKey.isNotBlank()

  /** Whether Google may be asked (Settings > Google routes and search); set by AppModule. */
  var googleAllowed: () -> Boolean = { true }

  /** The map-wide traffic layer can be shown: it comes from Google. */
  val hasLiveTraffic: Boolean
    get() = googleAllowed()

  /** Accidents, works and closures: TomTom's, so only with its key. */
  val hasIncidents: Boolean
    get() = hasTomTom

  /** India's cameras on the phone (see CameraBook); Overpass is asked only outside it. */
  var book: CameraBook? = null

  /** Google's time and jams for a route (see OverworldRoutes.routeTraffic); tried before TomTom. */
  var google: (suspend (List<GeographicCoordinate>) -> RouteTraffic?)? = null

  /** Some source of live time on a route: Google, or TomTom with its key. */
  val hasRouteTraffic: Boolean
    get() = google != null || hasTomTom

  /** Set when the traffic layer can be drawn; the style builds Google's tile URLs per world (see GoogleTraffic). */
  val flowTilesUrl: String?
    get() = if (hasLiveTraffic) "google-traffic" else null

  /**
   * For Overpass, which can take its full 25 s server timeout on a long route; the shared client
   * stops at 20 s. Overpass asks every app for its name, version and a contact page, and they go on
   * here, last: the shared client writes its own old name over any set on the request.
   */
  private val slowHttp: OkHttpClient by lazy {
    http.newBuilder()
        .callTimeout(45, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", "OverworldMaps/${BuildConfig.VERSION_NAME} (Android; +https://github.com/TheAlgo7/overworld-maps)").build()) }
        .build()
  }

  // ------------------------------------------------------------------ OpenStreetMap

  /**
   * Traffic lights along the route, from the routing engine itself: Valhalla walks the route's
   * edges and flags every junction with signals (OpenStreetMap highway=traffic_signals). One quick
   * call to the server that made the route, instead of a slow Overpass search.
   */
  /** What the routing server knows about a route's roads: its traffic lights and its flyovers. */
  data class RouteAttributes(
      val lights: List<RoadFeature>,
      /** Stretches on a bridge or flyover, as metres along the route. */
      val bridges: List<ClosedFloatingPointRange<Double>>,
  )

  suspend fun routeAttributes(route: List<GeographicCoordinate>): RouteAttributes =
      withContext(Dispatchers.IO) {
        val none = RouteAttributes(emptyList(), emptyList())
        if (route.size < 2) return@withContext none
        val shape = encodePolyline6(route)
        val body =
            listOf("edge_walk", "map_snap").firstNotNullOfOrNull { match -> traceAttributes(shape, match) }
                ?: return@withContext none
        val root = JSONObject(body)
        val matched = root.optString("shape").takeIf { it.isNotEmpty() }?.let(::decodePolyline6) ?: route
        val edges = root.optJSONArray("edges") ?: return@withContext none
        val line = RouteLine(matched)
        // Measured on the route as asked, so the stretches line up with the route the map draws.
        val asked = RouteLine(route)
        val lights = mutableListOf<RoadFeature>()
        val bridges = mutableListOf<ClosedFloatingPointRange<Double>>()
        for (i in 0 until edges.length()) {
          val edge = edges.getJSONObject(i)
          val signal = edge.optBoolean("traffic_signal") || edge.optJSONObject("end_node")?.optBoolean("traffic_signal") == true
          val end = matched.getOrNull(edge.optInt("end_shape_index", -1)) ?: continue
          // A big junction can have a signal on each carriageway; show one light per junction.
          if (signal && lights.none { metres(it.at, end) < 55.0 }) {
            lights += RoadFeature(RoadFeatureKind.TRAFFIC_LIGHT, end, along = line.project(end).first)
          }
          if (edge.optBoolean("bridge")) {
            val start = matched.getOrNull(edge.optInt("begin_shape_index", -1)) ?: continue
            val from = asked.project(start).first
            val to = asked.project(end).first
            if (to <= from) continue
            // One stretch per flyover: its edges join end to end.
            val last = bridges.lastOrNull()
            if (last != null && from - last.endInclusive < 5.0) bridges[bridges.lastIndex] = last.start..maxOf(last.endInclusive, to)
            else bridges += from..to
          }
        }
        RouteAttributes(lights, bridges)
      }

  suspend fun trafficLights(route: List<GeographicCoordinate>): List<RoadFeature> = routeAttributes(route).lights

  private fun traceAttributes(shape: String, match: String): String? {
    val payload =
        JSONObject()
            .put("encoded_polyline", shape)
            .put("shape_match", match)
            .put("costing", "auto")
            .put(
                "filters",
                JSONObject()
                    .put("attributes", JSONArray(listOf("shape", "edge.begin_shape_index", "edge.end_shape_index", "edge.traffic_signal", "node.traffic_signal", "edge.bridge")))
                    .put("action", "include"),
            )
    return try {
      val request = Request.Builder().url(TRACE_URL).post(payload.toString().toRequestBody(JSON)).build()
      http.newCall(request).execute().use { r ->
        if (r.isSuccessful) r.body.string() else null.also { Log.w(TAG, "trace_attributes $match -> ${r.code}") }
      }
    } catch (e: Exception) {
      Log.w(TAG, "trace_attributes $match failed", e)
      null
    }
  }

  /**
   * What a camera search found. Not [complete]: Overpass didn't answer for part of the area, so
   * cameras may be missing and it's worth asking again. Up to 0.7.5 no answer looked just like no
   * cameras, and a trip outside India kept that for its whole length.
   */
  data class CameraSearch<T>(val found: List<T>, val complete: Boolean)

  /**
   * Cameras along the route: from the lists on the phone in India and Italy ([CameraBook]), from
   * OpenStreetMap through Overpass elsewhere. Overpass is quick at "cameras in this box" and slow
   * at "cameras near a long line", so this asks for small boxes along the route and measures here.
   */
  suspend fun speedCameras(route: List<GeographicCoordinate>): CameraSearch<RoadFeature> =
      withContext(Dispatchers.IO) {
        if (route.size < 2) return@withContext CameraSearch(emptyList(), true)
        val line = RouteLine(route)
        val boxes = line.chunkBoxes(chunkMetres = 4000.0, padMetres = 60.0)
        val book = book
        val listed =
            if (book == null) emptyList()
            else
                boxes
                    .flatMap { (s, w, n, e) -> book.inBox(s, w, n, e) }
                    .distinct()
                    .mapNotNull { c ->
                      val (along, off) = line.project(c.at)
                      // On the route, and facing the way it goes: not the other carriageway or the cross street.
                      if (off > 30.0 || !c.watches(line.bearingAt(along))) null
                      else RoadFeature(RoadFeatureKind.SPEED_CAMERA, c.at, along = along, limit = book.limit(c), quiet = !c.alerts)
                    }
        // A trip can cross a border: only the stretches no list answers for are asked about.
        val asked = cameras(boxes.filterNot { (s, w, n, e) -> CameraBan.holds(s, w, n, e) || book?.covers(s, w, n, e) == true })
        val others =
            asked.orEmpty().mapNotNull { at ->
              val (along, off) = line.project(at)
              if (off <= 30.0 && listed.none { metres(it.at, at) < SAME_CAMERA_M }) RoadFeature(RoadFeatureKind.SPEED_CAMERA, at, along = along) else null
            }
        CameraSearch((listed + others).filterNot { CameraBan.at(it.at) }.sortedBy { it.along }, complete = asked != null)
      }

  /** Cameras within about [radiusMetres] of [center], for alerts while driving without a trip. */
  suspend fun camerasAround(center: GeographicCoordinate, radiusMetres: Double): CameraSearch<Camera> =
      withContext(Dispatchers.IO) {
        val dLat = radiusMetres / 111_320.0
        val dLng = radiusMetres / (111_320.0 * cos(Math.toRadians(center.lat)))
        val box = listOf(center.lat - dLat, center.lng - dLng, center.lat + dLat, center.lng + dLng)
        val (s, w, n, e) = box
        if (CameraBan.holds(s, w, n, e)) return@withContext CameraSearch(emptyList(), true)
        val listed = book?.around(center, radiusMetres).orEmpty()
        if (book?.covers(s, w, n, e) == true) return@withContext CameraSearch(listed, true)
        val asked = cameras(listOf(box))
        val others = asked.orEmpty().filter { at -> listed.none { metres(it.at, at) < SAME_CAMERA_M } }.map { Camera(it, 'S', 0, 0, 'u', emptyList()) }
        CameraSearch((listed + others).filterNot { CameraBan.at(it.at) }, complete = asked != null)
      }

  /**
   * Every speed and red-light camera OpenStreetMap has in the [south, west, north, east] boxes, null
   * when no server answered. Not number-plate cameras: in Europe those mostly guard city centres'
   * no-entry zones (690 around Milan against 25 speed cameras), and an alert for each is noise.
   */
  private suspend fun cameras(boxes: List<List<Double>>): List<GeographicCoordinate>? {
    if (boxes.isEmpty()) return emptyList()
    val parts =
        boxes.joinToString("") { (s, w, n, e) ->
          val b = String.format(Locale.US, "%.5f,%.5f,%.5f,%.5f", s, w, n, e)
          "node[highway=speed_camera]($b);rel[type=enforcement][enforcement~\"^(maxspeed|average_speed|traffic_signals)$\"]($b);"
        }
    val body = overpass("[out:json][timeout:25];($parts);out center;") ?: return null
    val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
    // A search that ran out of time still answers 200, with what it had so far and a remark.
    if (root.optString("remark").contains("error")) return null.also { Log.w(TAG, "overpass: ${root.optString("remark")}") }
    val elements = root.optJSONArray("elements") ?: return null
    return (0 until elements.length()).mapNotNull { i ->
      val e = elements.getJSONObject(i)
      // Nodes carry their own point; an enforcement relation is placed at the centre of its members.
      val lat = e.optDouble("lat").takeUnless { it.isNaN() } ?: e.optJSONObject("center")?.optDouble("lat") ?: return@mapNotNull null
      val lng = e.optDouble("lon").takeUnless { it.isNaN() } ?: e.optJSONObject("center")?.optDouble("lon") ?: return@mapNotNull null
      GeographicCoordinate(lat, lng)
    }
  }

  private suspend fun overpass(query: String): String? {
    // Volunteers run both and either can be at capacity for minutes (502, 504, 429 on 24 Dec), so the
    // caller has to ask again later; India and Italy come from the phone's own lists instead.
    val servers = listOf("https://overpass.kumi.systems/api/interpreter", "https://overpass-api.de/api/interpreter", "https://overpass.kumi.systems/api/interpreter")
    for ((i, url) in servers.withIndex()) {
      try {
        val request = Request.Builder().url(url).post(FormBody.Builder().add("data", query).build()).build()
        slowHttp.newCall(request).execute().use { r ->
          if (r.isSuccessful) return r.body.string()
          Log.w(TAG, "overpass $url -> ${r.code}")
        }
      } catch (e: Exception) {
        Log.w(TAG, "overpass $url failed", e)
      }
      if (i < servers.lastIndex) delay(1500)
    }
    return null
  }

  // ------------------------------------------------------------------ TomTom

  /** Live incidents on [route], placed in metres along all of it; [from]: how far the car has come. */
  suspend fun incidents(route: List<GeographicCoordinate>, from: Double = 0.0): List<RoadFeature> =
      withContext(Dispatchers.IO) {
        if (!hasTomTom || route.size < 2) return@withContext emptyList()
        val line = RouteLine(route)
        // TomTom limits a query to 10,000 km²; long trips ask about the next stretch only, from
        // where the car is. Measured from the start, a long trip got none past its first 100 km.
        val ahead = if (from > 50.0) RouteLine(line.slice(from, line.length)) else line
        val box = ahead.boundingBox(maxAreaKm2 = 9000.0, pad = 0.01)
        val fields = "{incidents{type,geometry{type,coordinates},properties{iconCategory,magnitudeOfDelay,events{description},delay,from,to}}}"
        val url =
            "https://api.tomtom.com/traffic/services/5/incidentDetails?key=$tomtomKey" +
                "&bbox=${box.joinToString(",") { String.format(Locale.US, "%.5f", it) }}" +
                "&fields=${URLEncoder.encode(fields, "UTF-8")}&language=${if (Lang.tag == "en") "en-GB" else Lang.region}&timeValidityFilter=present"
        val body = get(url) ?: return@withContext emptyList()
        val list = JSONObject(body).optJSONArray("incidents") ?: return@withContext emptyList()
        (0 until list.length()).mapNotNull { i ->
          val inc = list.getJSONObject(i)
          val props = inc.optJSONObject("properties") ?: return@mapNotNull null
          val kind = incidentKind(props.optInt("iconCategory")) ?: return@mapNotNull null
          val points = coordinates(inc.optJSONObject("geometry"))
          val at = points.firstOrNull() ?: return@mapNotNull null
          val events = props.optJSONArray("events")
          val description = events?.optJSONObject(0)?.optString("description")?.takeIf { it.isNotBlank() }
          RoadFeature(
              kind = kind,
              at = at,
              description = description,
              delaySeconds = props.optDouble("delay", 0.0).takeUnless { it.isNaN() } ?: 0.0,
              magnitude = props.optInt("magnitudeOfDelay"),
              along = alongRoute(line, points),
          )
        }
      }

  /**
   * Live time and jams on [route]: Google's when its route drives the same road (its times are the
   * ones people check against). Otherwise the jams in our own lane, read off Google's traffic map
   * (no time then: the routing server's stays), and TomTom only in a build with its key.
   */
  suspend fun routeTraffic(route: List<GeographicCoordinate>, keepLeft: Boolean = true): RouteTraffic? {
    if (route.size < 2) return null
    google?.let { ask -> runCatching { ask(route) }.getOrNull()?.let { return it.also { lastRouteTrafficSource = "Google" } } }
    if (googleAllowed()) {
      runCatching { GoogleTraffic.laneSpans(route, http, keepLeft = keepLeft) }.getOrNull()?.let { spans -> return RouteTraffic(null, spans).also { lastRouteTrafficSource = "Google's map (${spans.size} jams)" } }
    }
    return tomtomRouteTraffic(route)?.also { lastRouteTrafficSource = "TomTom" }
  }

  /** Who answered the last [routeTraffic], for the drive log. */
  @Volatile var lastRouteTrafficSource: String = "none"
    private set

  private suspend fun tomtomRouteTraffic(route: List<GeographicCoordinate>): RouteTraffic? =
      withContext(Dispatchers.IO) {
        if (!hasTomTom || route.size < 2) return@withContext null
        val line = RouteLine(route)
        val support = JSONArray(line.spaced(150).map { JSONObject().put("latitude", it.lat).put("longitude", it.lng) })
        fun point(p: GeographicCoordinate) = String.format(Locale.US, "%.6f,%.6f", p.lat, p.lng)
        val url =
            "https://api.tomtom.com/routing/1/calculateRoute/${point(route.first())}:${point(route.last())}/json" +
                "?key=$tomtomKey&traffic=true&sectionType=traffic&computeTravelTimeFor=all&routeType=fastest&travelMode=car"
        val body =
            try {
              val request = Request.Builder().url(url).post(JSONObject().put("supportingPoints", support).toString().toRequestBody(JSON)).build()
              http.newCall(request).execute().use { r ->
                if (r.isSuccessful) r.body.string() else null.also { Log.w(TAG, "route traffic -> ${r.code}") }
              }
            } catch (e: Exception) {
              Log.w(TAG, "route traffic failed", e)
              null
            } ?: return@withContext null
        val found = JSONObject(body).optJSONArray("routes")?.optJSONObject(0) ?: return@withContext null
        val summary = found.optJSONObject("summary") ?: return@withContext null
        val travel = summary.optDouble("travelTimeInSeconds")
        if (travel.isNaN()) return@withContext null
        // TomTom rebuilds our route from points along it. Should it have taken another way (a
        // different length), its time belongs to that way, not ours: the routing server's stays.
        val length = summary.optDouble("lengthInMeters", line.length)
        if (line.length > 500 && kotlin.math.abs(length - line.length) > line.length * 0.2) {
          Log.w(TAG, "route traffic for ${length.toInt()} m, asked ${line.length.toInt()} m; not used")
          return@withContext null
        }
        val free = summary.optDouble("noTrafficTravelTimeInSeconds", travel)
        // trafficDelayInSeconds only counts the queues (it reads 0 in an ordinary rush hour); the
        // traffic you feel is the gap to the empty-road time.
        val queues = summary.optDouble("trafficDelayInSeconds", 0.0)
        val eta = TrafficEta(travelSeconds = travel, delaySeconds = maxOf(travel - free, queues, 0.0), noTrafficSeconds = free)

        // Section indices count TomTom's points across all legs.
        val points = buildList {
          val legs = found.optJSONArray("legs") ?: JSONArray()
          for (l in 0 until legs.length()) {
            val pts = legs.getJSONObject(l).optJSONArray("points") ?: continue
            for (i in 0 until pts.length()) pts.getJSONObject(i).let { add(GeographicCoordinate(it.getDouble("latitude"), it.getDouble("longitude"))) }
          }
        }
        val sections = found.optJSONArray("sections") ?: JSONArray()
        val spans =
            (0 until sections.length()).mapNotNull { i ->
              val sec = sections.getJSONObject(i)
              if (sec.optString("sectionType") != "TRAFFIC") return@mapNotNull null
              val start = points.getOrNull(sec.optInt("startPointIndex", -1)) ?: return@mapNotNull null
              val end = points.getOrNull(sec.optInt("endPointIndex", -1)) ?: return@mapNotNull null
              val from = line.project(start).first
              val to = line.project(end).first
              if (to - from < 20.0) return@mapNotNull null
              val magnitude = sec.optInt("magnitudeOfDelay")
              val speed = sec.optDouble("effectiveSpeedInKmh", 99.0)
              val level =
                  when {
                    magnitude >= 4 || sec.optString("simpleCategory") == "ROAD_CLOSURE" -> 3
                    magnitude == 3 || speed < 12 -> 2
                    else -> 1
                  }
              TrafficSpan(from, to, level)
            }
        RouteTraffic(eta, spans)
      }

  private fun get(url: String): String? =
      try {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
          if (r.isSuccessful) r.body.string() else null.also { Log.w(TAG, "GET ${url.substringBefore('?')} -> ${r.code}") }
        }
      } catch (e: Exception) {
        Log.w(TAG, "GET ${url.substringBefore('?')} failed", e)
        null
      }

  private fun incidentKind(iconCategory: Int): RoadFeatureKind? =
      when (iconCategory) {
        1 -> RoadFeatureKind.ACCIDENT
        6 -> RoadFeatureKind.JAM
        7 -> RoadFeatureKind.LANE_CLOSED
        8 -> RoadFeatureKind.CLOSURE
        9 -> RoadFeatureKind.ROADWORKS
        11 -> RoadFeatureKind.FLOODING
        14 -> RoadFeatureKind.BROKEN_DOWN
        2, 3, 4, 5, 10 -> RoadFeatureKind.HAZARD
        else -> null
      }

  private fun coordinates(geometry: JSONObject?): List<GeographicCoordinate> {
    val coords = geometry?.optJSONArray("coordinates") ?: return emptyList()
    if (geometry.optString("type") == "Point") return listOf(GeographicCoordinate(coords.getDouble(1), coords.getDouble(0)))
    return (0 until coords.length()).mapNotNull { i ->
      coords.optJSONArray(i)?.let { GeographicCoordinate(it.getDouble(1), it.getDouble(0)) }
    }
  }

  /**
   * Metres along the route where an incident starts, or null when it is not on the route. A
   * stretch (a jam, a closed road) counts only when it runs along the route, so a closed side
   * street at a junction the route merely crosses is left out.
   */
  private fun alongRoute(line: RouteLine, points: List<GeographicCoordinate>): Double? {
    if (points.isEmpty()) return null
    if (points.size == 1) return line.project(points[0]).takeIf { it.second < 40.0 }?.first
    val samples = List(5) { i -> points[(i * (points.size - 1)) / 4] }.distinct()
    val hits = samples.map { line.project(it) }.filter { it.second < 35.0 }
    return if (hits.size * 10 >= samples.size * 6) hits.minOf { it.first } else null
  }

  private companion object {
    const val TAG = "TrafficService"
    /** Two cameras closer than this, one from a list and one from Overpass, are the same one. */
    const val SAME_CAMERA_M = 15.0
    val TRACE_URL = AppModule.VALHALLA_URL.replace("/route", "/trace_attributes")
    val JSON = "application/json".toMediaType()
  }
}

// -------------------------------------------------------------------- geometry

internal fun metres(a: GeographicCoordinate, b: GeographicCoordinate): Double {
  val kx = 111_320.0 * cos(Math.toRadians((a.lat + b.lat) / 2))
  val dx = (b.lng - a.lng) * kx
  val dy = (b.lat - a.lat) * 111_320.0
  return kotlin.math.sqrt(dx * dx + dy * dy)
}

/** Google's polyline format at 6 decimals, as Valhalla uses it. */
internal fun encodePolyline6(points: List<GeographicCoordinate>): String {
  val out = StringBuilder()
  var lastLat = 0L
  var lastLng = 0L
  fun put(delta: Long) {
    var v = if (delta < 0) (delta shl 1).inv() else delta shl 1
    while (v >= 0x20) {
      out.append(((0x20L or (v and 0x1f)) + 63).toInt().toChar())
      v = v shr 5
    }
    out.append((v + 63).toInt().toChar())
  }
  for (p in points) {
    val lat = Math.round(p.lat * 1e6)
    val lng = Math.round(p.lng * 1e6)
    put(lat - lastLat)
    put(lng - lastLng)
    lastLat = lat
    lastLng = lng
  }
  return out.toString()
}

internal fun decodePolyline6(encoded: String): List<GeographicCoordinate> {
  val points = mutableListOf<GeographicCoordinate>()
  var i = 0
  var lat = 0L
  var lng = 0L
  fun next(): Long {
    var result = 0L
    var shift = 0
    while (true) {
      val b = encoded[i++].code - 63
      result = result or ((b and 0x1f).toLong() shl shift)
      shift += 5
      if (b < 0x20) break
    }
    return if (result and 1L != 0L) (result shr 1).inv() else result shr 1
  }
  while (i < encoded.length) {
    lat += next()
    lng += next()
    points += GeographicCoordinate(lat / 1e6, lng / 1e6)
  }
  return points
}

/** A route polyline with distances along it. */
class RouteLine(private val points: List<GeographicCoordinate>) {
  private val cumulative: DoubleArray =
      DoubleArray(points.size).also { c -> for (i in 1 until points.size) c[i] = c[i - 1] + metres(points[i - 1], points[i]) }

  val length: Double
    get() = cumulative.lastOrNull() ?: 0.0

  /** The route's bearing [along] metres in (degrees from north). */
  fun bearingAt(along: Double): Double {
    if (points.size < 2) return 0.0
    var i = java.util.Arrays.binarySearch(cumulative, along).let { if (it < 0) -it - 2 else it }.coerceIn(0, points.size - 2)
    // Past a repeated point, to a segment with a length.
    while (i < points.size - 2 && cumulative[i + 1] - cumulative[i] < 0.5) i++
    val a = points[i]
    val b = points[i + 1]
    val kx = cos(Math.toRadians(a.lat))
    return (Math.toDegrees(kotlin.math.atan2((b.lng - a.lng) * kx, b.lat - a.lat)) + 360.0) % 360.0
  }

  /** Metres along the route of the closest point, and how far off the route [p] is. */
  fun project(p: GeographicCoordinate): Pair<Double, Double> {
    var best = Double.MAX_VALUE
    var bestAlong = 0.0
    val kx = 111_320.0 * cos(Math.toRadians(p.lat))
    for (i in 0 until points.size - 1) {
      val a = points[i]
      val b = points[i + 1]
      val ax = (a.lng - p.lng) * kx
      val ay = (a.lat - p.lat) * 111_320.0
      val bx = (b.lng - p.lng) * kx
      val by = (b.lat - p.lat) * 111_320.0
      val dx = bx - ax
      val dy = by - ay
      val len2 = dx * dx + dy * dy
      val t = if (len2 == 0.0) 0.0 else ((-ax * dx - ay * dy) / len2).coerceIn(0.0, 1.0)
      val cx = ax + dx * t
      val cy = ay + dy * t
      val d = kotlin.math.sqrt(cx * cx + cy * cy)
      if (d < best) {
        best = d
        bestAlong = cumulative[i] + (cumulative[i + 1] - cumulative[i]) * t
      }
    }
    return bestAlong to best
  }

  /** [south, west, north, east] boxes, each around a stretch of at most [chunkMetres] of the route. */
  fun chunkBoxes(chunkMetres: Double, padMetres: Double): List<List<Double>> {
    if (points.isEmpty()) return emptyList()
    val boxes = mutableListOf<List<Double>>()
    var start = 0
    while (start < points.size) {
      var end = start
      while (end + 1 < points.size && cumulative[end + 1] - cumulative[start] <= chunkMetres) end++
      val stretch = points.subList(start, end + 1)
      val padLat = padMetres / 111_320.0
      val padLon = padMetres / (111_320.0 * cos(Math.toRadians(stretch[0].lat)))
      boxes +=
          listOf(
              stretch.minOf { it.lat } - padLat,
              stretch.minOf { it.lng } - padLon,
              stretch.maxOf { it.lat } + padLat,
              stretch.maxOf { it.lng } + padLon,
          )
      // Overlap by one point so no stretch of road falls between two boxes.
      start = if (end == start) end + 1 else end
      if (end == points.lastIndex) break
    }
    return boxes
  }

  /** At most [n] points spread evenly by distance, always keeping both ends. */
  fun spaced(n: Int): List<GeographicCoordinate> {
    if (points.size <= n) return points
    val gap = length / (n - 1)
    val out = mutableListOf(points.first())
    var next = gap
    for (i in 1 until points.size - 1) {
      if (cumulative[i] >= next) {
        out += points[i]
        next += gap
      }
    }
    out += points.last()
    return out
  }

  /** The point [distance] metres along the route. */
  fun at(distance: Double): GeographicCoordinate {
    if (points.size < 2) return points.first()
    val d = distance.coerceIn(0.0, length)
    var i = 0
    while (i < points.size - 2 && cumulative[i + 1] < d) i++
    val span = cumulative[i + 1] - cumulative[i]
    val t = if (span <= 0) 0.0 else (d - cumulative[i]) / span
    val a = points[i]
    val b = points[i + 1]
    return GeographicCoordinate(a.lat + (b.lat - a.lat) * t, a.lng + (b.lng - a.lng) * t)
  }

  /** The route between [from] and [to] metres along it. */
  fun slice(from: Double, to: Double): List<GeographicCoordinate> =
      buildList {
        add(at(from))
        for (i in points.indices) if (cumulative[i] > from && cumulative[i] < to) add(points[i])
        add(at(to))
      }

  /** [minLon, minLat, maxLon, maxLat], trimmed from the start of the route to stay under [maxAreaKm2]. */
  fun boundingBox(maxAreaKm2: Double, pad: Double): List<Double> {
    var minLon = Double.MAX_VALUE
    var minLat = Double.MAX_VALUE
    var maxLon = -Double.MAX_VALUE
    var maxLat = -Double.MAX_VALUE
    for (p in points) {
      val nMinLon = min(minLon, p.lng - pad)
      val nMinLat = min(minLat, p.lat - pad)
      val nMaxLon = max(maxLon, p.lng + pad)
      val nMaxLat = max(maxLat, p.lat + pad)
      val area = abs(nMaxLon - nMinLon) * 111.32 * cos(Math.toRadians(p.lat)) * abs(nMaxLat - nMinLat) * 111.32
      if (area > maxAreaKm2 && minLon != Double.MAX_VALUE) break
      minLon = nMinLon; minLat = nMinLat; maxLon = nMaxLon; maxLat = nMaxLat
    }
    return listOf(minLon, minLat, maxLon, maxLat)
  }
}

/** Compass bearing from [a] to [b], in degrees. */
internal fun bearing(a: GeographicCoordinate, b: GeographicCoordinate): Double {
  val dx = (b.lng - a.lng) * cos(Math.toRadians((a.lat + b.lat) / 2))
  val dy = b.lat - a.lat
  return (Math.toDegrees(kotlin.math.atan2(dx, dy)) + 360) % 360
}

/** The smaller angle between two compass bearings, 0 to 180. */
internal fun angleBetween(a: Double, b: Double): Double {
  val d = abs(a - b) % 360
  return if (d > 180) 360 - d else d
}
