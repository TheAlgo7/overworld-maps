package com.thealgothrim.overworld.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DurationTest {
  @Test
  fun aTimeThatIsntOneReadsNone() {
    // A failed route's time is NaN: rounding it closed the app from the trip preview (Play, 0.7.0).
    assertEquals("None", formatDuration(Double.NaN))
    assertEquals("None", formatDuration(Double.POSITIVE_INFINITY))
  }

  @Test
  fun ordinaryTimesReadAsBefore() {
    assertEquals("1 min", formatDuration(0.0))
    assertEquals("12 min", formatDuration(720.0))
    assertEquals("1 h", formatDuration(3_600.0))
    assertEquals("1 h 5 min", formatDuration(3_900.0))
  }
}
