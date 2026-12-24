package com.thealgothrim.overworld.traffic

/**
 * When to sound the over-limit warning: once each time the speed goes over, not all the while it
 * stays there. Fed on every location with the same rule that turns the speed red (ui/SpeedNow).
 */
class OverLimit {
  private var since: Long? = null
  private var lastLimit: Int? = null
  private var lowerSince = Long.MIN_VALUE / 2
  private var warnedLimit: Int? = null
  private var lastSound = Long.MIN_VALUE / 2

  /**
   * True when the warning should sound now. [over]: the speed is red against [limit]; [under]: at
   * the limit or below it. [hold]: another sound is playing, so this one waits its turn.
   */
  fun update(over: Boolean, under: Boolean, limit: Int?, now: Long, hold: Boolean = false): Boolean {
    if (limit != null) {
      if (lastLimit?.let { limit < it } == true) lowerSince = now
      lastLimit = limit
    }
    // Between the limit and the red margin nothing changes, so hovering there never sounds twice.
    if (under) warnedLimit = null
    if (!over || limit == null) {
      since = null
      return false
    }
    // Over a lower limit than the one already warned about is news; the same or a higher one isn't.
    if (warnedLimit?.let { limit >= it } == true) return false
    val start = since ?: now.also { since = it }
    // Two seconds, so a single jumpy GPS speed doesn't set it off, and five after a lower sign to brake.
    if (hold || now - start < HOLD_MS || now - lowerSince < BRAKE_MS || now - lastSound < GAP_MS) return false
    warnedLimit = limit
    lastSound = now
    return true
  }

  private companion object {
    const val HOLD_MS = 2_000L
    const val BRAKE_MS = 5_000L
    /** At least this between two warnings, for a road whose mapped limit keeps changing. */
    const val GAP_MS = 15_000L
  }
}
