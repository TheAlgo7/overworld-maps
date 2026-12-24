package com.thealgothrim.overworld.traffic

import uniffi.ferrostar.GeographicCoordinate

/**
 * A country whose cameras the app carries (see [CameraBook]); anywhere else it asks Overpass.
 * Each is built from OpenStreetMap by .github/workflows/cameras.yml.
 */
enum class CameraRegion(
    val code: String,
    /** A downloaded list with fewer cameras than this is broken or cut off. */
    val minCameras: Int,
    /** Whether an unmapped limit is guessed from the road's type ([CameraBook.likely] has India's only). */
    val guessesLimits: Boolean,
    /** Corners (lat to lng) of the area the list answers for. */
    private val outline: List<Pair<Double, Double>>,
) {
  INDIA("in", 1_000, true, listOf(6.5 to 68.0, 6.5 to 97.5, 35.7 to 97.5, 35.7 to 68.0)),

  /**
   * Italy, San Marino and the Vatican, wide at sea and about 1.5 km inside the land borders: over
   * them the list knows nothing, and "no cameras" would be wrong. From Geofabrik's outline of its
   * Italy extract, simplified.
   */
  ITALY(
      "it",
      MIN_ITALY,
      false,
      corners(
          "45.95,8.89 45.92,8.88 45.87,8.93 45.85,8.90 45.83,8.91 45.81,9.04 45.91,9.09 45.97,8.97 45.99,9.03 46.03,9.02 46.11,9.08 " +
            "46.24,9.25 46.38,9.29 46.44,9.25 46.49,9.29 46.50,9.45 46.37,9.46 46.36,9.49 46.32,9.51 46.29,9.58 46.29,9.71 46.34,9.73 " +
            "46.37,9.95 46.22,10.08 46.22,10.15 46.26,10.18 46.33,10.12 46.41,10.17 46.44,10.05 46.54,10.05 46.60,10.11 46.62,10.24 46.57,10.24 " +
            "46.53,10.47 46.62,10.50 46.65,10.41 46.68,10.39 46.84,10.47 46.84,10.56 46.87,10.66 46.77,10.81 46.77,11.02 46.93,11.11 46.95,11.16 " +
            "47.00,11.48 46.98,11.82 47.03,11.93 47.08,12.18 47.07,12.23 47.04,12.20 47.02,12.12 47.00,12.12 46.88,12.21 46.88,12.27 46.84,12.30 " +
            "46.78,12.28 46.77,12.35 46.71,12.38 46.66,12.56 46.59,13.09 46.55,13.24 46.57,13.37 46.52,13.71 46.45,13.69 46.45,13.60 46.29,13.38 " +
            "46.21,13.43 46.17,13.66 46.07,13.51 46.00,13.47 45.96,13.54 45.98,13.63 45.94,13.62 45.86,13.56 45.80,13.60 45.79,13.66 45.73,13.79 " +
            "45.66,13.85 45.63,13.90 45.60,13.85 45.61,13.71 45.58,13.44 44.76,13.00 42.55,15.58 41.39,18.02 40.15,19.10 38.38,17.40 36.32,15.50 " +
            "36.36,13.83 35.09,13.22 35.16,11.99 36.34,11.61 37.87,11.61 37.85,9.93 38.74,7.82 41.32,7.73 41.31,9.26 41.41,9.42 41.43,9.63 " +
            "41.97,9.67 42.48,9.77 43.51,9.33 43.50,7.57 43.79,7.54 43.87,7.50 44.09,7.72 44.17,7.64 44.12,7.42 44.13,7.36 44.21,7.16 " +
            "44.24,7.02 44.36,6.90 44.46,6.90 44.52,6.86 44.62,6.97 44.65,6.96 44.72,7.03 44.84,7.02 44.85,6.88 44.91,6.75 45.01,6.75 " +
            "45.03,6.68 45.12,6.63 45.20,6.96 45.25,7.14 45.33,7.12 45.39,7.17 45.50,7.01 45.64,6.97 45.69,6.85 45.73,6.82 45.82,6.81 " +
            "45.91,7.04 45.86,7.11 45.98,7.55 45.93,7.85 45.99,7.91 45.99,8.00 46.09,8.04 46.17,8.17 46.26,8.09 46.38,8.31 46.41,8.30 " +
            "46.44,8.37 46.44,8.46 46.24,8.45 46.21,8.53 46.14,8.60 46.09,8.69 46.11,8.74 46.07,8.84 45.99,8.78"
      ),
  );

  val asset: String
    get() = "cameras/$code.csv"

  val url: String
    get() = "https://raw.githubusercontent.com/TheAlgo7/overworld-maps/camera-data/cameras-$code.csv.gz"

  private val south = outline.minOf { it.first }
  private val north = outline.maxOf { it.first }
  private val west = outline.minOf { it.second }
  private val east = outline.maxOf { it.second }

  fun contains(at: GeographicCoordinate): Boolean {
    if (at.lat !in south..north || at.lng !in west..east) return false
    // Counts the outline's edges due east of the point: an odd number means it's inside.
    var inside = false
    var (lat0, lng0) = outline.last()
    for ((lat, lng) in outline) {
      if ((lat > at.lat) != (lat0 > at.lat) && at.lng < (lng0 - lng) * (at.lat - lat) / (lat0 - lat) + lng) inside = !inside
      lat0 = lat
      lng0 = lng
    }
    return inside
  }
}

private const val MIN_ITALY = 3_000

private fun corners(text: String): List<Pair<Double, Double>> = text.split(' ').map { c -> c.substringBefore(',').toDouble() to c.substringAfter(',').toDouble() }
