package com.thealgothrim.overworld.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What TalkBack is told about the worlds' own controls. The screen shows a picked chip, card or tab
 * by its accent fill alone, so these say the same in words; none of them changes how anything looks.
 */
internal fun Modifier.picked(on: Boolean, tab: Boolean = false): Modifier = semantics {
  selected = on
  if (tab) role = Role.Tab
}

/** A group's title: TalkBack can jump from one to the next instead of reading every row between. */
internal fun Modifier.sectionHeading(): Modifier = semantics { heading() }

/**
 * Read out when it appears or changes, once the current speech ends. For news (rerouting, no GPS,
 * arrived), never on a number that counts down: that would talk without stopping.
 */
internal fun Modifier.announces(): Modifier = semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }

/** Lines a row's text may take: one more than usual once the phone's text is set well above normal. */
@Composable internal fun roomyLines(usual: Int = 1): Int = if (LocalDensity.current.fontScale > 1.15f) usual + 1 else usual

/**
 * The smallest size a shrinking label may reach. With the phone's text enlarged, the floor stays
 * what it is at normal size: a floor that grew with it was too big for the button, and the word was
 * cut ("PETR", "DIRECTION" at double size).
 */
@Composable internal fun fitFloor(min: TextUnit): TextUnit = with(LocalDensity.current) { minOf(min.value, min.value.dp.toSp().value).sp }
