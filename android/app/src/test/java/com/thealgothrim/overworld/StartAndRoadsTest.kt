package com.thealgothrim.overworld

import com.thealgothrim.overworld.map.roadsAgain
import com.thealgothrim.overworld.map.roadsWait
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 24 Dec drive: a trip that began 7 km from the car, and a car map with no roads. */
class StartAndRoadsTest {
  @Test fun aFreshSureFixStartsARoute() = assertTrue(StartFix.usable(2, 6.0, 0))

  @Test fun aFixFromBeforeLocationWasSwitchedOffDoesNot() = assertFalse(StartFix.usable(2 * 3600, 6.0, 0))

  @Test
  fun aVagueFixOnlyWhenNothingBetterCame() {
    assertFalse(StartFix.usable(1, 800.0, 3))
    assertTrue(StartFix.usable(1, 800.0, 10))
  }

  @Test
  fun aMapWithoutRoadsIsBuiltAgainAFewTimes() {
    assertTrue(roadsAgain(0, online = true))
    assertFalse(roadsAgain(0, online = false))
    assertFalse(roadsAgain(3, online = true))
    assertTrue(roadsWait(0) < roadsWait(1) && roadsWait(1) < roadsWait(9))
  }
}
