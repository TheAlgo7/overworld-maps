package com.thealgothrim.overworld.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildingShadesTest {
  private fun square(id: Long, x: Double, y: Double, size: Double, height: Double = 5.0): BuildingShades.Footprint =
      BuildingShades.Footprint(id, listOf(doubleArrayOf(x, y, x + size, y, x + size, y + size, x, y + size, x, y)), height = height)

  @Test
  fun theShadeComesFromTheHeightSoEveryTileAgrees() {
    // The tiles merge buildings of one height into one feature and pick its id per tile: the same
    // building came as 10 (dark by the old id rule) in one tile and 55 (light) in the next.
    assertEquals(BuildingShades.darkFor(square(10, 0.0, 0.0, 1.0, height = 20.0)), BuildingShades.darkFor(square(55, 0.0, 0.0, 1.0, height = 20.0)))
    assertFalse("an untagged house (5 m) is light", BuildingShades.darkFor(5.0, 0.0))
    assertTrue(BuildingShades.darkFor(30.0, 0.0))
    assertFalse(BuildingShades.darkFor(20.0, 0.0))
    assertTrue("a base height changes the pick", BuildingShades.darkFor(20.0, 0.0) != BuildingShades.darkFor(20.0, 3.0) || BuildingShades.darkFor(20.0, 0.0) != BuildingShades.darkFor(20.0, 6.0))
  }

  @Test
  fun twoShapesMappedOverEachOtherShareOneShade() {
    // 10 alone is dark (30 m), 55 alone light (20 m): drawn over each other they fought, striped dark and light.
    val found = BuildingShades.group(listOf(square(10, 0.0, 0.0, 1.0, height = 30.0), square(55, 0.0, 0.0, 1.0, height = 20.0)))
    assertEquals(true, found[55]?.dark)
    // The lower id is the root and keeps its own shade.
    assertEquals(true, found[10]?.dark ?: BuildingShades.darkFor(30.0, 0.0))
    assertEquals(false, found[55]?.own)
  }

  @Test
  fun aBoxMapsToTheZoom14TilesItCovers() {
    // Downtown Miami is tile 4542/6977 at zoom 14; a box 1 km across stays in it, one 5 km wide spans three.
    val small = org.maplibre.spatialk.geojson.BoundingBox(-80.195, 25.770, -80.192, 25.775)
    assertEquals(listOf(4542, 4542, 6977, 6977), BuildingShades.tiles(small))
    val wide = org.maplibre.spatialk.geojson.BoundingBox(-80.215, 25.770, -80.165, 25.775)
    assertEquals(3, BuildingShades.tiles(wide).let { it[1] - it[0] + 1 })
  }

  @Test
  fun aTowersPartsTakeTheirOutlinesShade() {
    val found = BuildingShades.group(listOf(square(10, 0.0, 0.0, 4.0, height = 30.0), square(55, 1.0, 1.0, 1.0, height = 20.0), square(66, 2.0, 2.0, 1.0, height = 50.0)))
    assertEquals(true, found[55]?.dark)
    assertEquals(true, found[66]?.dark)
    // A building on its own keeps the style's pick.
    assertEquals(null, BuildingShades.group(listOf(square(55, 0.0, 0.0, 1.0), square(66, 5.0, 5.0, 1.0)))[55])
  }

  private fun box(id: Long, w: Double, s: Double, e: Double, n: Double, base: Double = 0.0, height: Double = 40.0) =
      BuildingShades.Footprint(id, listOf(doubleArrayOf(w, s, e, s, e, n, w, n, w, s)), base, height)

  @Test
  fun aTowerAcrossTwoPodiumsTakesOneShadeWithBoth() {
    // Two podiums side by side (10 dark and the bigger, 55 light) and a tower (66, light) standing across both.
    // Its middle is in 10, so the outline rule alone left 55 light against the tower's dark walls.
    val found = BuildingShades.group(listOf(box(10, 0.0, 0.0, 0.004, 0.005, height = 30.0), box(55, 0.004, 0.0, 0.008, 0.004, height = 20.0), box(66, 0.0025, 0.001, 0.005, 0.002, height = 50.0)))
    assertEquals(true, found[66]?.dark)
    assertEquals(true, found[55]?.dark)
  }

  @Test
  fun neighboursThatOnlyTouchKeepTheirOwnShades() {
    val found = BuildingShades.group(listOf(box(10, 0.0, 0.0, 0.001, 0.001), box(55, 0.001, 0.0, 0.002, 0.001)))
    assertEquals(null, found[10])
    assertEquals(null, found[55])
  }

  @Test
  fun piecesThatDontStandTogetherArentJoined() {
    // Overlapping on the ground plan, but one stands on top of the other: no wall in common.
    val found = BuildingShades.group(listOf(box(10, 0.0, 0.0, 0.002, 0.002, height = 20.0), box(55, 0.0015, 0.0, 0.0035, 0.002, base = 30.0, height = 50.0)))
    assertEquals(null, found[55])
  }
}
