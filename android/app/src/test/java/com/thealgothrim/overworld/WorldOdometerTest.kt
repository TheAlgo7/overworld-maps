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

  @Test
  fun timelineDrivesFromBeforeTheOdometerCountOnceAndOnlyForAllWorlds() {
    // 320 km in the Timeline, 20 km of it already counted by the odometer since 0.7.2: 300 km more.
    assertEquals(300.0, WorldOdometer.earlierKm(320_000.0, 20.0), 1e-9)
    // The odometer already holds more than the Timeline (Timeline was off): nothing, never negative.
    assertEquals(0.0, WorldOdometer.earlierKm(5_000.0, 12.0), 0.0)

    val km = mapOf("gta5" to 10.0, WorldOdometer.EARLIER to 300.0)
    val cartographer = AppIcon.entries.first { it.world == null && it.tier == 1 }
    val gta5First = AppIcon.entries.first { it.world == "gta5" && it.tier == 1 }
    assertEquals(310.0, cartographer.driven(km), 1e-9)
    assertEquals(true, cartographer.unlocked(km))
    // A world's icons read only that world: the Timeline never said which world was on.
    assertEquals(10.0, gta5First.driven(km), 1e-9)
    assertEquals(false, gta5First.unlocked(km))
  }
}
