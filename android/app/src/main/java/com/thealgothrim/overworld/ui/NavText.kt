package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.shownName
import com.thealgothrim.overworld.lang.tr
import com.thealgothrim.overworld.shownInstruction
import com.stadiamaps.ferrostar.core.NavigationUiState
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import uniffi.ferrostar.GeographicCoordinate
import uniffi.ferrostar.VisualInstructionContent

// Shared by the game skins: turn sentences, the GTA VI turn card's words, small geometry helpers.

/** Turns Ferrostar's maneuver data into a game-style help-text sentence. */
internal fun turnSentence(uiState: NavigationUiState, destination: String?): String {
  val content = uiState.shownInstruction?.primaryContent ?: return tr("Follow the route.")
  // Named roads come through as the road name; unnamed ones as a sentence ("Bear left.").
  val road = content.text.trim().takeUnless { it.endsWith(".") }.orEmpty()
  val type = content.maneuverType?.name.orEmpty()
  val mod = content.maneuverModifier?.name.orEmpty()
  val dist = uiState.progress?.distanceToNextManeuver?.let(::formatDistance)
  if (type == "ARRIVE") {
    val where = destination?.takeIf { it.isNotBlank() }?.let(::shownName) ?: road.ifBlank { tr("your destination") }
    return if (dist != null) tr("In {0}, arrive at {1}.", dist, where) else tr("Arrive at {0}.", where)
  }
  val move = tr(turnWords(type, mod)).let { if (road.isBlank()) it else tr("{0} onto {1}", it, road) }
  return if (dist != null) tr("In {0}, {1}.", dist, move) else "${move.replaceFirstChar { it.uppercase() }}."
}

/** The move in English, the key to its words in the app's language: "turn left", "take the exit". */
internal fun turnWords(type: String, mod: String): String {
  val side = when { "LEFT" in mod -> "left"; "RIGHT" in mod -> "right"; else -> "" }
  return when (type) {
    "DEPART" -> "head out"
    "MERGE" -> "merge"
    "ON_RAMP" -> "take the ramp"
    "OFF_RAMP" -> "take the exit"
    "FORK" -> "keep $side"
    "ROUNDABOUT", "ROTARY", "ROUNDABOUT_TURN" -> "at the roundabout, take the exit"
    "END_OF_ROAD" -> "turn $side"
    "CONTINUE", "NEW_NAME" -> if (mod.startsWith("SLIGHT")) "keep $side" else "continue"
    else ->
        when {
          mod == "U_TURN" -> "make a U-turn"
          mod.startsWith("SLIGHT") -> "bear $side"
          mod.startsWith("SHARP") -> "turn sharp $side"
          side.isNotEmpty() -> "turn $side"
          else -> "continue straight"
        }
  }.trim()
}

/**
 * The move in two or three words, the way GTA VI's turn card names it ("Turn Right", "Off-Ramp
 * Right", from the game's driving footage).
 */
internal fun viManeuver(content: VisualInstructionContent): String =
    tr(viWords(content.maneuverType?.name.orEmpty(), content.maneuverModifier?.name.orEmpty()))

/** [viManeuver] in English, the key to its words in the app's language. */
internal fun viWords(type: String, mod: String): String {
  val side = when { "LEFT" in mod -> "Left"; "RIGHT" in mod -> "Right"; else -> "" }
  fun sided(word: String) = if (side.isEmpty()) word else "$word $side"
  return when (type) {
    "ARRIVE" -> "Arrive"
    "DEPART" -> "Head Out"
    "MERGE" -> sided("Merge")
    "ON_RAMP" -> sided("On-Ramp")
    "OFF_RAMP" -> sided("Off-Ramp")
    "FORK" -> sided("Keep")
    "ROUNDABOUT", "ROTARY", "ROUNDABOUT_TURN" -> "Roundabout"
    "EXIT_ROUNDABOUT", "EXIT_ROTARY" -> "Exit Roundabout"
    "END_OF_ROAD" -> sided("Turn")
    "CONTINUE", "NEW_NAME" -> if (mod.startsWith("SLIGHT")) sided("Keep") else "Continue"
    else ->
        when {
          mod == "U_TURN" -> "U-Turn"
          mod.startsWith("SLIGHT") -> sided("Bear")
          mod.startsWith("SHARP") -> sided("Sharp")
          side.isNotEmpty() -> "Turn $side"
          else -> "Continue"
        }
  }
}



internal fun distanceMeters(a: GeographicCoordinate, b: GeographicCoordinate): Double {
  val r = 6_371_008.8
  val dLat = Math.toRadians(b.lat - a.lat)
  val dLng = Math.toRadians(b.lng - a.lng)
  val h = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLng / 2) * sin(dLng / 2)
  return 2 * r * atan2(sqrt(h), sqrt(1 - h))
}

internal fun lengthMeters(points: List<GeographicCoordinate>): Double =
    points.zipWithNext().sumOf { (a, b) -> distanceMeters(a, b) }

/** Screen-relative direction to [to], given the map's current bearing. */
internal fun relativeBearing(from: GeographicCoordinate?, to: GeographicCoordinate, mapBearing: Double): Float {
  if (from == null) return 0f
  val y = sin(Math.toRadians(to.lng - from.lng)) * cos(Math.toRadians(to.lat))
  val x =
      cos(Math.toRadians(from.lat)) * sin(Math.toRadians(to.lat)) -
          sin(Math.toRadians(from.lat)) * cos(Math.toRadians(to.lat)) * cos(Math.toRadians(to.lng - from.lng))
  val bearing = Math.toDegrees(atan2(y, x))
  return ((bearing - mapBearing + 360) % 360).toFloat()
}
