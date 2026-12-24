package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.tr
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.map.PARKED_NAME
import com.thealgothrim.overworld.search.HistoryKind
import com.thealgothrim.overworld.search.Place
import com.thealgothrim.overworld.search.SavedList
import com.thealgothrim.overworld.search.SavedState
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.GameIconView
import com.thealgothrim.overworld.ui.skin.LIST_ICONS
import com.thealgothrim.overworld.ui.skin.SkinDivider
import com.thealgothrim.overworld.ui.skin.SkinPrimaryButton
import com.thealgothrim.overworld.ui.skin.SkinRow
import com.thealgothrim.overworld.ui.skin.SkinSecondaryButton
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.icon
import com.thealgothrim.overworld.ui.skin.spec
import java.time.LocalDate
import uniffi.ferrostar.GeographicCoordinate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role

/** The You page's tabs. */
enum class YouTab(private val en: String) {
  SAVED("Saved"),
  TIMELINE("Timeline"),
  HISTORY("History");

  val label: String
    get() = tr(en)
}

/** Inside Saved: the lists, or one list's places. */
private sealed interface SavedPage {
  data object Lists : SavedPage

  data class OneList(val id: String) : SavedPage

  data object Labelled : SavedPage

  data object Trips : SavedPage
}

/**
 * You, like Google Maps' You tab in the game menu's look (his pick, 8 Nov): SAVED (Home, Work, the
 * parked car, every list, Labelled and Saved trips), TIMELINE (where you've been, by day and
 * month) and HISTORY (searches, places looked at, directions).
 */
@Composable
fun YouScreen(
    theme: OverworldTheme,
    saved: SavedState,
    here: GeographicCoordinate?,
    start: YouTab,
    onChoose: (Place) -> Unit,
    onSearch: (String) -> Unit,
    onShowDay: (LocalDate) -> Unit,
    onClose: () -> Unit,
    /** Home or Work isn't set: search opens with this hint over it, as from the map's chips. */
    onFind: (hint: String) -> Unit = { onSearch("") },
) {
  val spec = theme.spec
  var tab by rememberSaveable { mutableStateOf(start) }
  // Opened again on another tab (back from a day on the map, say): that tab.
  androidx.compose.runtime.LaunchedEffect(start) { tab = start }
  PauseMenuFrame(theme, tr("You"), onClose) {
    GameTabs(spec, YouTab.entries.map { it.label }, tab.ordinal, { tab = YouTab.entries[it] })
    Gap(12)
    when (tab) {
      YouTab.SAVED -> SavedTab(spec, saved, here, onChoose, onClose, onFind)
      YouTab.TIMELINE -> TimelineTab(spec, onChoose, onShowDay)
      YouTab.HISTORY -> HistoryTab(spec, here, onChoose, onSearch)
    }
    SupportLine(spec)
  }
}

@Composable
private fun SavedTab(spec: SkinSpec, saved: SavedState, here: GeographicCoordinate?, onChoose: (Place) -> Unit, onClose: () -> Unit, onFind: (String) -> Unit) {
  var page by remember { mutableStateOf<SavedPage>(SavedPage.Lists) }
  androidx.activity.compose.BackHandler(enabled = page != SavedPage.Lists) { page = SavedPage.Lists }
  fun away(p: Place) = here?.let { formatDistance(distanceMeters(it, p.coordinate)) }
  when (val p = page) {
    SavedPage.Lists -> {
      // Home and Work, side by side like Google's top of the You tab.
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Unset, the hint may take two lines: on one it lost "Save", the only word that says what to
        // do (Codex review, 5 Dec). A saved place's name stays on one.
        PlaceTile(spec, tr("Home"), saved.home?.name ?: tr("Search, then tap Save"), GameIcon.HOME, Modifier.weight(1f), subLines = if (saved.home == null) 2 else 1) { saved.home?.let(onChoose) ?: onFind(HOME_NOT_SET) }
        PlaceTile(spec, tr("Work"), saved.work?.name ?: tr("Search, then tap Save"), GameIcon.WORK, Modifier.weight(1f), subLines = if (saved.work == null) 2 else 1) { saved.work?.let(onChoose) ?: onFind(WORK_NOT_SET) }
      }
      Gap(10)
      WorldPanel(spec, Modifier.fillMaxWidth()) {
        val parking = saved.parking
        if (parking != null) {
          val car = Place(PARKED_NAME, parking.near ?: "", parking.at)
          SkinRow(spec, PARKED_NAME, { onChoose(car) }, subtitle = tr("Saved {0}{1}", agoText(parking.savedAt), parking.near?.let { tr(" · near {0}", it) } ?: ""), icon = GameIcon.PARKING, trailing = away(car))
        } else {
          SkinRow(spec, tr("Save parking here"), here?.let { at -> { AppModule.viewModel.saveParking(at) } }, subtitle = if (here != null) tr("Your car's spot, with a time limit and a note") else tr("Waiting for your location"), icon = GameIcon.PARKING)
        }
      }
      SkinSectionTitle(spec, tr("Your lists"))
      WorldPanel(spec, Modifier.fillMaxWidth()) {
        saved.lists.forEachIndexed { i, list ->
          if (i > 0) SkinDivider(spec)
          ListRow(spec, list, saved.inList(list.id).size) { page = SavedPage.OneList(list.id) }
        }
        SkinDivider(spec)
        SkinRow(spec, tr("Labelled"), { page = SavedPage.Labelled }, subtitle = tr("Private · {0}", count(saved.labelled.size + listOfNotNull(saved.home, saved.work).size, "place")), icon = GameIcon.LABEL)
        SkinDivider(spec)
        SkinRow(spec, tr("Saved trips"), { page = SavedPage.Trips }, subtitle = tr("Private · {0}", count(saved.trips.size, "trip")), icon = GameIcon.ROUTE)
      }
      Gap(10)
      NewListForm(spec)
      if (saved.places.isNotEmpty()) {
        SkinSectionTitle(spec, tr("Recently saved"))
        WorldPanel(spec, Modifier.fillMaxWidth()) {
          saved.places.sortedByDescending { it.savedAt }.take(5).forEachIndexed { i, sp ->
            if (i > 0) SkinDivider(spec)
            val place = sp.asPlace()
            SkinRow(spec, place.name, { onChoose(place) }, subtitle = saved.listsOf(sp.place).joinToString(" & ") { listTitle(it.name, it.emoji) }.ifBlank { tr("Labelled") }, icon = GameIcon.STAR_FILLED, trailing = away(place))
          }
        }
      }
    }
    is SavedPage.OneList -> {
      val list = saved.list(p.id)
      if (list == null) {
        page = SavedPage.Lists
        return
      }
      PageHeader(spec, listTitle(list.name, list.emoji)) { page = SavedPage.Lists }
      val places = saved.inList(list.id)
      WorldPanel(spec, Modifier.fillMaxWidth()) {
        if (places.isEmpty()) SkinText(tr("Nothing here yet. Tap Save on any place and pick {0}.", list.name), spec.body, 15.sp, spec.sub, Modifier.padding(16.dp), maxLines = 3)
        places.forEachIndexed { i, sp ->
          if (i > 0) SkinDivider(spec)
          val place = sp.asPlace()
          SkinRow(spec, place.name, { onChoose(place) }, subtitle = sp.note ?: place.detail, icon = if (sp.note != null) GameIcon.NOTE else list.icon, trailing = away(place))
        }
      }
      if (!list.builtIn) {
        Gap(10)
        EditListForm(spec, list) { page = SavedPage.Lists }
      }
    }
    SavedPage.Labelled -> {
      PageHeader(spec, tr("Labelled")) { page = SavedPage.Lists }
      WorldPanel(spec, Modifier.fillMaxWidth()) {
        saved.home?.let { SkinRow(spec, tr("Home"), { onChoose(it) }, subtitle = it.name, icon = GameIcon.HOME, trailing = away(it)) }
        saved.work?.let {
          if (saved.home != null) SkinDivider(spec)
          SkinRow(spec, tr("Work"), { onChoose(it) }, subtitle = it.name, icon = GameIcon.WORK, trailing = away(it))
        }
        saved.labelled.forEachIndexed { i, sp ->
          if (i > 0 || saved.home != null || saved.work != null) SkinDivider(spec)
          val place = sp.asPlace()
          SkinRow(spec, place.name, { onChoose(place) }, subtitle = place.detail, icon = GameIcon.LABEL, trailing = away(place))
        }
        if (saved.labelled.isEmpty() && saved.home == null && saved.work == null) {
          SkinText(tr("Give any place your own name from its Save button: \"Bua's home\", \"Gym\", \"The shop\"."), spec.body, 15.sp, spec.sub, Modifier.padding(16.dp), maxLines = 3)
        }
      }
    }
    SavedPage.Trips -> {
      PageHeader(spec, tr("Saved trips")) { page = SavedPage.Lists }
      var removing by remember { mutableStateOf<String?>(null) }
      WorldPanel(spec, Modifier.fillMaxWidth()) {
        if (saved.trips.isEmpty()) SkinText(tr("Save a route from its preview (the star beside Start) to start it again with one tap."), spec.body, 15.sp, spec.sub, Modifier.padding(16.dp), maxLines = 3)
        saved.trips.forEachIndexed { i, trip ->
          if (i > 0) SkinDivider(spec)
          Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
              SkinRow(
                  spec,
                  trip.title,
                  {
                    onClose()
                    AppModule.viewModel.startSavedTrip(trip)
                  },
                  subtitle = tr("{0} · saved {1}", trip.mode.label, agoText(trip.savedAt)),
                  icon = trip.mode.icon,
                  trailing = away(trip.to),
              )
            }
            Box(
                Modifier.size(48.dp).clickable(role = Role.Button) {
                  if (removing == trip.id) AppModule.saved.removeTrip(trip.id) else removing = trip.id
                }.semantics { contentDescription = if (removing == trip.id) tr("Tap again to delete {0}", trip.title) else tr("Delete {0}", trip.title) },
                contentAlignment = Alignment.Center,
            ) {
              GameIconView(GameIcon.DELETE, if (removing == trip.id) spec.accent else spec.sub, Modifier.size(20.dp))
            }
          }
        }
      }
    }
  }
}

/** A list in Saved: its picture, name and how many places. */
@Composable
private fun ListRow(spec: SkinSpec, list: SavedList, places: Int, onClick: () -> Unit) {
  SkinRow(spec, list.name, onClick, subtitle = tr("Private · {0}", count(places, "place")), icon = list.icon)
}

@Composable
private fun PlaceTile(spec: SkinSpec, title: String, sub: String, icon: GameIcon, modifier: Modifier, subLines: Int = 1, onClick: () -> Unit) {
  Row(modifier.heightIn(min = 72.dp).instrument(spec, inset = true).clickable(onClick = onClick).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
    GameIconView(icon, spec.accent, Modifier.size(24.dp))
    Spacer(Modifier.width(10.dp))
    Column {
      SkinText(spec.title(title), spec.title, spec.titleSize(17.sp, 18.sp), spec.fg, spacing = spec.titleSpacing)
      SkinText(sub, spec.body, 13.sp, spec.sub, maxLines = subLines)
    }
  }
}

/** A sub-page's title with a way back to the lists. */
@Composable
private fun PageHeader(spec: SkinSpec, title: String, onBack: () -> Unit) {
  Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    WorldAction(spec, GameIcon.BACK, tr("Back to lists"), onBack)
    Spacer(Modifier.width(8.dp))
    SkinText(spec.title(title), spec.title, spec.titleSize(if (spec.vi) 24.sp else 21.sp, 23.sp), spec.fg, Modifier.sectionHeading(), spacing = spec.titleSpacing)
  }
}

/** New list: a name and one of the world's icons for it. */
@Composable
private fun NewListForm(spec: SkinSpec) {
  var open by remember { mutableStateOf(false) }
  var name by remember { mutableStateOf("") }
  var icon by remember { mutableStateOf(GameIcon.LIST) }
  if (!open) {
    SkinSecondaryButton(spec, tr("New list"), { open = true }, Modifier.fillMaxWidth(), GameIcon.LIST)
    return
  }
  WorldPanel(spec, Modifier.fillMaxWidth()) {
    Column(Modifier.padding(14.dp)) {
      SkinText(spec.title(tr("New list")), spec.title, spec.titleSize(18.sp, 20.sp), spec.fg, spacing = spec.titleSpacing)
      Gap(8)
      SkinField(spec, name, { name = it }, tr("Name, e.g. Food or Parking"))
      Gap(8)
      IconPicker(spec, LIST_ICONS, icon) { icon = it }
      Gap(10)
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SkinSecondaryButton(spec, tr("Cancel"), { open = false })
        SkinPrimaryButton(
            spec,
            tr("Create"),
            {
              if (name.isNotBlank()) {
                AppModule.saved.createList(name, icon.name)
                name = ""
                icon = GameIcon.LIST
                open = false
              }
            },
            Modifier.weight(1f),
        )
      }
    }
  }
}

/** Rename one of your lists, change its icon, or delete it (two taps). */
@Composable
private fun EditListForm(spec: SkinSpec, list: SavedList, onDeleted: () -> Unit) {
  var name by remember(list.id) { mutableStateOf(list.name) }
  var icon by remember(list.id) { mutableStateOf(list.icon) }
  var deleting by remember { mutableStateOf(false) }
  WorldPanel(spec, Modifier.fillMaxWidth()) {
    Column(Modifier.padding(14.dp)) {
      SkinField(spec, name, { name = it }, tr("List name"))
      Gap(8)
      IconPicker(spec, LIST_ICONS, icon) { icon = it }
      Gap(10)
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SkinSecondaryButton(
            spec,
            if (deleting) tr("Tap again") else tr("Delete list"),
            {
              if (deleting) {
                AppModule.saved.deleteList(list.id)
                onDeleted()
              } else deleting = true
            },
            icon = GameIcon.DELETE,
        )
        SkinPrimaryButton(spec, tr("Save"), { if (name.isNotBlank()) AppModule.saved.editList(list.id, name, icon.name) }, Modifier.weight(1f), GameIcon.EDIT)
      }
    }
  }
}

/** Maps history: searches, places looked at and directions, newest first; remove one, or all. */
@Composable
private fun HistoryTab(spec: SkinSpec, here: GeographicCoordinate?, onChoose: (Place) -> Unit, onSearch: (String) -> Unit) {
  val entries by AppModule.history.entries.collectAsState()
  val keeping by AppModule.prefs.keepHistory.collectAsState()
  var filter by rememberSaveable { mutableStateOf<HistoryKind?>(null) }
  var clearing by remember { mutableStateOf(false) }
  val filters = listOf<HistoryKind?>(null) + HistoryKind.entries
  ChoiceRow(spec, filters, filter, { if (it == null) tr("All") else if (it == HistoryKind.DIRECTIONS) tr("Directions") else it.label }, { filter = it })
  Gap(10)
  if (!keeping) SkinHelp(spec, tr("History isn't being kept. Turn it on in Settings > Privacy > Keep search history."))
  val shown = entries.filter { filter == null || it.kind == filter }
  WorldPanel(spec, Modifier.fillMaxWidth()) {
    if (shown.isEmpty()) SkinText(tr("Nothing here yet. Searches, places you look at and places you get directions to show up here."), spec.body, 15.sp, spec.sub, Modifier.padding(16.dp), maxLines = 3)
    shown.take(120).forEachIndexed { i, e ->
      if (i > 0) SkinDivider(spec)
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
          val place = e.place
          SkinRow(
              spec,
              e.text,
              { if (place != null) onChoose(place) else onSearch(e.text) },
              subtitle = "${e.kind.label} ${agoText(e.at)}",
              icon = when (e.kind) { HistoryKind.SEARCHED -> GameIcon.SEARCH; HistoryKind.VIEWED -> GameIcon.PIN; HistoryKind.DIRECTIONS -> GameIcon.ROUTE },
              trailing = place?.let { p -> here?.let { formatDistance(distanceMeters(it, p.coordinate)) } },
          )
        }
        WorldAction(spec, GameIcon.CLOSE, tr("Remove from history"), { AppModule.history.remove(e) })
      }
    }
  }
  if (entries.isNotEmpty()) {
    Gap(10)
    SkinSecondaryButton(
        spec,
        if (clearing) tr("Tap again to clear all history") else tr("Clear all history"),
        {
          if (clearing) {
            AppModule.history.clear()
            clearing = false
          } else clearing = true
        },
        Modifier.fillMaxWidth(),
        GameIcon.DELETE,
    )
  }
}
