package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.tr
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.PlannerState
import com.thealgothrim.overworld.map.PARKED_NAME
import com.thealgothrim.overworld.search.HistoryKind
import com.thealgothrim.overworld.search.Nearby
import com.thealgothrim.overworld.search.Place
import com.thealgothrim.overworld.search.SavedState
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.GameIconView
import com.thealgothrim.overworld.ui.skin.SkinChip
import com.thealgothrim.overworld.ui.skin.SkinDivider
import com.thealgothrim.overworld.ui.skin.SkinRecenterButton
import com.thealgothrim.overworld.ui.skin.SkinRoundButton
import com.thealgothrim.overworld.ui.skin.SkinRow
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.icon
import com.thealgothrim.overworld.ui.skin.puck
import uniffi.ferrostar.GeographicCoordinate

/**
 * Not navigating: search bar with You and Settings (top), shortcut chips, compass and locate
 * buttons (right), and a place sheet with Directions and Save (bottom). Same placement as Google
 * Maps; You stands where Google puts your picture.
 */
@Composable
fun BoxScope.BrowseLayer(
    spec: SkinSpec,
    planner: PlannerState,
    saved: SavedState,
    here: GeographicCoordinate?,
    searchOpen: Boolean,
    onSearchOpen: (Boolean) -> Unit,
    rotated: Boolean,
    onQuery: (String) -> Unit,
    onNearby: (Nearby) -> Unit,
    onChoose: (Place) -> Unit,
    onClear: () -> Unit,
    onDirections: () -> Unit,
    onSettings: () -> Unit,
    onLayers: () -> Unit,
    onLocate: () -> Unit,
    /** The map Index: every place on screen by kind (Red Dead's Index, GTA V's pause-map legend). */
    onIndex: () -> Unit = {},
    /** You: saved lists, Timeline and history (his pick, 8 Nov: a button beside Settings). */
    onYou: (() -> Unit)? = null,
    /** The map turns with the phone (locate tapped twice): the locate button shows the arrow. */
    compass: Boolean = false,
    /** The map follows the arrow; moved away, locate becomes the player's marker to come back to. */
    following: Boolean = true,
    onNorthUp: () -> Unit,
    mapArea: String? = null,
    metresPerDp: Double? = null,
    /** The empty search bar's words (see SearchBar). */
    searchHint: String = tr("Search here"),
    /** The note over the saved list ("Home isn't set yet..."), kept by the screen so You can set it too. */
    shortcutHint: String? = null,
    onShortcutHint: ((String?) -> Unit)? = null,
) {
  val focus = LocalFocusManager.current
  val destination = planner.destination
  var localHint by remember { mutableStateOf<String?>(null) }
  val note = if (onShortcutHint != null) shortcutHint else localHint

  fun openSaved(hint: String? = null) {
    if (onShortcutHint != null) onShortcutHint(hint) else localHint = hint
    onSearchOpen(true)
  }

  // ---- top: search bar, You and Settings, then chips or results
  Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()
      .then(if (searchOpen) Modifier.imePadding() else Modifier)
      .padding(horizontal = 12.dp, vertical = 10.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      SearchBar(
          spec = spec,
          query = planner.query,
          placeName = destination?.let { saved.savedFor(it)?.name ?: it.name }.takeIf { !searchOpen },
          open = searchOpen,
          searching = planner.searching,
          onOpen = { openSaved() },
          onBack = {
            focus.clearFocus()
            onQuery("")
            onSearchOpen(false)
          },
          onQuery = onQuery,
          onClear = {
            if (searchOpen) onQuery("") else onClear()
          },
          onSubmit = { AppModule.history.searched(it) },
          hint = searchHint,
          modifier = Modifier.weight(1f),
      )
      if (!searchOpen) {
        Spacer(Modifier.width(8.dp))
        if (onYou != null) BarButton(spec, GameIcon.PROFILE, onYou)
        Spacer(Modifier.width(8.dp))
        val update by AppModule.updates.available.collectAsState()
        val dot by AppModule.prefs.notifyUpdates.collectAsState()
        Box {
          BarButton(spec, GameIcon.SETTINGS, onSettings)
          if (update != null && dot) Box(Modifier.align(Alignment.TopEnd).size(14.dp).background(spec.accent, CircleShape).border(2.dp, Color.Black, CircleShape))
        }
      }
    }

    if (searchOpen) {
      Spacer(Modifier.height(8.dp))
      val resultsScroll = rememberScrollState()
      LaunchedEffect(planner.query, planner.nearby) { resultsScroll.scrollTo(0) }
      WorldPanel(spec, Modifier.fillMaxWidth().heightIn(max = 460.dp), raised = true) {
        Column(Modifier.verticalScroll(resultsScroll)) {
          if (planner.query.isBlank() && planner.nearby == null) {
            SavedList(spec, saved, here, note, onChoose, onQuery = onQuery, onYou = onYou)
          } else {
            SearchResults(spec, planner, here) { focus.clearFocus(); onChoose(it) }
          }
        }
      }
    } else if (destination == null) {
      Spacer(Modifier.height(10.dp))
      // To the screen's edge, past the column's 12 dp, so the last chip in view is cut by the screen
      // (slide for more, as in Google Maps), not by the margin ("SAV" in Red Dead; review, 5 Dec).
      Row(
          Modifier.bleed(12.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        SkinChip(spec, tr("Home"), GameIcon.HOME) {
          saved.home?.let(onChoose) ?: openSaved(HOME_NOT_SET)
        }
        SkinChip(spec, tr("Work"), GameIcon.WORK) {
          saved.work?.let(onChoose) ?: openSaved(WORK_NOT_SET)
        }
        // The parked car, once saved: one tap to its card.
        saved.parking?.let { p -> SkinChip(spec, tr("My car"), GameIcon.PARKING) { onChoose(Place(PARKED_NAME, p.near ?: "", p.at)) } }
        if (onYou != null) SkinChip(spec, tr("Saved"), GameIcon.STAR, onYou)
        // Nearby in an emergency, closest first: fuel (or chargers), food, parking, toilets, hospitals, hotels.
        Nearby.shown().forEach { kind -> SkinChip(spec, kind.label, kind.icon) { onNearby(kind) } }
      }
      planner.error?.let {
        Spacer(Modifier.height(8.dp))
        WorldPanel(spec, Modifier.fillMaxWidth()) { SkinText(it, spec.body, 15.sp, spec.fg, Modifier.padding(14.dp), maxLines = 3) }
      }
    }

    // Right column under the search bar, like Google Maps: layers, then the compass when rotated.
    if (!searchOpen) {
      Spacer(Modifier.height(10.dp))
      MapTools(spec, Modifier.align(Alignment.End)) {
        MapTool(spec, GameIcon.LAYERS, tr("Map layers"), onLayers, first = true)
        MapTool(spec, GameIcon.LIST, tr("Map index"), onIndex)
        if (rotated) MapTool(spec, GameIcon.NORTH, tr("North up"), onNorthUp)
      }
    }
  }

  // ---- bottom: locate button, then the place sheet
  if (!searchOpen) {
    // The sheet stops below the search bar and the map tools, so a tall card (the save panel,
    // big text) scrolls instead of pushing the locate button up over them.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
    val sheetMax = (maxHeight - (if (rotated) 350.dp else 300.dp)).coerceAtLeast(220.dp)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
      // The corner box and the locate button share a bottom edge; the map credit runs under both.
      Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.Bottom) {
        Box(Modifier.weight(1f)) {
          if (!spec.rdr && destination == null && metresPerDp != null) GtaMapCorner(spec, mapArea, metresPerDp)
        }
        when {
          // The Re-centre button's 52 dp, so the corner button keeps its size as it changes.
          compass -> SkinRoundButton(spec, GameIcon.NAVIGATE, tr("Stop turning the map with the phone"), onLocate, tint = spec.accent, size = 52.dp)
          following -> SkinRoundButton(spec, GameIcon.LOCATE, tr("Turn the map with the phone"), onLocate, tint = spec.accent, size = 52.dp)
          else -> SkinRecenterButton(spec, onLocate)
        }
      }
      MapCredit(spec, Modifier.align(Alignment.Start).padding(start = 12.dp, bottom = 8.dp))
      if (destination != null) {
        PlaceSheet(spec, destination, planner, saved, here, onDirections, modifier = Modifier.heightIn(max = sheetMax))
      }
    }
    }
  }
}

/**
 * You: a person, where Google puts your profile picture. It was the player's own marker, but the
 * re-centre button wears that, and the two read as one button twice (13 Nov).
 */
@Composable
private fun BarButton(spec: SkinSpec, icon: GameIcon, onClick: () -> Unit) {
  val press = com.thealgothrim.overworld.ui.rememberPress(0.92f)
  Box(
      Modifier.pressScale(press).size(54.dp).instrument(spec)
          .semantics { contentDescription = if (icon == GameIcon.PROFILE) tr("You") else tr("Settings") }
          .clickable(interactionSource = press.source, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick),
      contentAlignment = Alignment.Center,
  ) {
    GameIconView(icon, spec.fg, Modifier.size(26.dp))
  }
}

/** Search or Nearby results, best first, or why there are none. */
@Composable
internal fun SearchResults(spec: SkinSpec, planner: PlannerState, here: GeographicCoordinate?, onChoose: (Place) -> Unit) {
  val results = planner.results
  if (results.isNotEmpty()) SectionLabel(spec, planner.nearby?.label ?: tr("Results"), Modifier.padding(start = 16.dp, top = 14.dp, bottom = 8.dp))
  if (results.isEmpty()) {
    SkinText(
        when {
          planner.searching -> tr("Searching…")
          planner.nearby != null -> tr("Nothing found within 10 km.")
          else -> tr("No places found. For a place only Google Maps knows, open it there, tap Share and pick Overworld.")
        },
        spec.body, 16.sp, spec.sub, Modifier.padding(16.dp), maxLines = 6,
    )
  }
  results.forEachIndexed { i, place ->
    if (i > 0) SkinDivider(spec)
    SkinRow(
        spec,
        place.name,
        { onChoose(place) },
        // Along a trip the note ("On the way · 2.4 km ahead", "+3 min") leads; "Saved" marks your own.
        subtitle = listOfNotNull(place.note?.let { if (it == "Saved") tr(it) else it }, place.detail.takeIf { it.isNotBlank() }).joinToString("  ·  "),
        icon = if (place.note == "Saved") GameIcon.STAR_FILLED else planner.nearby?.icon ?: GameIcon.PIN,
        highlighted = i == 0,
        trailing = here?.let { formatDistance(distanceMeters(it, place.coordinate)) },
    )
  }
}

@Composable
internal fun SearchBar(
    spec: SkinSpec,
    query: String,
    placeName: String?,
    open: Boolean,
    searching: Boolean,
    onOpen: () -> Unit,
    onBack: () -> Unit,
    onQuery: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    /** The keyboard's search key: the query goes into history. */
    onSubmit: (String) -> Unit = {},
    /** The greyed words in the empty bar: "Add a stop on the way" when a pick becomes a stop. */
    hint: String = tr("Search here"),
    /** Opens ready to type. Not for a tap on Petrol or Food: the keyboard covered the list. */
    typing: Boolean = true,
) {
  val focus = LocalFocusManager.current
  val focusRequester = remember { FocusRequester() }
  LaunchedEffect(open) { if (open && typing) runCatching { focusRequester.requestFocus() } }
  Row(
      modifier.heightIn(min = 54.dp).instrument(spec).padding(horizontal = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    if (open) {
      WorldAction(spec, GameIcon.BACK, tr("Close search"), onBack)
      BasicTextField(
          value = query,
          onValueChange = onQuery,
          singleLine = true,
          textStyle = TextStyle(color = spec.fg, fontFamily = spec.body, fontSize = 17.sp),
          cursorBrush = SolidColor(spec.accent),
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
          keyboardActions = KeyboardActions(onSearch = { onSubmit(query); focus.clearFocus() }),
          modifier = Modifier.weight(1f).focusRequester(focusRequester).semantics { contentDescription = hint },
          decorationBox = { inner ->
            if (query.isEmpty()) SkinText(hint, spec.body, 17.sp, spec.sub)
            inner()
          },
      )
      if (searching) SkinText("…", spec.body, 17.sp, spec.sub, Modifier.padding(end = 6.dp))
    } else {
      Row(Modifier.weight(1f).heightIn(min = 50.dp).clickable(onClickLabel = tr("Search"), onClick = onOpen)
          .padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        GameIconView(GameIcon.SEARCH, spec.fg, Modifier.size(23.dp))
        Spacer(Modifier.width(10.dp))
        SkinText(placeName ?: hint, spec.body, 17.sp, if (placeName != null) spec.fg else spec.sub)
      }
    }
    if ((open && query.isNotEmpty()) || (!open && placeName != null)) {
      WorldAction(spec, GameIcon.CLOSE, if (open) tr("Clear search") else tr("Dismiss place"), onClear)
    }
  }
}

/**
 * The empty search box: Home, Work and the parked car, then recent searches and places from Maps
 * history (a search fills the box again), and a way into everything saved.
 */
@Composable
internal fun SavedList(
    spec: SkinSpec,
    saved: SavedState,
    here: GeographicCoordinate?,
    hint: String?,
    onChoose: (Place) -> Unit,
    onQuery: (String) -> Unit,
    onYou: (() -> Unit)? = null,
) {
  fun away(p: Place) = here?.let { formatDistance(distanceMeters(it, p.coordinate)) }
  hint?.let { SkinText(it, spec.body, 15.sp, spec.good, Modifier.padding(14.dp), maxLines = 3) }
  var rows = 0
  saved.home?.let {
    SkinRow(spec, tr("Home"), { onChoose(it) }, subtitle = it.name, icon = GameIcon.HOME, trailing = away(it))
    rows++
  }
  saved.work?.let {
    if (rows > 0) SkinDivider(spec)
    SkinRow(spec, tr("Work"), { onChoose(it) }, subtitle = it.name, icon = GameIcon.WORK, trailing = away(it))
    rows++
  }
  val parking = saved.parking
  if (parking != null) {
    if (rows > 0) SkinDivider(spec)
    val car = Place(PARKED_NAME, parking.near ?: "", parking.at)
    SkinRow(spec, PARKED_NAME, { onChoose(car) }, subtitle = tr("Saved {0}{1}", agoText(parking.savedAt), parking.near?.let { tr(" · near {0}", it) } ?: ""), icon = GameIcon.PARKING, trailing = away(car))
    rows++
  } else if (here != null) {
    if (rows > 0) SkinDivider(spec)
    SkinRow(spec, tr("Save parking here"), { AppModule.viewModel.saveParking(here) }, subtitle = tr("Find your car again later"), icon = GameIcon.PARKING)
    rows++
  }
  // The remote and add-stop picker stay in the trip instead of opening the You menu.
  if (onYou == null && saved.places.isNotEmpty()) {
    val shortcuts = remember(saved.places, saved.home, saved.work) {
      saved.starred.filter { it.coordinate != saved.home?.coordinate && it.coordinate != saved.work?.coordinate }.take(5)
    }
    if (shortcuts.isNotEmpty()) {
      SectionLabel(spec, tr("Saved"), Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp))
      shortcuts.forEachIndexed { i, place ->
        if (i > 0) SkinDivider(spec)
        SkinRow(spec, place.name, { onChoose(place) }, subtitle = place.detail, icon = GameIcon.STAR_FILLED, trailing = away(place))
      }
      rows += shortcuts.size
    }
  }
  val history by AppModule.history.entries.collectAsState()
  val recent = remember(history) { AppModule.history.recentForSearch(8) }
  val recentTitle: @Composable () -> Unit = {
    SectionLabel(spec, tr("Recent"), Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp))
  }
  if (recent.isNotEmpty()) {
    recentTitle()
    recent.forEachIndexed { i, e ->
      if (i > 0) SkinDivider(spec)
      val place = e.place
      if (place == null) SkinRow(spec, e.text, { onQuery(e.text) }, subtitle = tr("Searched {0}", agoText(e.at)), icon = GameIcon.SEARCH)
      else SkinRow(spec, place.name, { onChoose(place) }, subtitle = place.detail.ifBlank { e.kind.label }, icon = if (e.kind == HistoryKind.DIRECTIONS) GameIcon.ROUTE else GameIcon.RECENT, trailing = away(place))
    }
    rows++
  } else if (saved.recents.isNotEmpty()) {
    recentTitle()
    saved.recents.forEachIndexed { i, p ->
      if (i > 0) SkinDivider(spec)
      SkinRow(spec, p.name, { onChoose(p) }, subtitle = p.detail, icon = GameIcon.RECENT, trailing = away(p))
    }
    rows++
  }
  if (onYou != null && (saved.places.isNotEmpty() || saved.trips.isNotEmpty())) {
    SkinDivider(spec)
    SkinRow(spec, tr("Your saved places"), onYou, subtitle = tr("{0} in {1}", count(saved.places.size, "place"), count(saved.lists.count { l -> saved.inList(l.id).isNotEmpty() }, "list")), icon = GameIcon.STAR_FILLED)
    rows++
  }
  if (rows == 0 && hint == null) {
    SkinText(tr("Places you save and visit show up here."), spec.body, 15.sp, spec.sub, Modifier.padding(16.dp))
  }
}

internal val HOME_NOT_SET get() = tr("Home isn't set yet. Search for it, then tap Save and choose Home.")
internal val WORK_NOT_SET get() = tr("Work isn't set yet. Search for it, then tap Save and choose Work.")
