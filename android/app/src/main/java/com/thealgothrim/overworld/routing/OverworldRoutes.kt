package com.thealgothrim.overworld.routing

import com.thealgothrim.overworld.lang.Lang
import android.util.Log
import com.stadiamaps.ferrostar.core.CustomRouteProvider
import com.stadiamaps.ferrostar.core.InvalidStatusCodeException
import com.stadiamaps.ferrostar.core.NoResponseBodyException
import com.thealgothrim.overworld.DriveLog
import com.thealgothrim.overworld.location.RerouteHint
import com.thealgothrim.overworld.location.RerouteHints
import com.thealgothrim.overworld.traffic.RouteLine
import uniffi.ferrostar.CourseOverGround
import com.thealgothrim.overworld.traffic.RouteTraffic
import com.thealgothrim.overworld.traffic.TrafficEta
import com.thealgothrim.overworld.traffic.TrafficSpan
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import uniffi.ferrostar.GeographicCoordinate
import uniffi.ferrostar.Route
import uniffi.ferrostar.RouteAdapter
import uniffi.ferrostar.RouteRequest
import uniffi.ferrostar.UserLocation
import uniffi.ferrostar.Waypoint

/**
 * Where trips get their route: Google's own drive (it knows Delhi's traffic, closures and one-ways),
 * laid onto OpenStreetMap's roads by Valhalla's map matching so the turn-by-turn, lanes and speed
 * limits come out exactly as before. Valhalla's own route when Google can't help: a trip with
 * stops on the way, a very long one, Google refusing, or its road not matching OpenStreetMap's.
 * Ferrostar asks here for previews and reroutes alike. The same idea as Vela's (see GoogleMaps).
 *
 * Google is only ever given a point, never the way the car faces, so on a divided road it can
 * start the line on the other carriageway; then it's asked again from a little way along the road
 * the car is really on. And where its line takes a U-turn through a median gap OpenStreetMap maps
 * as a ramp further on (NH-48 at Ambience, every reroute of the 29 Oct drive), the match comes
 * back in pieces: each gap is bridged with Valhalla's own way across and matched again.
 */
/** Settings > Navigation's route options, read for each route asked. */
data class RouteOptions(
    val avoidTolls: Boolean = false,
    val avoidHighways: Boolean = false,
    val avoidFerries: Boolean = false,
    /** Of two routes about as quick, take the shorter one (less fuel), like Google's fuel-efficient routes. */
    val fuelSaver: Boolean = false,
    /** Walking pace for walking routes, km/h. */
    val walkKmh: Double = 5.1,
) {
  val avoid: GoogleMaps.Avoid
    get() = GoogleMaps.Avoid(highways = avoidHighways, tolls = avoidTolls, ferries = avoidFerries)
}

class OverworldRoutes(
    private val valhalla: RouteAdapter,
    private val http: OkHttpClient,
    val google: GoogleMaps,
    /** The Settings switch: Google may be asked. */
    private val googleOn: () -> Boolean,
    /** The route options in Settings, read afresh for each route. */
    private val options: () -> RouteOptions = { RouteOptions() },
) : CustomRouteProvider {
  /** Which engine made the last route, for the drive log and Settings. */
  @Volatile var lastSource: String = "none"
    private set

  /**
   * How the trip being driven is made: Ferrostar asks [getRoutes] for the trip and its reroutes
   * without saying, so the view model sets this when a trip starts. The car always drives as a car.
   */
  @Volatile var tripMode: TravelMode = TravelMode.CAR

  /**
   * Google's route for a reroute that Valhalla's answered first. The trip decides whether it still
   * fits (same destination, the car on it, a different road) before taking it.
   */
  @Volatile var onLateRoute: ((List<Route>) -> Unit)? = null

  /** [line] as a walk along it (see LineRoute), read the way Ferrostar reads a route; debug checks. */
  internal fun lineRoute(line: List<GeographicCoordinate>, seconds: Double): List<Route> = LineRoute.osrm(line, seconds)?.let { valhalla.parseResponse(it.toByteArray()) }.orEmpty()

  // Ferrostar asks here only on a trip: its reroutes, and a stop added or skipped.
  override suspend fun getRoutes(given: UserLocation, waypoints: List<Waypoint>): List<Route> = routesFor(tripMode, given, waypoints, reroute = true)

  /**
   * Routes in travel [mode]; a preview asks for each mode at once to show their times side by side.
   * On a [reroute] the car is already on the wrong road, so Google gets [REROUTE_GOOGLE_MS]: after
   * that, Valhalla's route goes out the moment it is in hand. Google's way takes two requests (its
   * directions, then laying them on OpenStreetMap), and Sameer found reroutes slow (3 Dec).
   */
  suspend fun routesFor(mode: TravelMode, given: UserLocation, waypoints: List<Waypoint>, reroute: Boolean = false): List<Route> {
    // A reroute because GPS put the car on the flyover beside the route (or the road under it):
    // start on that road, facing its way. From the raw fix a router could pick the road the route
    // already took, and the car would be sent straight back to it.
    val hint = if (mode.vehicle) RerouteHints.take(given.coordinates) else null
    val userLocation =
        hint?.let { given.copy(coordinates = it.at, courseOverGround = CourseOverGround(it.heading.toInt().coerceIn(0, 359).toUShort(), null)) } ?: given
    hint?.let { DriveLog.note("route: starting on the ${it.level.name.lowercase().replace("surface", "road")} the car is on, at ${DriveLog.at(it.at)}") }
    val opts = options()
    // Valhalla is asked at once, beside Google, not after it: Google may need its route for a
    // start, and when Google can't help the fallback is already in hand (a preview took 3 s when
    // they ran one after the other, 30 Oct). Left to finish on its own when Google wins.
    val own = background.async { valhallaRoute(mode, opts, userLocation, waypoints, hint) }
    // Why Google's route wasn't used, for the drive log: "Google unavailable" alone told nothing.
    var miss = "Google unavailable"
    if (waypoints.size == 1 && googleOn() && mode.google != null) {
      val viaGoogle =
          try {
            val ask = suspend { googleRoute(mode, opts, userLocation, waypoints.single(), { miss = it }) { own.await() } }
            if (reroute) googleInTime(own, { miss = it }, ask) else ask()
          } catch (e: CancellationException) {
            own.cancel()
            throw e
          } catch (e: Exception) {
            Log.w(TAG, "Google route failed", e)
            miss = "Google failed: ${e.javaClass.simpleName}${e.message?.let { m -> " ${m.take(60)}" } ?: ""}"
            null
          }
      if (viaGoogle != null) {
        own.cancel()
        lastSource = "Google"
        return viaGoogle
      }
    }
    lastSource = "Valhalla"
    DriveLog.note(
        "route: Valhalla ${mode.costing} (${when { !googleOn() -> "Google off"; mode.google == null -> "Google has no ${mode.name.lowercase()} routes"; waypoints.size > 1 -> "stops on the way"; else -> miss }})"
    )
    return own.await()
  }

  private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  /**
   * Google's route from [ask] if it comes within [REROUTE_GOOGLE_MS], or later if Valhalla's [own]
   * isn't ready either; null (and Valhalla's is used) when Valhalla answers first after that.
   */
  private suspend fun googleInTime(own: Deferred<List<Route>>, miss: (String) -> Unit, ask: suspend () -> List<Route>?): List<Route>? {
    val google = background.async { ask() }
    try {
      withTimeoutOrNull(REROUTE_GOOGLE_MS) { google.join() }
      if (google.isCompleted) return google.await()
      val googleFirst = select { google.onJoin { true }; own.onJoin { false } }
      if (googleFirst) return google.await()
      val ownOk = runCatching { own.await() }.getOrNull()?.isNotEmpty() == true
      if (!ownOk) return google.await()
      // Valhalla's route goes out now, but Google's still comes: on a highway its answer alone can
      // take longer than the wait, and every reroute then stayed on Valhalla's road (11 Dec).
      val late = onLateRoute
      if (late == null) {
        google.cancel()
      } else {
        background.launch {
          val routes = withTimeoutOrNull(LATE_GOOGLE_MS) { runCatching { google.await() }.getOrNull() }
          if (routes.isNullOrEmpty()) google.cancel() else late(routes)
        }
      }
      miss("Google slower than ${REROUTE_GOOGLE_MS / 1000.0} s on a reroute${if (late != null) "; its route follows when it comes" else ""}")
      return null
    } catch (e: CancellationException) {
      google.cancel()
      throw e
    }
  }

  /** [body] (a Valhalla request) set to travel [mode] with the route options. */
  private fun applyMode(body: JSONObject, mode: TravelMode, opts: RouteOptions) {
    body.put("costing", mode.costing)
    // The turns' words, on the card and in the voice. English is Valhalla's own default.
    if (Lang.tag != "en") body.put("language", Lang.region)
    val all = body.optJSONObject("costing_options") ?: JSONObject()
    val own = all.optJSONObject(mode.costing) ?: JSONObject()
    if (mode == TravelMode.WALK) {
      own.put("walking_speed", opts.walkKmh)
    } else {
      // 0 keeps off them unless there is no other way, the way Google's "avoid" behaves.
      if (opts.avoidTolls) own.put("use_tolls", 0.0)
      if (opts.avoidHighways) own.put("use_highways", 0.0)
    }
    if (opts.avoidFerries) own.put("use_ferry", 0.0)
    all.put(mode.costing, own)
    body.put("costing_options", all)
  }

  /**
   * Ferrostar's own request to Valhalla, as it would have sent it, in [mode] with the route
   * options, plus the way the car faces. With a [hint] that the car is on the ground beside the
   * route's flyover, flyovers and underpasses are kept out of the start, so it can't snap back up
   * onto the deck.
   */
  private suspend fun valhallaRoute(mode: TravelMode, opts: RouteOptions, userLocation: UserLocation, waypoints: List<Waypoint>, hint: RerouteHint? = null): List<Route> {
    val request = valhalla.generateRequest(userLocation, waypoints) as RouteRequest.HttpPost
    val body = JSONObject(String(request.body))
    applyMode(body, mode, opts)
    val start = body.optJSONArray("locations")?.optJSONObject(0)
    if (mode.vehicle) (hint?.heading ?: movingCourse(userLocation))?.let { course -> start?.put("heading", course.toInt())?.put("heading_tolerance", HEADING_TOLERANCE) }
    if (hint?.level == Level.SURFACE) start?.put("search_filter", JSONObject().put("exclude_bridge", true).put("exclude_tunnel", true))
    val (code, bytes) = post(request.url, request.headers, body.toString().toByteArray())
    if (code !in 200..299) throw InvalidStatusCodeException(code)
    return valhalla.parseResponse(bytes ?: throw NoResponseBodyException())
  }

  /**
   * Google's first route, or with the fuel saver on, the shortest of those within 5% (or two
   * minutes) of the quickest: about as fast, less road, less fuel.
   */
  private fun pick(routes: List<GoogleMaps.GoogleRoute>, opts: RouteOptions): GoogleMaps.GoogleRoute? {
    if (!opts.fuelSaver || routes.size < 2) return routes.firstOrNull()
    fun time(r: GoogleMaps.GoogleRoute) = r.trafficSeconds ?: r.typicalSeconds
    val quickest = routes.minOf(::time)
    val chosen = routes.filter { time(it) <= maxOf(quickest * 1.05, quickest + 120.0) }.minByOrNull { it.metres } ?: return routes.first()
    if (chosen !== routes.first()) DriveLog.note("route: fuel saver took Google's ${"%.1f".format(chosen.metres / 1000)} km route over ${"%.1f".format(routes.first().metres / 1000)} km")
    return chosen
  }

  private suspend fun googleRoute(
      mode: TravelMode,
      opts: RouteOptions,
      userLocation: UserLocation,
      destination: Waypoint,
      miss: (String) -> Unit,
      ownRoutes: suspend () -> List<Route>,
  ): List<Route>? {
    val googleMode = mode.google ?: return null
    var best = pick(google.directions(userLocation.coordinates, destination.coordinate, googleMode, opts.avoid), opts) ?: return null.also { miss("Google sent no route") }
    // The stretch before Google's line when it had to be asked from further along.
    var lead = emptyList<GeographicCoordinate>()
    val course = if (mode.vehicle) movingCourse(userLocation) else null
    if (course != null && startsAgainst(best.line, course)) {
      // Google put the car on the other side of the road. Valhalla, told the heading, knows which
      // side it's on: ask Google again from a point that far along Valhalla's way.
      val own = ownRoutes().firstOrNull()?.geometry ?: return null.also { miss("Google started against the car, no Valhalla route to ask again from") }
      lead = prefix(own, ((userLocation.speed?.value ?: 0.0) * LEAD_SECONDS).coerceIn(LEAD_MIN_METRES, LEAD_MAX_METRES))
      if (lead.size < 2) return null.also { miss("Google started against the car, too little road ahead to ask again") }
      val again = pick(google.directions(lead.last(), destination.coordinate, googleMode, opts.avoid), opts) ?: return null.also { miss("Google started against the car, then sent no route") }
      if (startsAgainst(again.line, bearing(lead[lead.lastIndex - 1], lead.last()))) {
        miss("Google started against the car twice")
        return null
      }
      DriveLog.note("route: Google started against the car; asked again ${RouteLine(lead).length.toInt()} m ahead")
      best = again
    }
    val metres = (if (lead.size < 2) 0.0 else RouteLine(lead).length) + best.metres
    if (metres > MAX_DRIVE_METRES) return null.also { miss("Google's ${(metres / 1000).toInt()} km route is too long to lay on the map") }
    // A walk OpenStreetMap can't follow (a lane it doesn't have): Google's own line, turns from its
    // bends (see LineRoute), not Valhalla's way round the block.
    val walked = best
    fun ownLine(why: String): List<Route>? {
      if (mode != TravelMode.WALK) return null
      val routes = LineRoute.osrm(walked.line, walked.typicalSeconds)?.let { runCatching { valhalla.parseResponse(it.toByteArray()) }.onFailure { e -> Log.w(TAG, "line route", e) }.getOrNull() }
      if (routes.isNullOrEmpty()) return null
      DriveLog.note("route: Google's walk line ($why), ${walked.metres.toInt()} m with ${routes.first().steps.size - 2} turns from its bends")
      return routes
    }
    // The same options Ferrostar sends Valhalla (instructions, lanes, speed limits), with Google's
    // line to follow instead of two ends to route between.
    val request = valhalla.generateRequest(userLocation, listOf(destination)) as? RouteRequest.HttpPost ?: return null.also { miss("no request to lay Google's line with") }
    val body = JSONObject(String(request.body))
    body.remove("locations")
    body.put("shape_match", "map_snap")
    // Matched in the same mode: a walk laid onto footpaths, a drive onto roads cars may use.
    applyMode(body, mode, opts)
    val traceUrl = request.url.substringBeforeLast("/route") + "/trace_route"
    // Pieces of a long drive are matched side by side, so each asks with its own copy of the body.
    val template = body.toString()
    suspend fun trace(shape: List<GeographicCoordinate>): JSONObject? {
      val ask = JSONObject(template)
      ask.put(
          "shape",
          JSONArray(
              shape.mapIndexed { i, p ->
                JSONObject().put("lat", p.lat).put("lon", p.lng).put("type", if (i == 0 || i == shape.lastIndex) "break" else "via")
              }
          ),
      )
      val (code, bytes) = post(traceUrl, request.headers, ask.toString().toByteArray())
      if (code !in 200..299 || bytes == null) {
        Log.w(TAG, "trace_route -> $code")
        return null
      }
      return JSONObject(String(bytes))
    }
    val full = if (lead.size < 2) best.line else lead.dropLast(1) + best.line
    if (mode.vehicle) {
      val laid = layDrive(full, metres, best.typicalSeconds / best.metres.coerceAtLeast(1.0), { trace(it) }, request.url, request.headers, mode.costing, miss) ?: return null
      return finish(laid, full.first(), destination, mode, lead, userLocation, best, miss, ownRoutes)
    }
    var shape = thinned(full)
    var answer = trace(shape) ?: return ownLine("no match") ?: null.also { miss("Google's line couldn't be laid on the map (no answer)") }
    val pieces = answer.optJSONArray("matchings")?.length() ?: 0
    if (pieces > 1) {
      // Matched in pieces: OpenStreetMap's way across a gap differs from Google's (a U-turn cut
      // mapped as a ramp further on). Bridge each gap with Valhalla's way and match once more.
      val bridged = bridged(shape, answer, request.url, request.headers, mode.costing)
      if (bridged == null) {
        ownLine("matched in $pieces pieces with no way across")?.let { return it }
        miss("Google's ${metres.toInt()} m matched in $pieces pieces with no way across")
        return null
      }
      shape = bridged
      answer = trace(shape) ?: return ownLine("no match") ?: null.also { miss("Google's bridged line couldn't be laid on the map") }
      DriveLog.note("route: Google's line matched in $pieces pieces, bridged to ${answer.optJSONArray("matchings")?.length() ?: 0}")
    }
    val matchings = answer.optJSONArray("matchings") ?: return null.also { miss("Google's line matched nothing") }
    val match = matchings.optJSONObject(0) ?: return null.also { miss("Google's line matched nothing") }
    val matched = match.optDouble("distance", Double.NaN)
    // Laid on a different road somewhere (OpenStreetMap missing Google's road): the turns would be wrong.
    if (matchings.length() > 1 || matched.isNaN() || abs(matched - metres) > metres * MATCH_SLACK + 150.0) {
      Log.w(TAG, "Google's ${metres.toInt()} m matched as ${matched.toInt()} m; not used")
      ownLine("matched as ${matched.toInt()} m")?.let { return it }
      miss("Google's ${metres.toInt()} m matched as ${matched.toInt()} m")
      return null
    }
    return finish(match, shape.first(), destination, mode, lead, userLocation, best, miss, ownRoutes)
  }

  /**
   * [match] (one OSRM route object) as Ferrostar's route, if it starts at the car; the drive log
   * says which road Google took.
   */
  private suspend fun finish(
      match: JSONObject,
      first: GeographicCoordinate,
      destination: Waypoint,
      mode: TravelMode,
      lead: List<GeographicCoordinate>,
      userLocation: UserLocation,
      best: GoogleMaps.GoogleRoute,
      miss: (String) -> Unit,
      ownRoutes: suspend () -> List<Route>,
  ): List<Route>? {
    // Valhalla answers a match in OSRM's map-matching form; Ferrostar reads OSRM's route form.
    fun waypoint(p: GeographicCoordinate) = JSONObject().put("location", JSONArray().put(p.lng).put(p.lat)).put("name", "")
    val asRoute =
        JSONObject()
            .put("code", "Ok")
            .put("routes", JSONArray().put(match))
            .put("waypoints", JSONArray().put(waypoint(first)).put(waypoint(destination.coordinate)))
    val routes = valhalla.parseResponse(asRoute.toString().toByteArray())
    // Google's line starts where Google put the car, which can be another road: near Chhatarpur
    // (29 Nov) a reroute began 104 m away, so the new route was "off" at once and fetched again
    // seconds later, three times. A route has to start at the car, or as near as Valhalla's does.
    if (mode.vehicle && lead.size < 2) {
      val start = routes.firstOrNull()?.geometry?.firstOrNull()
      val gap = start?.let { RouteLine(listOf(userLocation.coordinates, it)).length } ?: 0.0
      if (gap > maxOf(START_GAP_METRES, userLocation.horizontalAccuracy + 25.0)) {
        val ownStart = ownRoutes().firstOrNull()?.geometry?.firstOrNull()
        val ownGap = ownStart?.let { RouteLine(listOf(userLocation.coordinates, it)).length }
        if (ownGap == null || gap > ownGap + START_GAP_METRES) {
          miss("Google's route starts ${gap.toInt()} m from the car${ownGap?.let { " (Valhalla's ${it.toInt()} m)" } ?: ""}")
          return null
        }
      }
    }
    DriveLog.note(
        "route: Google via ${best.via ?: "?"}, ${"%.1f".format(best.metres / 1000)} km, " +
            "${DriveLog.minutes(best.trafficSeconds ?: best.typicalSeconds)} with traffic (usual ${DriveLog.minutes(best.typicalSeconds)})"
    )
    return routes.takeIf { it.isNotEmpty() }
  }

  /**
   * Google's drive [line] ([metres] long) laid onto OpenStreetMap: in pieces of [CHUNK_METRES] (the
   * public server matches 200 km at most), each matched with its U-turn gaps bridged as before, and
   * where OpenStreetMap still has no road under Google's (the NH3 tunnels at Mandi, mapped "under
   * construction"), Google's own line. Null when too much of it is Google's line or the result isn't
   * Google's length: then OpenStreetMap really doesn't have this road, and Valhalla's way is used.
   */
  private suspend fun layDrive(
      line: List<GeographicCoordinate>,
      metres: Double,
      secondsPerMetre: Double,
      trace: suspend (List<GeographicCoordinate>) -> JSONObject?,
      routeUrl: String,
      headers: Map<String, String>,
      costing: String,
      miss: (String) -> Unit,
  ): JSONObject? {
    val parts = split(line, CHUNK_METRES)
    val gate = Semaphore(TRACE_AT_ONCE)
    val laid =
        coroutineScope {
          parts.map { part ->
                async {
                  gate.withPermit {
                    var shape = thinned(part)
                    var answer = trace(shape) ?: return@withPermit null
                    if ((answer.optJSONArray("matchings")?.length() ?: 0) > 1) {
                      bridged(shape, answer, routeUrl, headers, costing)?.let { across -> trace(across)?.let { again -> shape = across; answer = again } }
                    }
                    pieces(shape, answer, secondsPerMetre)
                  }
                }
              }
              .awaitAll()
        }
    if (laid.any { it == null }) return null.also { miss("Google's ${(metres / 1000).toInt()} km line couldn't be laid on the map in ${parts.size} pieces") }
    val pieces = laid.filterNotNull().flatten()
    val own = RouteStitch.lineMetres(pieces)
    if (own > metres * MAX_LINE_SHARE) return null.also { miss("${own.toInt()} m of Google's ${metres.toInt()} m isn't on OpenStreetMap") }
    val stitched = RouteStitch.stitch(pieces)
    val matched = stitched.optDouble("distance", Double.NaN)
    if (matched.isNaN() || abs(matched - metres) > metres * MATCH_SLACK + 150.0 * parts.size) {
      return null.also { miss("Google's ${metres.toInt()} m laid as ${matched.toInt()} m in ${parts.size} pieces") }
    }
    if (parts.size > 1) DriveLog.note("route: Google's ${"%.1f".format(metres / 1000)} km laid in ${parts.size} pieces")
    if (own > 0) DriveLog.note("route: ${own.toInt()} m on Google's own line where OpenStreetMap has no road yet")
    return stitched
  }

  /**
   * Live traffic for [route] (the road still ahead) from Google: its time and jams for the same
   * trip, when one of its routes is the same length as ours (so the same road). Null otherwise.
   */
  suspend fun routeTraffic(route: List<GeographicCoordinate>): RouteTraffic? {
    if (route.size < 2 || !googleOn()) return null
    val line = RouteLine(route)
    val same =
        google.driving(route.first(), route.last()).minByOrNull { abs(it.metres - line.length) }?.takeIf {
          abs(it.metres - line.length) <= line.length * SAME_ROAD_SLACK + 100.0
        } ?: return null
    val travel = same.trafficSeconds ?: same.typicalSeconds
    // Google's metres along its line; ours is the same road give or take a few metres per km.
    val scale = line.length / same.metres
    val spans = same.jams.map { TrafficSpan(it.from * scale, (it.from + it.length) * scale, it.level.coerceIn(1, 3)) }
    return RouteTraffic(TrafficEta(travelSeconds = travel, delaySeconds = maxOf(travel - same.typicalSeconds, 0.0), noTrafficSeconds = same.typicalSeconds), spans)
  }

  /**
   * [shape] with each gap between [answer]'s matchings replaced by Valhalla's own route across it,
   * driven the way Google's line enters and leaves it. Null when a way across is missing or a long
   * way round (then OpenStreetMap really lacks Google's road, and its turns would be wrong).
   */
  private suspend fun bridged(shape: List<GeographicCoordinate>, answer: JSONObject, routeUrl: String, headers: Map<String, String>, costing: String = "auto"): List<GeographicCoordinate>? {
    val gaps = gaps(answer.optJSONArray("tracepoints") ?: return null)
    if (gaps.isEmpty() || gaps.size > MAX_BRIDGES) return null
    // Every gap asked at once.
    val crossings =
        coroutineScope {
          gaps.map { gap ->
                async {
                  val inHeading = bearing(shape[maxOf(gap.fromIndex - 1, 0)], shape[gap.fromIndex])
                  val outHeading = bearing(shape[gap.toIndex], shape[minOf(gap.toIndex + 1, shape.lastIndex)])
                  fun location(p: GeographicCoordinate, heading: Double) =
                      JSONObject().put("lat", p.lat).put("lon", p.lng).put("heading", heading.toInt()).put("heading_tolerance", HEADING_TOLERANCE)
                  val request = JSONObject().put("costing", costing).put("locations", JSONArray().put(location(gap.from, inHeading)).put(location(gap.to, outHeading)))
                  val (code, bytes) = post(routeUrl, headers, request.toString().toByteArray())
                  if (code !in 200..299 || bytes == null) return@async null
                  val leg = JSONObject(String(bytes)).optJSONObject("trip")?.optJSONArray("legs")?.optJSONObject(0) ?: return@async null
                  decodePolyline6(leg.optString("shape")).takeIf { it.size >= 2 }
                }
              }
              .awaitAll()
        }
    val out = shape.toMutableList()
    // From the end, so earlier indices stay put.
    for ((gap, across) in gaps.zip(crossings).reversed()) {
      if (across == null) return null
      val straight = com.thealgothrim.overworld.traffic.metres(gap.from, gap.to)
      if (RouteLine(across).length > maxOf(MAX_BRIDGE_METRES, straight * 8)) return null
      out.subList(gap.fromIndex, gap.toIndex + 1).clear()
      out.addAll(gap.fromIndex, listOf(gap.from) + across.drop(1).dropLast(1) + gap.to)
    }
    return out
  }

  private suspend fun post(url: String, headers: Map<String, String>, body: ByteArray): Pair<Int, ByteArray?> =
      withContext(Dispatchers.IO) {
        val request =
            Request.Builder()
                .url(url)
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .post(body.toRequestBody((headers["Content-Type"] ?: "application/json").toMediaType()))
                .build()
        http.newCall(request).execute().use { r -> r.code to r.body.bytes() }
      }

  companion object {
    private const val TAG = "OverworldRoutes"
    /** Google's time on a reroute before Valhalla's route, once in hand, goes out instead. */
    private const val REROUTE_GOOGLE_MS = 2_500L
    /** How long a reroute's Google route may still come after Valhalla's went out. */
    private const val LATE_GOOGLE_MS = 45_000L
    /** Longer than this, Google's drive isn't laid (Delhi to Kanyakumari is about 2,800 km). */
    private const val MAX_DRIVE_METRES = 3_000_000.0
    /** Pieces a long drive is matched in: the public server matches at most 200 km at a time. */
    private const val CHUNK_METRES = 120_000.0
    /** Pieces matched at once; the public server limits trace requests harder than routes. */
    private const val TRACE_AT_ONCE = 2
    /** A stretch with no OpenStreetMap road longer than this is a different road, not a missing one. */
    private const val MAX_LINE_GAP_METRES = 15_000.0
    /** At most this share of a drive may be Google's own line. */
    private const val MAX_LINE_SHARE = 0.1

    /**
     * A trace_route [answer] for [shape] as pieces in order: each matching, and Google's line across
     * each gap between them. Null when a gap is too long to be a stretch OpenStreetMap only lacks.
     */
    internal fun pieces(shape: List<GeographicCoordinate>, answer: JSONObject, secondsPerMetre: Double): List<RouteStitch.Piece>? {
      val matchings = answer.optJSONArray("matchings") ?: return null
      if (matchings.length() == 0) return null
      if (matchings.length() == 1) return listOf(RouteStitch.Piece.Matched(matchings.getJSONObject(0)))
      val gaps = gaps(answer.optJSONArray("tracepoints") ?: return null)
      if (gaps.size != matchings.length() - 1) return null
      val out = mutableListOf<RouteStitch.Piece>()
      for (i in 0 until matchings.length()) {
        out += RouteStitch.Piece.Matched(matchings.getJSONObject(i))
        val gap = gaps.getOrNull(i) ?: continue
        val across = listOf(gap.from) + shape.subList(gap.fromIndex + 1, gap.toIndex) + gap.to
        val length = RouteLine(across).length
        if (length > MAX_LINE_GAP_METRES) return null
        out += RouteStitch.Piece.Line(across, length * secondsPerMetre)
      }
      return out
    }

    /** [line] cut into pieces about [every] metres long that share their end points. */
    internal fun split(line: List<GeographicCoordinate>, every: Double): List<List<GeographicCoordinate>> {
      if (line.size < 2) return listOf(line)
      val total = RouteLine(line).length
      if (total <= every * 1.15) return listOf(line)
      val out = mutableListOf<List<GeographicCoordinate>>()
      var piece = mutableListOf(line.first())
      var run = 0.0
      var done = 0.0
      for (i in 1 until line.size) {
        val step = com.thealgothrim.overworld.traffic.metres(line[i - 1], line[i])
        run += step
        done += step
        piece += line[i]
        // The last piece isn't left a stub: what remains joins the one before.
        if (run >= every && total - done > every * 0.15) {
          out += piece
          piece = mutableListOf(line[i])
          run = 0.0
        }
      }
      out += piece
      return out
    }
    /** A vehicle route starting further than this from the car (and from Valhalla's start) isn't used. */
    private const val START_GAP_METRES = 40.0
    /** The matched route may differ from Google's length by this share (plus 150 m at the ends). */
    private const val MATCH_SLACK = 0.05
    /** Google's route counts as ours for traffic within this share of the length. */
    private const val SAME_ROAD_SLACK = 0.08

    /** [line] with a point every [SPACING_METRES] or so (Valhalla's limit on shape points), ends kept. */
    internal fun thinned(line: List<GeographicCoordinate>): List<GeographicCoordinate> {
      if (line.size <= 2) return line
      val spacing = maxOf(SPACING_METRES, RouteLine(line).length / MAX_SHAPE_POINTS)
      val out = mutableListOf(line.first())
      for (p in line.drop(1).dropLast(1)) if (com.thealgothrim.overworld.traffic.metres(out.last(), p) >= spacing) out += p
      out += line.last()
      return out
    }

    private const val SPACING_METRES = 25.0
    private const val MAX_SHAPE_POINTS = 2_000

    /** Gaps bridged at most per route; more pieces than that and Google's road isn't OpenStreetMap's. */
    private const val MAX_BRIDGES = 4
    /**
     * A way across a gap longer than this (or 8 times the gap) is a detour, not the same U-turn: the
     * Ambience ramp was 219 m; a 1.1 km loop near Chhatarpur only cost time before being refused.
     */
    private const val MAX_BRIDGE_METRES = 600.0
    /** Valhalla keeps to roads within this many degrees of a heading. */
    private const val HEADING_TOLERANCE = 45
    /** A course means something from about 11 km/h; slower, a phone's heading wanders. */
    private const val COURSE_MIN_MS = 3.0
    /** Google is asked again this far ahead of a car it started the wrong way: 12 s of driving, 150 to 400 m. */
    private const val LEAD_SECONDS = 12.0
    private const val LEAD_MIN_METRES = 150.0
    private const val LEAD_MAX_METRES = 400.0

    /** The car's course in degrees when it's moving fast enough for one to mean something. */
    internal fun movingCourse(at: UserLocation): Double? =
        at.courseOverGround?.degrees?.toDouble()?.takeIf { (at.speed?.value ?: 0.0) >= COURSE_MIN_MS }

    /** Degrees from north, [a] to [b]. */
    internal fun bearing(a: GeographicCoordinate, b: GeographicCoordinate): Double {
      val dx = (b.lng - a.lng) * cos(Math.toRadians(a.lat))
      val dy = b.lat - a.lat
      return (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
    }

    /** Whether [line]'s first 40 m or so heads more than 110° away from [course]: it starts behind the car. */
    internal fun startsAgainst(line: List<GeographicCoordinate>, course: Double): Boolean {
      if (line.size < 2) return false
      val first = line.first()
      val probe = line.drop(1).firstOrNull { com.thealgothrim.overworld.traffic.metres(first, it) >= 40.0 } ?: line.last()
      if (com.thealgothrim.overworld.traffic.metres(first, probe) < 10.0) return false
      val diff = abs(((bearing(first, probe) - course) % 360.0 + 540.0) % 360.0 - 180.0)
      return diff > 110.0
    }

    /** [line] up to [metres] along it, the last point cut where it ends. */
    internal fun prefix(line: List<GeographicCoordinate>, metres: Double): List<GeographicCoordinate> {
      if (line.size < 2) return line
      val out = mutableListOf(line.first())
      var left = metres
      for (i in 1 until line.size) {
        val step = com.thealgothrim.overworld.traffic.metres(line[i - 1], line[i])
        if (step >= left) {
          val t = if (step == 0.0) 0.0 else left / step
          out += GeographicCoordinate(line[i - 1].lat + (line[i].lat - line[i - 1].lat) * t, line[i - 1].lng + (line[i].lng - line[i - 1].lng) * t)
          return out
        }
        left -= step
        out += line[i]
      }
      return out
    }

    /** Where a match broke: shape points [fromIndex] and [toIndex], matched at [from] and [to]. */
    internal data class Gap(val fromIndex: Int, val toIndex: Int, val from: GeographicCoordinate, val to: GeographicCoordinate)

    /** The gaps in a trace_route answer's tracepoints: consecutive matched points in different matchings. */
    internal fun gaps(tracepoints: JSONArray): List<Gap> {
      fun at(o: JSONObject) = o.optJSONArray("location")?.let { GeographicCoordinate(it.optDouble(1), it.optDouble(0)) }
      val out = mutableListOf<Gap>()
      var prevIndex = -1
      var prev: JSONObject? = null
      for (i in 0 until tracepoints.length()) {
        val tp = tracepoints.optJSONObject(i) ?: continue
        val p = prev
        if (p != null && tp.optInt("matchings_index") != p.optInt("matchings_index")) {
          val from = at(p)
          val to = at(tp)
          if (from != null && to != null) out += Gap(prevIndex, i, from, to)
        }
        prev = tp
        prevIndex = i
      }
      return out
    }

    /** Valhalla's shapes: the polyline encoding at six decimal places. */
    internal fun decodePolyline6(encoded: String): List<GeographicCoordinate> {
      val out = mutableListOf<GeographicCoordinate>()
      var i = 0
      var lat = 0L
      var lng = 0L
      fun next(): Long {
        var shift = 0
        var result = 0L
        while (i < encoded.length) {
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
        out += GeographicCoordinate(lat / 1e6, lng / 1e6)
      }
      return out
    }
  }
}
