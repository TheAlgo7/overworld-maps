package com.thealgothrim.overworld.routing

import com.thealgothrim.overworld.traffic.encodePolyline6
import com.thealgothrim.overworld.traffic.metres
import org.json.JSONArray
import org.json.JSONObject
import uniffi.ferrostar.GeographicCoordinate

/**
 * One drive made of several OSRM routes laid end to end: Google's line matched onto OpenStreetMap
 * piece by piece. The public Valhalla matches at most 200 km in one go, so Delhi to Manali (407 km,
 * 11 Dec) was never matched at all and the whole trip ran on Valhalla's own way. And where
 * OpenStreetMap lacks Google's road (the NH3 tunnels at Mandi are still "under construction" there),
 * that stretch is Google's own line, so the drive keeps to the road Google knows is open.
 *
 * Each seam is one step, not an arrival and a fresh start: the last step of a piece runs on through
 * the next piece's first step, keeps its own manoeuvre, and takes the next piece's instructions
 * (which count back from the step's end, so they stay true).
 */
internal object RouteStitch {
  /** A piece of the drive: a matched OSRM route ([route]), or Google's own line where nothing matched. */
  sealed interface Piece {
    data class Matched(val route: JSONObject) : Piece

    data class Line(val points: List<GeographicCoordinate>, val seconds: Double) : Piece
  }

  /** [pieces] as one OSRM route object (what trace_route's `matchings[i]` and route's `routes[i]` are). */
  fun stitch(pieces: List<Piece>): JSONObject {
    require(pieces.isNotEmpty())
    val routes = pieces.map { if (it is Piece.Matched) it.route else line(it as Piece.Line) }
    var out = copy(routes.first())
    for (next in routes.drop(1)) out = join(out, next)
    return out
  }

  /** Metres of [pieces] that are Google's own line, not OpenStreetMap's roads. */
  fun lineMetres(pieces: List<Piece>): Double = pieces.filterIsInstance<Piece.Line>().sumOf { length(it.points) }

  private fun join(a: JSONObject, b: JSONObject): JSONObject {
    val aPoints = OverworldRoutes.decodePolyline6(a.getString("geometry"))
    val bPoints = OverworldRoutes.decodePolyline6(b.getString("geometry"))
    // Both pieces snapped the same shape point; usually to the same spot.
    val same = aPoints.isNotEmpty() && bPoints.isNotEmpty() && metres(aPoints.last(), bPoints.first()) < 1.0
    val offset = aPoints.size - (if (same) 1 else 0)
    val points = aPoints + (if (same) bPoints.drop(1) else bPoints)

    val aLeg = a.getJSONArray("legs").getJSONObject(0)
    val bLeg = b.getJSONArray("legs").getJSONObject(0)
    val adminOffset = aLeg.optJSONArray("admins")?.length() ?: 0
    val aSteps = aLeg.getJSONArray("steps").toList().toMutableList()
    val bSteps = bLeg.getJSONArray("steps").toList().map { shifted(it, offset, adminOffset) }.toMutableList()
    // A ends on its zero-length arrive; B starts with a depart. Neither is real.
    if (aSteps.size > 1 && aSteps.last().optJSONObject("maneuver")?.optString("type") == "arrive") aSteps.removeAt(aSteps.lastIndex)
    val depart = bSteps.removeAt(0)
    aSteps[aSteps.lastIndex] = merged(aSteps.last(), depart)

    val leg =
        JSONObject()
            .put("steps", JSONArray(aSteps + bSteps))
            .put("distance", aLeg.optDouble("distance", 0.0) + bLeg.optDouble("distance", 0.0))
            .put("duration", aLeg.optDouble("duration", 0.0) + bLeg.optDouble("duration", 0.0))
            .put("weight", aLeg.optDouble("weight", 0.0) + bLeg.optDouble("weight", 0.0))
            .put("summary", listOf(aLeg.optString("summary"), bLeg.optString("summary")).filter { it.isNotBlank() }.distinct().joinToString(", "))
            .put("via_waypoints", JSONArray())
    val admins = JSONArray()
    aLeg.optJSONArray("admins")?.let { for (i in 0 until it.length()) admins.put(it.get(i)) }
    bLeg.optJSONArray("admins")?.let { for (i in 0 until it.length()) admins.put(it.get(i)) }
    if (admins.length() > 0) leg.put("admins", admins)
    annotation(aLeg.optJSONObject("annotation"), bLeg.optJSONObject("annotation"), extra = if (same) 0 else 1)?.let { leg.put("annotation", it) }

    val out = copy(a)
    out.put("geometry", encodePolyline6(points))
    for (k in listOf("distance", "duration", "weight")) out.put(k, a.optDouble(k, 0.0) + b.optDouble(k, 0.0))
    out.put("legs", JSONArray().put(leg))
    return out
  }

  /** [a] driven on through [b] (the next piece's depart): one step, [a]'s manoeuvre, [b]'s instructions. */
  private fun merged(a: JSONObject, b: JSONObject): JSONObject {
    val points = OverworldRoutes.decodePolyline6(a.getString("geometry"))
    val more = OverworldRoutes.decodePolyline6(b.getString("geometry"))
    val joined = if (points.isNotEmpty() && more.isNotEmpty() && metres(points.last(), more.first()) < 1.0) points + more.drop(1) else points + more
    val out = copy(a)
    val distance = a.optDouble("distance", 0.0) + b.optDouble("distance", 0.0)
    out.put("geometry", encodePolyline6(joined))
    out.put("distance", distance)
    out.put("duration", a.optDouble("duration", 0.0) + b.optDouble("duration", 0.0))
    out.put("weight", a.optDouble("weight", 0.0) + b.optDouble("weight", 0.0))
    val crossings = JSONArray()
    a.optJSONArray("intersections")?.let { for (i in 0 until it.length()) crossings.put(it.get(i)) }
    b.optJSONArray("intersections")?.let { for (i in 0 until it.length()) crossings.put(it.get(i)) }
    out.put("intersections", crossings)
    // Instructions count back from the step's end, which is still [b]'s end. The first card is
    // shown from the step's start, so it reaches back the whole merged length.
    val banners = JSONArray(b.optJSONArray("bannerInstructions")?.toString() ?: "[]")
    if (banners.length() > 0) {
      var far = 0
      for (i in 1 until banners.length()) if (banners.getJSONObject(i).optDouble("distanceAlongGeometry") > banners.getJSONObject(far).optDouble("distanceAlongGeometry")) far = i
      banners.getJSONObject(far).put("distanceAlongGeometry", distance)
    }
    out.put("bannerInstructions", banners)
    out.put("voiceInstructions", JSONArray(b.optJSONArray("voiceInstructions")?.toString() ?: "[]"))
    return out
  }

  /** [step] from a piece whose points now start [offset] into the drive, and whose admins start at [adminOffset]. */
  private fun shifted(step: JSONObject, offset: Int, adminOffset: Int): JSONObject {
    val out = copy(step)
    val crossings = out.optJSONArray("intersections") ?: return out
    for (i in 0 until crossings.length()) {
      val c = crossings.optJSONObject(i) ?: continue
      if (c.has("geometry_index")) c.put("geometry_index", c.getInt("geometry_index") + offset)
      if (c.has("admin_index")) c.put("admin_index", c.getInt("admin_index") + adminOffset)
    }
    return out
  }

  /**
   * The legs' per-segment annotations end to end. [extra] segments join two pieces that didn't meet
   * exactly; they repeat the first piece's last value. Keys only one side has are dropped.
   */
  private fun annotation(a: JSONObject?, b: JSONObject?, extra: Int): JSONObject? {
    if (a == null || b == null) return null
    val out = JSONObject()
    for (key in a.keys()) {
      val x = a.optJSONArray(key) ?: continue
      val y = b.optJSONArray(key) ?: continue
      val all = JSONArray()
      for (i in 0 until x.length()) all.put(x.get(i))
      if (x.length() > 0) repeat(extra) { all.put(x.get(x.length() - 1)) }
      for (i in 0 until y.length()) all.put(y.get(i))
      out.put(key, all)
    }
    return out
  }

  /** Google's own [Piece.Line] as a one-step OSRM route: keep on along it. */
  private fun line(piece: Piece.Line): JSONObject {
    val points = piece.points
    val d = length(points)
    val at = { p: GeographicCoordinate -> JSONArray().put(p.lng).put(p.lat) }
    val heading = if (points.size >= 2) OverworldRoutes.bearing(points.first(), points[1]).toInt() else 0
    val geometry = encodePolyline6(points)
    fun step(type: String, part: List<GeographicCoordinate>, distance: Double, seconds: Double) =
        JSONObject()
            .put("geometry", encodePolyline6(part))
            .put("distance", distance)
            .put("duration", seconds)
            .put("weight", seconds)
            .put("name", "")
            .put("mode", "driving")
            .put("driving_side", "left")
            .put("maneuver", JSONObject().put("type", type).put("location", at(part.first())).put("bearing_before", heading).put("bearing_after", heading).put("instruction", ""))
            .put("intersections", JSONArray().put(JSONObject().put("location", at(part.first())).put("bearings", JSONArray().put(heading)).put("entry", JSONArray().put(true)).put("out", 0).put("geometry_index", 0)))
            .put("bannerInstructions", JSONArray())
            .put("voiceInstructions", JSONArray())
    val leg =
        JSONObject()
            .put("steps", JSONArray().put(step("depart", points, d, piece.seconds)).put(step("arrive", listOf(points.last(), points.last()), 0.0, 0.0)))
            .put("distance", d)
            .put("duration", piece.seconds)
            .put("weight", piece.seconds)
            .put("summary", "")
            .put("via_waypoints", JSONArray())
    return JSONObject().put("geometry", geometry).put("distance", d).put("duration", piece.seconds).put("weight", piece.seconds).put("weight_name", "auto").put("legs", JSONArray().put(leg))
  }

  private fun length(p: List<GeographicCoordinate>) = p.zipWithNext().sumOf { (a, b) -> metres(a, b) }

  private fun copy(o: JSONObject) = JSONObject(o.toString())

  private fun JSONArray.toList(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
}
