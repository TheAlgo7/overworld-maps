package com.thealgothrim.overworld.traffic

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleTrafficTest {
  private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b

  @Test
  fun readsGooglesColours() {
    assertEquals(0, GoogleTraffic.levelOf(argb(255, 22, 224, 152))) // green, moving
    assertEquals(1, GoogleTraffic.levelOf(argb(255, 255, 207, 67))) // amber
    assertEquals(2, GoogleTraffic.levelOf(argb(255, 242, 78, 66))) // red
    assertEquals(3, GoogleTraffic.levelOf(argb(255, 169, 39, 39))) // dark red
    assertEquals(-1, GoogleTraffic.levelOf(argb(128, 0, 0, 0))) // the dark edge round a line
    assertEquals(-1, GoogleTraffic.levelOf(0))
  }

  @Test
  fun nearestLineOnTheLeftWins() {
    // A 20 x 20 tile, heading east along y = 10: dark red 4 px to the left (north), red 8 px to the right.
    val w = 20
    val px = IntArray(w * w)
    for (x in 0 until w) {
      px[6 * w + x] = argb(255, 169, 39, 39)
      px[18 * w + x] = argb(255, 242, 78, 66)
    }
    assertEquals(3, GoogleTraffic.side(px, w, w, 10.0, 10.0, 0.0, -1.0, 12))
    assertEquals(2, GoogleTraffic.side(px, w, w, 10.0, 10.0, 0.0, 1.0, 12))
    assertEquals(0, GoogleTraffic.side(px, w, w, 10.0, 10.0, 0.0, 1.0, 5))
  }

  @Test
  fun aStrayPixelDoesNotBreakAJam() {
    assertArrayEquals(intArrayOf(3, 3, 3, 3, 3, 3), GoogleTraffic.smooth(intArrayOf(3, 3, 0, 3, 3, 3)))
    assertArrayEquals(intArrayOf(0, 0, 0, 0, 0), GoogleTraffic.smooth(intArrayOf(0, 0, 2, 0, 0)))
  }

  @Test
  fun trafficIsThinnerThanTheRoad() {
    assertTrue(GoogleTraffic.roadWidth("primary", 16.0) in 13.0..13.5)
    assertTrue(GoogleTraffic.roadWidth("primary", 17.0) > GoogleTraffic.roadWidth("primary", 16.0))
    assertTrue(GoogleTraffic.reach(16) in 20..32)
  }
}
