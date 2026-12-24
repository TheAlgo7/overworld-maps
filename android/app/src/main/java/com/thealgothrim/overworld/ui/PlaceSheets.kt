package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.Lang
import com.thealgothrim.overworld.lang.shownName
import com.thealgothrim.overworld.lang.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.PlannerState
import com.thealgothrim.overworld.map.PARKED_NAME
import com.thealgothrim.overworld.routing.TravelMode
import com.thealgothrim.overworld.search.ParkingSpot
import com.thealgothrim.overworld.search.Place
import com.thealgothrim.overworld.search.SavedState
import com.thealgothrim.overworld.search.samePlace
import com.thealgothrim.overworld.search.samePoint
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.GameIconView
import com.thealgothrim.overworld.ui.skin.LIST_ICONS
import com.thealgothrim.overworld.ui.skin.SkinPrimaryButton
import com.thealgothrim.overworld.ui.skin.SkinSecondaryButton
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.icon
import uniffi.ferrostar.GeographicCoordinate

/** Names a found place gets when it has none of its own: saving one asks for a proper name. */
private val UNNAMED = setOf("Dropped pin", "Pinned point", "Destination", "Shared place")

/**
 * The place card: its name (yours, if you gave it one), address, distance, which of your lists
 * it's in and your note, with Directions and Save. Save opens the save panel in its place; the
 * parked car has its own card.
 */
@Composable
internal fun PlaceSheet(
    spec: SkinSpec,
    place: Place,
    planner: PlannerState,
    saved: SavedState,
    here: GeographicCoordinate?,
    onDirections: () -> Unit,
    embedded: Boolean = false,
    modifier: Modifier = Modifier,
) {
  val parking = saved.parking
  if (parking != null && place.name == PARKED_NAME && parking.at.samePoint(place.coordinate)) {
    ParkingSheet(spec, parking, here, embedded)
    return
  }
  var saving by remember(place) { mutableStateOf(false) }
  // The save panel scrolls on its own, so the card's scroll steps aside while it's open.
  val panel = (if (embedded) Modifier.fillMaxWidth() else Modifier.entrance(rise = 40).mapSheet(spec)).then(modifier)
  WorldPanel(spec, panel, raised = !embedded) {
    val scroll = rememberScrollState()
    Column(Modifier.then(if (embedded || saving) Modifier else Modifier.verticalScroll(scroll))
        .padding(horizontal = 18.dp, vertical = 16.dp)) {
      if (saving) {
        SavePanel(spec, place, saved) { saving = false }
        return@Column
      }
      val mine = saved.savedFor(place)
      val shown = mine?.asPlace() ?: place
      val locationTag = when {
        saved.home?.samePlace(place) == true -> tr("Home")
        saved.work?.samePlace(place) == true -> tr("Work")
        else -> null
      }
      if (locationTag != null) SectionLabel(spec, locationTag, Modifier.padding(bottom = 6.dp))
      SkinText(spec.title(shownName(shown.name)), spec.title, spec.titleSize(if (spec.vi) 27.sp else 24.sp, 28.sp), spec.fg, maxLines = 2, spacing = spec.titleSpacing)
      if (shown.detail.isNotBlank()) SkinText(shown.detail, spec.body, 15.sp, spec.sub, Modifier.padding(top = 2.dp), maxLines = 2)
      val lists = saved.listsOf(place)
      val tags =
          listOfNotNull(
              here?.let { tr("{0} away", formatDistance(distanceMeters(it, place.coordinate))) },
              lists.takeIf { it.isNotEmpty() }?.let { l -> tr("Saved in {0}", l.joinToString(" & ") { listTitle(it.name, it.emoji) }) },
              tr("Labelled").takeIf { mine?.label != null && lists.isEmpty() },
          )
      // Algothrim keeps its green for good news (a clear-road ETA); a distance isn't news, so it's
      // in the brand's white (his call, settled with Codex, 5 Dec). The games keep their own colour.
      if (tags.isNotEmpty()) SkinText(tags.joinToString("  ·  "), spec.body, 14.sp, if (spec.algo) spec.fg else spec.good, Modifier.padding(top = 6.dp), maxLines = 2)
      mine?.note?.let { note ->
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Top) {
          GameIconView(GameIcon.NOTE, spec.sub, Modifier.size(18.dp).padding(top = 1.dp))
          Spacer(Modifier.width(8.dp))
          SkinText(note, spec.body, 15.sp, spec.fg, maxLines = 3)
        }
      }
      planner.error?.let { SkinText(it, spec.body, 14.sp, spec.accentText, Modifier.padding(top = 8.dp), maxLines = 2) }
      Spacer(Modifier.height(14.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SkinPrimaryButton(spec, if (planner.routing) tr("Finding route") else tr("Directions"), onDirections, Modifier.weight(1f), GameIcon.ROUTE)
        SkinSecondaryButton(spec, if (mine != null) tr("Saved") else tr("Save"), { saving = true }, icon = if (mine != null) GameIcon.STAR_FILLED else GameIcon.STAR)
      }
    }
  }
}

/** A list's name. Emoji no longer go in front: lists show the world's icons. */
@Suppress("UNUSED_PARAMETER")
fun listTitle(name: String, emoji: String? = null) = shownName(name)

/**
 * Save to: your own name for the place, Home or Work, each list lit in the accent when the place
 * is in it (a tap puts it in or takes it out), a note, and a new list of your own. The name and
 * note are kept on Done.
 */
@Composable
private fun SavePanel(spec: SkinSpec, place: Place, saved: SavedState, onDone: () -> Unit) {
  val store = AppModule.saved
  val mine = saved.savedFor(place)
  // The place as it was found, so its own name stays underneath yours.
  val found = mine?.place ?: place
  val unnamed = found.name in UNNAMED
  var label by remember(place) { mutableStateOf(mine?.label ?: "") }
  var note by remember(place) { mutableStateOf(mine?.note ?: "") }
  var newList by remember { mutableStateOf(false) }
  var listName by remember { mutableStateOf("") }
  var listIcon by remember { mutableStateOf(GameIcon.LIST) }
  var removing by remember { mutableStateOf(false) }
  val labelFocus = remember { FocusRequester() }
  // A dropped pin has no name of its own: the name box is where saving starts.
  LaunchedEffect(Unit) { if (unnamed) runCatching { labelFocus.requestFocus() } }

  fun finish() {
    store.setLabel(found, label)
    store.setNote(found, note)
    onDone()
  }

  Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      SkinText(spec.title(tr("Save to")), spec.title, spec.titleSize(if (spec.vi) 24.sp else 22.sp, 24.sp), spec.fg, Modifier.weight(1f), spacing = spec.titleSpacing)
      WorldAction(spec, GameIcon.CLOSE, tr("Close save options"), onDone)
    }
    Gap(10)
    SkinField(spec, label, { label = it }, if (unnamed) tr("Name this place, e.g. Bua's home") else tr("Your name for it ({0})", found.name), Modifier.focusRequester(labelFocus))
    Gap(10)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      val isHome = saved.home?.samePlace(place) == true
      val isWork = saved.work?.samePlace(place) == true
      ChoiceChip(spec, tr("Home"), isHome, { store.setHome(if (isHome) null else found) }, Modifier.weight(1f), GameIcon.HOME)
      ChoiceChip(spec, tr("Work"), isWork, { store.setWork(if (isWork) null else found) }, Modifier.weight(1f), GameIcon.WORK)
    }
    Gap(10)
    val inLists = mine?.lists.orEmpty()
    saved.lists.forEach { list ->
      val on = list.id in inLists
      ListToggleRow(spec, list.name, list.icon, saved.inList(list.id).size, on) { store.setInList(found, list.id, !on) }
      Gap(6)
    }
    if (newList) {
      SkinField(spec, listName, { listName = it }, tr("List name, e.g. Food"))
      Gap(8)
      IconPicker(spec, LIST_ICONS, listIcon) { listIcon = it }
      Gap(8)
      SkinSecondaryButton(
          spec,
          tr("Create and add"),
          {
            if (listName.isNotBlank()) {
              val id = store.createList(listName, listIcon.name)
              store.setInList(found, id, true)
              listName = ""
              listIcon = GameIcon.LIST
              newList = false
            }
          },
          Modifier.fillMaxWidth(),
          GameIcon.LIST,
      )
    } else {
      SkinSecondaryButton(spec, tr("New list"), { newList = true }, Modifier.fillMaxWidth(), GameIcon.LIST)
    }
    Gap(10)
    SkinField(spec, note, { note = it }, tr("Add a note: gate code, which floor, what to order"), singleLine = false)
    Gap(14)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      if (mine != null) {
        SkinSecondaryButton(
            spec,
            if (removing) tr("Tap again") else tr("Unsave"),
            {
              if (removing) {
                store.remove(found)
                onDone()
              } else removing = true
            },
            icon = GameIcon.DELETE,
        )
      }
      SkinPrimaryButton(spec, tr("Done"), ::finish, Modifier.weight(1f))
    }
  }
}

/** A list in the save panel: lit in the accent when the place is in it. */
@Composable
private fun ListToggleRow(spec: SkinSpec, name: String, icon: GameIcon, places: Int, on: Boolean, onClick: () -> Unit) {
  val shape = RoundedCornerShape(if (spec.rounded) 10.dp else 0.dp)
  val ink = choiceColor(on, spec.onAccent, spec.fg)
  Row(
      Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(shape).background(choiceColor(on, spec.accent, spec.fg.copy(alpha = 0.08f))).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    GameIconView(icon, ink, Modifier.size(20.dp))
    Spacer(Modifier.width(12.dp))
    SkinText(name, spec.body, 17.sp, ink, Modifier.weight(1f))
    SkinText(if (on) tr("In list") else count(places, "place"), spec.body, 14.sp, if (on) ink else spec.sub)
  }
}

/**
 * The parked car, like Google's "You parked here": when it was left and near what, a time limit
 * with reminders, a note (level 2, bay 41), a walk back to it, and Clear.
 */
@Composable
internal fun ParkingSheet(spec: SkinSpec, spot: ParkingSpot, here: GeographicCoordinate?, embedded: Boolean = false) {
  val vm = AppModule.viewModel
  var note by remember(spot.savedAt) { mutableStateOf(spot.note ?: "") }
  var clearing by remember { mutableStateOf(false) }
  val panel = if (embedded) Modifier.fillMaxWidth() else Modifier.entrance(rise = 40).mapSheet(spec)
  WorldPanel(spec, panel, raised = !embedded) {
    Column(Modifier.then(if (embedded) Modifier else Modifier.verticalScroll(rememberScrollState()))
        .padding(horizontal = 18.dp, vertical = 16.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        GameIconView(GameIcon.PARKING, spec.accent, Modifier.size(28.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          SkinText(spec.title(shownName(PARKED_NAME)), spec.title, spec.titleSize(if (spec.vi) 24.sp else 22.sp, 24.sp), spec.fg, spacing = spec.titleSpacing)
          SkinText(
              listOfNotNull(tr("Saved {0}", agoText(spot.savedAt)), spot.near?.let { tr("near {0}", it) }, here?.let { tr("{0} away", formatDistance(distanceMeters(it, spot.at))) }).joinToString("  ·  "),
              spec.body, 14.sp, spec.sub, maxLines = 2,
          )
        }
      }
      Gap(12)
      SkinText(spot.until?.let { u -> if (u > System.currentTimeMillis()) tr("Time left: {0}", formatDuration((u - System.currentTimeMillis()) / 1000.0)) else tr("Time's up") } ?: tr("Time limit"), spec.body, 15.sp, if (spot.until != null && spot.until < System.currentTimeMillis()) spec.accentText else spec.fg)
      Gap(6)
      val options = listOf<Int?>(null, 30, 60, 120, 240)
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { m ->
          ChoiceChip(spec, m?.let { if (it < 60) tr("{0} min", it) else "${it / 60} h" } ?: tr("Off"), m == null && spot.until == null, { vm.setParkingTime(m) }, Modifier.weight(1f))
        }
      }
      Gap(10)
      SkinField(spec, note, { note = it; AppModule.saved.updateParking { p -> p.copy(note = it.ifBlank { null }) } }, tr("Note: level, bay number, landmark"))
      Gap(14)
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SkinPrimaryButton(spec, tr("Walk there"), { vm.choose(Place(PARKED_NAME, spot.near ?: "", spot.at)); vm.directions(TravelMode.WALK) }, Modifier.weight(1f), GameIcon.WALK)
        SkinSecondaryButton(spec, if (clearing) tr("Tap again") else tr("Clear"), { if (clearing) { vm.clearParking(); vm.clearDestination() } else clearing = true }, icon = GameIcon.DELETE)
      }
    }
  }
}

/** "12 min ago", "3 h ago", "yesterday", or the date. */
fun agoText(at: Long): String {
  val minutes = ((System.currentTimeMillis() - at) / 60_000).coerceAtLeast(0)
  return when {
    minutes < 1 -> tr("just now")
    minutes < 60 -> tr("{0} min ago", minutes)
    minutes < 24 * 60 -> tr("{0} h ago", minutes / 60)
    minutes < 48 * 60 -> tr("yesterday")
    else -> java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate().let(Lang::day)
  }
}
