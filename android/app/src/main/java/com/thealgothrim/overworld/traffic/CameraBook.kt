package com.thealgothrim.overworld.traffic

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.thealgothrim.overworld.DriveLog
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import uniffi.ferrostar.GeographicCoordinate

/**
 * A road camera from OpenStreetMap (see tools/cameras/fetch_cameras.py for what counts and why).
 * [kind]: 'S' speed camera, 'T' traffic or number-plate camera, 'C' plain CCTV beside a main road.
 * [ownLimit] and [roadLimit] are km/h, 0 when unmapped; [roadClass] m/t/p/s/r/u; [axes] the nearest
 * roads' bearings, empty when unknown. [region]: the list it came from, null for one from Overpass.
 */
data class Camera(
    val at: GeographicCoordinate,
    val kind: Char,
    val ownLimit: Int,
    val roadLimit: Int,
    val roadClass: Char,
    val axes: List<Int>,
    val region: CameraRegion? = null,
) {
  /** Worth an alert and the chime. Plain CCTV shows on the map only: Delhi has a thousand of them. */
  val alerts: Boolean
    get() = kind != 'C'

  /** Whether a car heading [course] (degrees) is on one of this camera's roads, going the way it allows. */
  fun watches(course: Double, tolerance: Double = 35.0): Boolean = axes.isEmpty() || axes.any { angle(it.toDouble(), course) <= tolerance }
}

/** The limit to show at a camera: km/h, or null when nothing knows it. [guessed]: from the road's type. */
data class CameraLimit(val kmh: Int?, val guessed: Boolean) {
  companion object {
    val UNKNOWN = CameraLimit(null, false)
  }
}

/**
 * Every road camera in India and Italy on the phone: for each, the file the app ships with, swapped
 * for the weekly one built from OpenStreetMap by the repository's camera job once that's downloaded.
 * Up to 0.7.1 the app asked Overpass for cameras on each drive with one tag, highway=speed_camera:
 * 46 cameras in Delhi NCR where this finds 2,826, and none at all when Overpass was busy. Italy
 * joined after a driver there got no camera alert in 250 km (24 Dec), for that same reason.
 *
 * Limits come, in order, from what the driver set, the camera's own maxspeed, its road's maxspeed,
 * and then the road's type (marked as a guess).
 */
class CameraBook(private val context: Context, private val http: OkHttpClient) {
  private val prefs = context.getSharedPreferences("overworld-camera-book", Context.MODE_PRIVATE)
  private fun file(region: CameraRegion) = File(context.filesDir, "cameras-${region.code}.csv")

  /** India's keys keep the names they had when it was the only list. */
  private fun key(name: String, region: CameraRegion) = if (region == CameraRegion.INDIA) name else "${name}_${region.code}"

  private class Listing(val count: Int, val date: String?, val grid: Map<Long, List<Camera>>)

  @Volatile private var lists: Map<CameraRegion, Listing> = emptyMap()

  private val _info = MutableStateFlow(Info(0, null))
  /** How many cameras are known and the date of the (oldest) list, for Settings. */
  val info: StateFlow<Info> = _info.asStateFlow()

  data class Info(val count: Int, val date: String?)

  private val _userLimits = MutableStateFlow(loadUserLimits())
  /** Limits the driver set for cameras, by [key]. */
  val userLimits: StateFlow<Map<String, Int>> = _userLimits.asStateFlow()

  @Volatile private var loaded = false

  /** Reads the newest camera files; quick (a few thousand lines), but kept off the main thread. */
  suspend fun load() = withContext(Dispatchers.IO) { ensureLoaded() }

  @Synchronized
  private fun ensureLoaded() {
    if (loaded) return
    loaded = true
    for (region in CameraRegion.entries) {
      val bundled = runCatching { context.assets.open(region.asset).bufferedReader().readText() }.getOrNull()
      val downloaded = runCatching { file(region).takeIf { it.exists() }?.readText() }.getOrNull()
      listOfNotNull(bundled, downloaded).maxByOrNull { dateOf(it) ?: "" }?.let { use(region, it) }
    }
  }

  @Synchronized
  private fun use(region: CameraRegion, text: String) {
    val cameras = parse(text, region)
    val grid = HashMap<Long, MutableList<Camera>>()
    for (c in cameras) grid.getOrPut(cell(c.at.lat, c.at.lng)) { mutableListOf() } += c
    lists = lists + (region to Listing(cameras.size, dateOf(text), grid))
    _info.value = Info(lists.values.sumOf { it.count }, lists.values.mapNotNull { it.date }.minOrNull())
  }

  /** Whether one of the lists answers for the whole box [south, west, north, east]; elsewhere the app asks Overpass. */
  fun covers(s: Double, w: Double, n: Double, e: Double): Boolean {
    ensureLoaded()
    val corners = listOf(GeographicCoordinate(s, w), GeographicCoordinate(s, e), GeographicCoordinate(n, w), GeographicCoordinate(n, e))
    return lists.any { (region, list) -> list.count > 0 && corners.all(region::contains) }
  }

  /** Cameras in the box [south, west, north, east]. */
  fun inBox(s: Double, w: Double, n: Double, e: Double): List<Camera> {
    ensureLoaded()
    val out = mutableListOf<Camera>()
    var y = floor(s * CELLS).toLong()
    val y1 = floor(n * CELLS).toLong()
    val x0 = floor(w * CELLS).toLong()
    val x1 = floor(e * CELLS).toLong()
    while (y <= y1) {
      for (x in x0..x1) for (list in lists.values) list.grid[y * KEY_SPAN + x]?.forEach { c -> if (c.at.lat in s..n && c.at.lng in w..e) out += c }
      y++
    }
    return out
  }

  /** Cameras within [radius] metres of [center]. */
  fun around(center: GeographicCoordinate, radius: Double): List<Camera> {
    val dLat = radius / 111_320.0
    val dLng = radius / (111_320.0 * cos(Math.toRadians(center.lat)))
    return inBox(center.lat - dLat, center.lng - dLng, center.lat + dLat, center.lng + dLng).filter { metres(it.at, center) <= radius }
  }

  /** The limit at [camera]: the driver's, its own, its road's, else a guess from the road's type. */
  fun limit(camera: Camera): CameraLimit = limitOf(camera, _userLimits.value[key(camera.at)])

  /** The driver's own limit for the camera at [at] (or a marked one); null clears it. */
  fun setLimit(at: GeographicCoordinate, kmh: Int?) {
    val next = _userLimits.value.toMutableMap()
    if (kmh == null) next.remove(key(at)) else next[key(at)] = kmh
    _userLimits.value = next
    prefs.edit { putString(KEY_USER, next.entries.joinToString(";") { "${it.key}=${it.value}" }) }
  }

  fun userLimit(at: GeographicCoordinate): Int? = _userLimits.value[key(at)]

  /** A camera the car went past, for Settings' list where the driver puts right a wrong limit (parked). */
  data class Passed(val at: GeographicCoordinate, val time: Long)

  private val _passed = MutableStateFlow(loadPassed())
  /** Cameras passed on recent drives, newest first. */
  val passed: StateFlow<List<Passed>> = _passed.asStateFlow()

  fun passed(at: GeographicCoordinate, time: Long = System.currentTimeMillis()) {
    val next = (listOf(Passed(at, time)) + _passed.value.filter { key(it.at) != key(at) }).take(MAX_PASSED)
    _passed.value = next
    prefs.edit { putString(KEY_PASSED, next.joinToString(";") { "${it.at.lat},${it.at.lng},${it.time}" }) }
  }

  fun clearPassed() {
    _passed.value = emptyList()
    prefs.edit { remove(KEY_PASSED) }
  }

  /** The book's camera at [at] (a passed or marked one), if it has one there. */
  fun at(at: GeographicCoordinate): Camera? = around(at, 3.0).minByOrNull { metres(it.at, at) }

  private fun loadPassed(): List<Passed> =
      prefs.getString(KEY_PASSED, null).orEmpty().split(';').mapNotNull { part ->
        val p = part.split(',')
        if (p.size != 3) return@mapNotNull null
        Passed(GeographicCoordinate(p[0].toDoubleOrNull() ?: return@mapNotNull null, p[1].toDoubleOrNull() ?: return@mapNotNull null), p[2].toLongOrNull() ?: return@mapNotNull null)
      }

  /**
   * The weekly files from the repository's camera job, at most once a week and only when changed.
   * Every phone gets every country's whole file: the request says nothing about where the phone is.
   */
  suspend fun refresh(force: Boolean = false) = withContext(Dispatchers.IO) { CameraRegion.entries.forEach { refresh(it, force) } }

  private fun refresh(region: CameraRegion, force: Boolean) {
    val now = System.currentTimeMillis()
    if (!force && now - prefs.getLong(key(KEY_CHECKED, region), 0L) < WEEK_MS) return
    runCatching {
          val request = Request.Builder().url(region.url).header("User-Agent", "OverworldMaps (Android)").apply { prefs.getString(key(KEY_ETAG, region), null)?.let { header("If-None-Match", it) } }.build()
          http.newCall(request).execute().use { r ->
            // 404: not published yet, so the list in the app is the newest there is.
            if (r.code == 304 || r.code == 404) return@use
            if (!r.isSuccessful) error("cameras ${region.code} -> ${r.code}")
            val text = GZIPInputStream(r.body.byteStream()).bufferedReader().readText()
            val cameras = parse(text, region)
            // A broken or cut-off file never replaces a good one.
            if (cameras.size < region.minCameras) error("cameras ${region.code}: only ${cameras.size} in the file")
            val file = file(region)
            val current = dateOf(file.takeIf { it.exists() }?.readText() ?: "") ?: ""
            if ((dateOf(text) ?: "") >= current) {
              file.writeText(text)
              ensureLoaded()
              use(region, text)
              DriveLog.note("cameras ${region.code}: ${cameras.size} from ${dateOf(text)}")
            }
            r.header("ETag")?.let { tag -> prefs.edit { putString(key(KEY_ETAG, region), tag) } }
          }
          prefs.edit { putLong(key(KEY_CHECKED, region), now) }
        }
        .onFailure { Log.w(TAG, "camera refresh failed", it) }
  }

  private fun loadUserLimits(): Map<String, Int> =
      prefs.getString(KEY_USER, null).orEmpty().split(';').mapNotNull { part ->
        val (k, v) = part.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
        v.toIntOrNull()?.let { k to it }
      }.toMap()

  companion object {
    private const val TAG = "CameraBook"
    private const val KEY_CHECKED = "checked"
    private const val KEY_ETAG = "etag"
    private const val KEY_USER = "user_limits"
    private const val KEY_PASSED = "passed"
    private const val MAX_PASSED = 30
    private const val WEEK_MS = 7L * 24 * 3600 * 1000
    /** Grid cells per degree: about 1.1 km. */
    private const val CELLS = 100.0
    private const val KEY_SPAN = 1_000_000L

    private fun cell(lat: Double, lng: Double): Long = floor(lat * CELLS).toLong() * KEY_SPAN + floor(lng * CELLS).toLong()

    /** A camera's place as a stable key (about 1 m), for the driver's limits. */
    fun key(at: GeographicCoordinate): String = "%.5f,%.5f".format(java.util.Locale.US, at.lat, at.lng)

    /**
     * A likely limit from the road's type, where nothing is mapped: India's limits for cars
     * (MoRTH 2018) with the lower state figures most cameras sit under, as SpeedLimitBot measured.
     */
    fun likely(roadClass: Char): Int? =
        when (roadClass) {
          'm' -> 100
          't' -> 80
          'p' -> 60
          's', 'r' -> 50
          else -> null
        }

    internal fun limitOf(camera: Camera, driver: Int?): CameraLimit =
        when {
          driver != null -> CameraLimit(driver, false)
          camera.ownLimit > 0 -> CameraLimit(camera.ownLimit, false)
          camera.roadLimit > 0 -> CameraLimit(camera.roadLimit, false)
          camera.region?.guessesLimits == false -> CameraLimit.UNKNOWN
          else -> likely(camera.roadClass)?.let { CameraLimit(it, true) } ?: CameraLimit.UNKNOWN
        }

    /** The data's date from the file's first line ("# Overworld Maps cameras, 2026-12-16, ..."). */
    internal fun dateOf(text: String): String? = Regex("""^# Overworld Maps cameras, (\d{4}-\d{2}-\d{2})""").find(text)?.groupValues?.get(1)

    internal fun parse(text: String, region: CameraRegion = CameraRegion.INDIA): List<Camera> =
        text.lineSequence()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .mapNotNull { line ->
              val p = line.split(',')
              if (p.size < 6) return@mapNotNull null
              val lat = p[0].toDoubleOrNull() ?: return@mapNotNull null
              val lng = p[1].toDoubleOrNull() ?: return@mapNotNull null
              Camera(
                  GeographicCoordinate(lat, lng),
                  p[2].firstOrNull() ?: 'C',
                  p[3].toIntOrNull() ?: 0,
                  p[4].toIntOrNull() ?: 0,
                  p[5].firstOrNull() ?: 'u',
                  p.getOrNull(6)?.split(';')?.mapNotNull { it.toIntOrNull() }.orEmpty(),
                  region,
              )
            }
            .toList()
  }
}

/** Degrees between two bearings, 0 to 180. */
internal fun angle(a: Double, b: Double): Double = abs(((a - b) % 360 + 540) % 360 - 180)
