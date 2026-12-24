package com.thealgothrim.overworld.traffic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lines from the real Delhi file the camera job built on 16 Dec 2026 (fetch_cameras.py). */
class CameraBookTest {
  private val file =
      """
      # Overworld Maps cameras, 2026-12-16, 4 cameras (S 1, T 1, C 2)
      # Data (c) OpenStreetMap contributors, ODbL 1.0, https://www.openstreetmap.org/copyright
      # lat,lon,kind,limit,road_limit,class,axes
      28.464641,77.09499,C,0,50,s,171;350
      28.527566,77.169986,S,0,50,s,195;18
      28.540466,77.28157,T,0,0,u,329;149;291;111
      28.6,77.2,T,0,0,t,
      not,a,camera
      """.trimIndent()

  @Test
  fun readsTheFileAndItsDate() {
    val cameras = CameraBook.parse(file)
    assertEquals(4, cameras.size)
    assertEquals("2026-12-16", CameraBook.dateOf(file))
    val speed = cameras[1]
    assertEquals('S', speed.kind)
    assertEquals(50, speed.roadLimit)
    assertEquals(listOf(195, 18), speed.axes)
    assertTrue(cameras[3].axes.isEmpty())
  }

  @Test
  fun plainCctvShowsButNeverAlerts() {
    val (cctv, speed, traffic) = CameraBook.parse(file)
    assertFalse(cctv.alerts)
    assertTrue(speed.alerts)
    assertTrue(traffic.alerts)
  }

  @Test
  fun theDriversLimitBeatsTheMapsAndAGuessIsMarked() {
    val (_, speed, traffic) = CameraBook.parse(file)
    val trunk = CameraBook.parse(file)[3]
    assertEquals(CameraLimit(50, false), CameraBook.limitOf(speed, null))
    assertEquals(CameraLimit(40, false), CameraBook.limitOf(speed, 40))
    assertEquals(CameraLimit(80, true), CameraBook.limitOf(trunk, null))
    assertEquals(CameraLimit.UNKNOWN, CameraBook.limitOf(traffic, null))
    assertNull(CameraBook.likely('u'))
  }

  @Test
  fun aCameraOnlyWatchesItsOwnRoadAndWay() {
    val speed = CameraBook.parse(file)[1] // axes 195 and 18: a two-way road running about south-north
    assertTrue(speed.watches(200.0))
    assertTrue(speed.watches(10.0))
    assertFalse(speed.watches(105.0)) // the cross street
    assertTrue(CameraBook.parse(file)[3].watches(105.0)) // no road known: always counts
    assertEquals(10.0, angle(355.0, 5.0), 1e-9)
  }

  @Test
  fun theShippedIndiaFileReadsInFull() {
    val text = java.io.File("src/main/assets/cameras/in.csv").readText()
    val cameras = CameraBook.parse(text)
    val promised = Regex("""(\d+) cameras""").find(text)!!.groupValues[1].toInt()
    assertEquals(promised, cameras.size)
    assertTrue(cameras.size > 6_000)
    assertTrue(CameraBook.dateOf(text) != null)
  }

  @Test
  fun theShippedItalyFileReadsInFull() {
    val text = java.io.File("src/main/assets/cameras/it.csv").readText()
    val cameras = CameraBook.parse(text, CameraRegion.ITALY)
    val promised = Regex("""(\d+) cameras""").find(text)!!.groupValues[1].toInt()
    assertEquals(promised, cameras.size)
    assertTrue(cameras.size > 4_500)
    assertTrue("only cameras worth an alert", cameras.all { it.alerts })
    // Two on the Milan streets where the app stayed quiet on 24 Dec.
    for (at in listOf(place(45.519244, 9.140291), place(45.522086, 9.156376))) {
      val camera = cameras.single { metres(it.at, at) < 5.0 }
      assertEquals(CameraLimit(50, false), CameraBook.limitOf(camera, null))
    }
  }

  @Test
  fun indiasGuessedLimitsStayInIndia() {
    val line = "45.0,9.0,S,0,0,p,"
    assertEquals(CameraLimit(60, true), CameraBook.limitOf(CameraBook.parse(line, CameraRegion.INDIA).single(), null))
    assertEquals(CameraLimit.UNKNOWN, CameraBook.limitOf(CameraBook.parse(line, CameraRegion.ITALY).single(), null))
  }

  @Test
  fun eachListAnswersOnlyForItsOwnCountry() {
    val italy = listOf(45.46 to 9.19, 41.9 to 12.5, 43.79 to 7.60, 45.65 to 13.78, 46.5 to 11.35, 43.94 to 12.45, 35.5 to 12.6, 39.22 to 9.12, 38.12 to 13.36, 40.35 to 18.17)
    val abroad = listOf(46.01 to 8.96, 45.83 to 9.03, 43.70 to 7.27, 45.955 to 13.65, 47.27 to 11.39, 42.7 to 9.45, 35.9 to 14.5, 48.14 to 11.58)
    for ((lat, lng) in italy) assertTrue("$lat,$lng", CameraRegion.ITALY.contains(place(lat, lng)))
    for ((lat, lng) in abroad) assertFalse("$lat,$lng", CameraRegion.ITALY.contains(place(lat, lng)))
    assertTrue(CameraRegion.INDIA.contains(place(28.6, 77.2)))
    assertFalse(CameraRegion.INDIA.contains(place(45.46, 9.19)))
  }

  private fun place(lat: Double, lng: Double) = uniffi.ferrostar.GeographicCoordinate(lat, lng)
}
