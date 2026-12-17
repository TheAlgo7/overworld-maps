package com.thealgothrim.overworld.routing

import com.thealgothrim.overworld.traffic.RouteLine
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.ferrostar.GeographicCoordinate

/**
 * Real answers from valhalla1.openstreetmap.de (16 Dec 2026) for Google's Delhi to Manali drive:
 * the last 20 km into Manali in two pieces (the 13 Dec trip, whose 21.3 km matched as 11 km), and
 * NH3 at Mandi, where OpenStreetMap still maps the new tunnels as under construction.
 */
class RouteStitchTest {
  private fun fixture(name: String): Pair<List<GeographicCoordinate>, JSONObject> {
    val text = javaClass.classLoader!!.getResource("stitch/$name.json")!!.readText()
    val o = JSONObject(text)
    val shape = o.getJSONArray("shape").let { a -> (0 until a.length()).map { val p = a.getJSONArray(it); GeographicCoordinate(p.getDouble(0), p.getDouble(1)) } }
    return shape to o.getJSONObject("answer")
  }

  private fun steps(route: JSONObject): List<JSONObject> = route.getJSONArray("legs").getJSONObject(0).getJSONArray("steps").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

  private fun types(route: JSONObject) = steps(route).map { it.getJSONObject("maneuver").getString("type") }

  /** Every step's intersections point inside the route's geometry, in order. */
  private fun assertIndicesHold(route: JSONObject) {
    val points = OverworldRoutes.decodePolyline6(route.getString("geometry")).size
    var last = -1
    for (s in steps(route)) {
      val crossings = s.optJSONArray("intersections") ?: JSONArray()
      for (i in 0 until crossings.length()) {
        val g = crossings.getJSONObject(i).optInt("geometry_index", -1)
        if (g < 0) continue
        assertTrue("geometry_index $g of $points", g < points)
        assertTrue("geometry_index $g after $last", g >= last)
        last = g
      }
    }
  }

  @Test
  fun twoPiecesIntoManaliAreOneDrive() {
    val (shapeA, a) = fixture("near_a")
    val (shapeB, b) = fixture("near_b")
    val pieces = OverworldRoutes.pieces(shapeA, a, 0.1)!! + OverworldRoutes.pieces(shapeB, b, 0.1)!!
    val route = RouteStitch.stitch(pieces)
    val t = types(route)
    assertEquals("depart", t.first())
    assertEquals("arrive", t.last())
    assertEquals("one arrival, at the end", 1, t.count { it == "arrive" })
    assertEquals("one departure, at the start", 1, t.count { it == "depart" })
    // Google's line is 20.6 km; the two tiny gaps (36 m, 30 m) are its own line.
    assertEquals(20_570.0, route.getDouble("distance"), 400.0)
    assertEquals(route.getDouble("distance"), RouteLine(OverworldRoutes.decodePolyline6(route.getString("geometry"))).length, 300.0)
    assertTrue(RouteStitch.lineMetres(pieces) < 100.0)
    assertIndicesHold(route)
  }

  @Test
  fun theSeamKeepsTheNextPiecesInstructions() {
    val (shapeA, a) = fixture("near_a")
    val (shapeB, b) = fixture("near_b")
    val route = RouteStitch.stitch(OverworldRoutes.pieces(shapeA, a, 0.1)!! + OverworldRoutes.pieces(shapeB, b, 0.1)!!)
    // No card or prompt says "arrived" before the end.
    for (s in steps(route).dropLast(2)) {
      val banners = s.optJSONArray("bannerInstructions") ?: JSONArray()
      for (i in 0 until banners.length()) assertTrue(banners.getJSONObject(i).getJSONObject("primary").optString("type") != "arrive")
      val voice = s.optJSONArray("voiceInstructions") ?: JSONArray()
      for (i in 0 until voice.length()) assertTrue(!voice.getJSONObject(i).getString("announcement").contains("arrive"))
    }
    // Each step's first card reaches back the whole step.
    for (s in steps(route).dropLast(1)) {
      val banners = s.optJSONArray("bannerInstructions") ?: continue
      if (banners.length() == 0) continue
      val far = (0 until banners.length()).maxOf { banners.getJSONObject(it).getDouble("distanceAlongGeometry") }
      assertTrue(far >= s.getDouble("distance") - 1.0)
    }
  }

  @Test
  fun theMandiTunnelsFollowGooglesLine() {
    val (shape, answer) = fixture("mandi_tunnels")
    val pieces = OverworldRoutes.pieces(shape, answer, 0.1)
    assertNotNull("the tunnels are a gap OpenStreetMap lacks, not a different road", pieces)
    val own = RouteStitch.lineMetres(pieces!!)
    assertEquals(4_100.0, own, 300.0)
    val route = RouteStitch.stitch(pieces)
    assertEquals(RouteLine(shape).length, route.getDouble("distance"), 500.0)
    assertEquals(1, types(route).count { it == "arrive" })
    assertIndicesHold(route)
  }

  @Test
  fun longLinesSplitIntoEvenPiecesThatMeet() {
    // 407 km due north, a point every 100 m.
    val line = (0..4070).map { GeographicCoordinate(29.0 + it * 100.0 / 111_320.0, 77.0) }
    val parts = OverworldRoutes.split(line, 120_000.0)
    assertEquals(4, parts.size)
    for ((x, y) in parts.zipWithNext()) assertEquals(x.last(), y.first())
    assertEquals(RouteLine(line).length, parts.sumOf { RouteLine(it).length }, 1.0)
    // A city drive is one piece.
    assertEquals(1, OverworldRoutes.split(line.take(200), 120_000.0).size)
    // 130 km isn't cut into 120 and 10.
    assertEquals(1, OverworldRoutes.split(line.take(1301), 120_000.0).size)
  }
}
