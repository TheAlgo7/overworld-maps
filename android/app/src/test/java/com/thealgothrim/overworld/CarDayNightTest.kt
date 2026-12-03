package com.thealgothrim.overworld

import com.thealgothrim.overworld.theme.MapTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The car screen's palette (MapTime.carVariant). Play's Android Auto review (4 Nov 2026, rule MR-1):
 * by default a map must be light when the car says day and dark when it says night.
 */
class CarDayNightTest {
  @Test
  fun autoFollowsTheHeadlights() {
    // Lights on: night at once, whatever the sun.
    assertEquals("night", MapTime.AUTO.carVariant(carDark = true, bySun = null))
    // Lights off: light, even with the sun down (the car's switch wins).
    assertNull(MapTime.AUTO.carVariant(carDark = false, bySun = "night"))
    assertNull(MapTime.AUTO.carVariant(carDark = false, bySun = null))
  }

  @Test
  fun noCarYetFollowsTheSun() {
    assertEquals("night", MapTime.AUTO.carVariant(carDark = null, bySun = "night"))
    assertNull(MapTime.AUTO.carVariant(carDark = null, bySun = null))
  }

  @Test
  fun aHeldTimeStaysHeldWhateverTheCarSays() {
    for (dark in listOf(true, false, null)) {
      assertNull(MapTime.DAY.carVariant(dark, "night"))
      assertEquals("night", MapTime.NIGHT.carVariant(dark, null))
    }
  }

  @Test
  fun thePhoneStillFollowsTheSun() {
    assertEquals("night", MapTime.AUTO.variant("night"))
    assertNull(MapTime.AUTO.variant(null))
  }
}
