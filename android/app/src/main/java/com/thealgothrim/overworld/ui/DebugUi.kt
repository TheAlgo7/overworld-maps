package com.thealgothrim.overworld.ui

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Screens a debug build's DebugDriveReceiver can open from adb, for checking them and taking
 * screenshots without tapping a phone someone is holding. Each is read once and cleared.
 */
object DebugUi {
  /** Show this speed (km/h) in the speed circle, whatever the drive says: to check its number. */
  val speed = MutableStateFlow<Int?>(null)

  /** Open You on this tab ("none" closes it). */
  val you = MutableStateFlow<String?>(null)

  /** The car preview's camera: "overview" (the whole route) or "recenter" (the glide back onto the car). */
  val carCamera = MutableStateFlow<String?>(null)

  /** Open Settings on this tab (0 to 6), or close it with -1. */
  val settingsTab = MutableStateFlow<Int?>(null)

  /** Show this day ("today", "yesterday" or yyyy-mm-dd) on the map. */
  val day = MutableStateFlow<String?>(null)

  /** Ask Play for its review sheet now, skipping ReviewAsk's wait (a debug build shows nothing). */
  val review = MutableStateFlow(false)

  /** Show the rate card now (see ReviewAsk.cardDue); not counted as shown. */
  val rateCard = MutableStateFlow(false)

  /** Open the offline download frame. */
  val pickArea = MutableStateFlow(false)

  /** A scripted pan to measure the phone map's frames: lat, lng, zoom, tilt, seconds (see FrameBenchEffect). */
  val bench = MutableStateFlow<DoubleArray?>(null)

  /** The road's speed limit as if the route said so (km/h; 0 clears), to see the speed circle's badge. */
  val limit = MutableStateFlow<Int?>(null)
}
