package com.thealgothrim.overworld.traffic

import uniffi.ferrostar.GeographicCoordinate

/** An area on the map by its corners ("lat,lng lat,lng ..."), with no holes. */
class Outline(corners: String) {
  private val points = corners.split(' ').map { c -> c.substringBefore(',').toDouble() to c.substringAfter(',').toDouble() }
  private val south = points.minOf { it.first }
  private val north = points.maxOf { it.first }
  private val west = points.minOf { it.second }
  private val east = points.maxOf { it.second }

  operator fun contains(at: GeographicCoordinate): Boolean {
    if (at.lat !in south..north || at.lng !in west..east) return false
    // Counts the outline's edges due east of the point: an odd number means it's inside.
    var inside = false
    var (lat0, lng0) = points.last()
    for ((lat, lng) in points) {
      if ((lat > at.lat) != (lat0 > at.lat) && at.lng < (lng0 - lng) * (at.lat - lat) / (lat0 - lat) + lng) inside = !inside
      lat0 = lat
      lng0 = lng
    }
    return inside
  }

  /** Whether the whole box [south, west, north, east] is inside, going by its corners. */
  fun holds(s: Double, w: Double, n: Double, e: Double): Boolean =
      listOf(GeographicCoordinate(s, w), GeographicCoordinate(s, e), GeographicCoordinate(n, w), GeographicCoordinate(n, e)).all { it in this }
}
