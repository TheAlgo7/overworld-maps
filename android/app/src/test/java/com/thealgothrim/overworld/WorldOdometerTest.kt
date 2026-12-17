package com.thealgothrim.overworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorldOdometerTest {
  @Test
  fun tiersUnlockAtFiftyTwoFiftyAndAThousandKilometres() {
    assertEquals(0, WorldOdometer.tiersUnlocked(49.9))
    assertEquals(1, WorldOdometer.tiersUnlocked(50.0))
    assertEquals(2, WorldOdometer.tiersUnlocked(400.0))
    assertEquals(3, WorldOdometer.tiersUnlocked(1_000.0))
    assertEquals(8.0, WorldOdometer.toNext(42.0)!!, 1e-9)
    assertNull(WorldOdometer.toNext(1_200.0))
    assertEquals(1, WorldOdometer.tiersUnlocked(120.0, WorldOdometer.ALL_TIERS))
  }

  @Test
  fun onlyRealDrivingCounts() {
    // 50 km/h for a second, sharp fix: counts.
    assertEquals(13.9, WorldOdometer.driven(13.9, 1.0, 13.9, 5.0), 1e-9)
    // Walking pace, a vague fix, a 30 s gap, and a 400 m jump in a second: none count.
    assertEquals(0.0, WorldOdometer.driven(1.2, 1.0, 1.2, 5.0), 0.0)
    assertEquals(0.0, WorldOdometer.driven(13.9, 1.0, 13.9, 60.0), 0.0)
    assertEquals(0.0, WorldOdometer.driven(500.0, 31.0, 16.0, 5.0), 0.0)
    assertEquals(0.0, WorldOdometer.driven(400.0, 1.0, null, 5.0), 0.0)
  }
}
