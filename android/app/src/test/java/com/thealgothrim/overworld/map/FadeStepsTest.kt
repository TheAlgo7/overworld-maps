package com.thealgothrim.overworld.map

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** GTA VI's traffic inside the fade ahead of the arrow (0.7.2 could loop for ever here). */
class FadeStepsTest {
  @Test
  fun coversTheJamOnceWithoutGapsAnywhereOnARoute() {
    val random = Random(1)
    repeat(100_000) {
      val from = random.nextDouble(0.0, 20_000.0)
      val to = from + 130.0
      val s = maxOf(from, from + random.nextDouble(-20.0, 129.0))
      val e = minOf(to, s + random.nextDouble(0.5, 130.0))
      val steps = fadeSteps(from, to, s, e)
      assertTrue(steps.size in 1..16)
      assertEquals(s, steps.first().first, 0.011)
      assertEquals(e, steps.last().second, 0.011)
      steps.forEach { (a, b) -> assertTrue(b > a) }
      steps.zipWithNext { x, y -> assertEquals(x.second, y.first, 0.011) }
    }
  }

  @Test
  fun aPositionThatUsedToStick() {
    val from = 2687.2848822480246
    val steps = fadeSteps(from, 2861.3486175273542, 2828.71166716248, 2861.3486175273542)
    assertEquals(2861.3486175273542, steps.last().second, 0.0)
  }
}
