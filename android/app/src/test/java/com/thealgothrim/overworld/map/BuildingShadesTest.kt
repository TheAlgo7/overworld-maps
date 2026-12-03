package com.thealgothrim.overworld.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildingShadesTest {
  private fun square(id: Long, x: Double, y: Double, size: Double): BuildingShades.Footprint =
      BuildingShades.Footprint(id, listOf(doubleArrayOf(x, y, x + size, y, x + size, y + size, x, y + size, x, y)))

  @Test
  fun twoShapesMappedOverEachOtherShareOneShade() {
    // 10 alone is dark, 55 alone is light: drawn at one height they fought, striped dark and light.
    assertTrue(BuildingShades.darkById(10))
    assertFalse(BuildingShades.darkById(55))
    val found = BuildingShades.group(listOf(square(10, 0.0, 0.0, 1.0), square(55, 0.0, 0.0, 1.0)))
    assertEquals(true, found[55]?.dark)
    // The lower id is the root and keeps its own shade.
    assertEquals(null, found[10])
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
    val found = BuildingShades.group(listOf(square(10, 0.0, 0.0, 4.0), square(55, 1.0, 1.0, 1.0), square(66, 2.0, 2.0, 1.0)))
    assertEquals(true, found[55]?.dark)
    assertEquals(true, found[66]?.dark)
    // A building on its own keeps the style's pick.
    assertEquals(null, BuildingShades.group(listOf(square(55, 0.0, 0.0, 1.0), square(66, 5.0, 5.0, 1.0)))[55])
  }
}
