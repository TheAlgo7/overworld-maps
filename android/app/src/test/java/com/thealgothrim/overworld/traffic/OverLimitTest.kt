package com.thealgothrim.overworld.traffic

import org.junit.Assert.assertEquals
import org.junit.Test

class OverLimitTest {
  /** Feeds one speed a second against a limit and returns the seconds it sounded at. */
  private fun sounds(vararg drive: Pair<Int, Int?>): List<Int> {
    val over = OverLimit()
    return drive.toList().mapIndexedNotNull { s, (kmh, limit) ->
      s.takeIf { over.update(limit != null && kmh >= limit + 5, limit != null && kmh <= limit, limit, s * 1_000L) }
    }
  }

  private fun hold(kmh: Int, limit: Int?, seconds: Int) = Array(seconds) { kmh to limit }

  @Test
  fun soundsOnceWhileOver() = assertEquals(listOf(12), sounds(*hold(48, 50, 10), *hold(70, 50, 120)))

  @Test
  fun aJumpySpeedOrAFewOverStaysQuiet() = assertEquals(emptyList<Int>(), sounds(*hold(50, 50, 5), 58 to 50, *hold(54, 50, 60)))

  @Test
  fun hoveringAtTheMarginSoundsOnce() = assertEquals(listOf(2), sounds(*hold(56, 50, 20), *hold(53, 50, 20), *hold(56, 50, 20)))

  @Test
  fun soundsAgainAfterSlowingDown() = assertEquals(listOf(2, 42), sounds(*hold(70, 50, 20), *hold(45, 50, 20), *hold(70, 50, 20)))

  @Test
  fun aLowerLimitIsNewsAHigherOneIsNot() {
    assertEquals(listOf(2, 35), sounds(*hold(90, 70, 30), *hold(90, 50, 30)))
    assertEquals(listOf(2), sounds(*hold(90, 50, 30), *hold(90, 70, 30)))
  }

  @Test
  fun brakingForALowerSignStaysQuiet() =
      assertEquals(emptyList<Int>(), sounds(*hold(70, 70, 20), 70 to 50, 66 to 50, 62 to 50, 58 to 50, 55 to 50, *hold(50, 50, 20)))

  @Test
  fun neverTwiceInFifteenSeconds() = assertEquals(listOf(2, 17), sounds(*hold(70, 50, 4), *hold(45, 50, 2), *hold(70, 50, 30)))

  @Test
  fun noLimitNoSound() = assertEquals(emptyList<Int>(), sounds(*hold(120, null, 60)))

  @Test
  fun waitsForTheOtherSound() {
    val over = OverLimit()
    assertEquals(false, over.update(true, false, 50, 0))
    assertEquals(false, over.update(true, false, 50, 2_000, hold = true))
    assertEquals(true, over.update(true, false, 50, 3_000))
  }
}
