package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.tr
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.Observer
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.HazardAhead
import com.thealgothrim.overworld.OverworldViewModel
import com.thealgothrim.overworld.RouteExtras
import com.thealgothrim.overworld.RoutePreview
import com.thealgothrim.overworld.search.Nearby
import com.thealgothrim.overworld.search.Place
import com.thealgothrim.overworld.theme.MapTime
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.theme.THEMES
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.SkinChip
import com.thealgothrim.overworld.ui.skin.SkinDivider
import com.thealgothrim.overworld.ui.skin.SkinPrimaryButton
import com.thealgothrim.overworld.ui.skin.SkinSecondaryButton
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinFitText
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.icon
import com.thealgothrim.overworld.ui.skin.spec
import com.thealgothrim.overworld.prefs.GuidanceVolume
import com.thealgothrim.overworld.prefs.VoiceLevel

/** Whether Android Auto is showing the app on a car screen right now. */
@Composable
fun rememberCarProjecting(): Boolean {
  val context = LocalContext.current
  var projecting by remember { mutableStateOf(false) }
  DisposableEffect(context) {
    val type = CarConnection(context).type
    val watch = Observer<Int> { projecting = it == CarConnection.CONNECTION_TYPE_PROJECTION }
    type.observeForever(watch)
    onDispose { type.removeObserver(watch) }
  }
  return projecting || CarRemote.forced
}

/** Debug builds can show the remote without a car (DebugDriveReceiver's DEBUG_REMOTE). */
object CarRemote {
  var forced by mutableStateOf(false)
}

/**
 * The phone while Android Auto is on: a remote for the car screen instead of a second map, like
 * Google Maps does, with more in it. Where to (search, Home, Work, saved, nearby), the route preview
 * with Start, the trip (turn, time left, End, voice, a stop on the way), and the car screen's own
 * settings, all a thumb away from the dashboard mount. Dressed in the car's theme. "Phone map"
 * brings the map back for a passenger.
 */
@Composable
fun RemoteScreen(viewModel: OverworldViewModel, onShowMap: () -> Unit) {
  val store = AppModule.themeStore
  val theme by store.carTheme.collectAsState()
  val spec = theme.spec
  val variant by viewModel.carMapVariant.collectAsState()
  val uiState by viewModel.navigationUiState.collectAsState()
  val planner by viewModel.planner.collectAsState()
  val saved by AppModule.saved.state.collectAsState()
  val extras by viewModel.extras.collectAsState()
  val testDrive by viewModel.testDrive.collectAsState()
  val navigating = uiState.isNavigating()
  val here = uiState.location?.coordinates
  val focus = LocalFocusManager.current
  var searchOpen by remember { mutableStateOf(false) }
  val stop by viewModel.stop.collectAsState()
  var added by remember { mutableStateOf<String?>(null) }
  // The phone's whole Settings over the remote, without leaving it for the phone map.
  var settingsOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }

  fun closeSearch() {
    focus.clearFocus()
    searchOpen = false
    viewModel.onQueryChange("")
  }
  BackHandler(!searchOpen && planner.preview == null && planner.destination != null) { viewModel.clearDestination() }
  BackHandler(!searchOpen && planner.preview != null) { viewModel.cancelPreview() }
  BackHandler(searchOpen) { closeSearch() }
  BackHandler(settingsOpen) { settingsOpen = false }

  // A pick: on a trip it becomes a stop on the way, otherwise the place card with Directions.
  val pick: (Place) -> Unit = { place ->
    closeSearch()
    if (navigating) {
      added = tr("Adding {0}…", place.name)
      viewModel.addStop(place) { ok -> added = if (ok) tr("Stop added: {0}", place.name) else tr("Couldn't route via {0}", place.name) }
    } else viewModel.choose(place)
  }

  // Painted in the car's world and time of day, which can differ from the phone's map.
  StatusBars.Over(darkBehind = theme.isDark(variant))
  Box(Modifier.fillMaxSize().background(theme.pageFor(variant))) {
    Column(
        Modifier.fillMaxSize()
            // Hidden under Settings (its frame is see-through in some worlds), kept so its scroll stays.
            .graphicsLayer { alpha = if (settingsOpen) 0f else 1f }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Header(spec, theme, onShowMap)
      when {
        navigating -> Trip(
            spec, uiState, extras, viewModel.remainingSeconds(uiState, extras), viewModel.hazardAhead(uiState, extras), viewModel::toggleMute, { viewModel.endTrip("ended on the car remote") },
            stop = stop?.name,
            onSkipStop = { viewModel.skipStop { ok -> added = if (ok) tr("Stop skipped") else tr("Couldn't skip the stop") } },
        )
        planner.preview != null -> Preview(spec, planner.preview!!, extras, testDrive, viewModel::cancelPreview, { viewModel.startPreview("on the phone's car remote") })
      }

      if (planner.preview == null) {
        SearchBar(
            spec = spec,
            query = planner.query,
            placeName = planner.destination?.name.takeIf { !searchOpen && !navigating },
            open = searchOpen,
            searching = planner.searching,
            onOpen = { searchOpen = true },
            onBack = ::closeSearch,
            onQuery = viewModel::onQueryChange,
            onSubmit = { AppModule.history.searched(it) },
            onClear = { if (searchOpen) viewModel.onQueryChange("") else viewModel.clearDestination() },
            modifier = Modifier.fillMaxWidth(),
            // On a trip a pick here is a stop on the way: say so before the bar is opened.
            hint = if (navigating) tr("Add a stop on the way") else tr("Search here"),
        )
        if (searchOpen) {
          WorldPanel(spec, Modifier.fillMaxWidth()) {
            if (planner.query.isBlank() && planner.nearby == null) SavedList(spec, saved, here, if (navigating) tr("Pick a place to stop at on the way.") else null, pick, onQuery = viewModel::onQueryChange)
            else SearchResults(spec, planner, here, pick)
          }
        } else {
          Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!navigating) {
              saved.home?.let { home -> SkinChip(spec, tr("Home"), GameIcon.HOME) { pick(home) } }
              saved.work?.let { work -> SkinChip(spec, tr("Work"), GameIcon.WORK) { pick(work) } }
              SkinChip(spec, tr("Saved"), GameIcon.STAR) { searchOpen = true }
            }
            // On a trip these look along the rest of the route, and a pick becomes a stop.
            Nearby.shown().forEach { kind ->
              SkinChip(spec, kind.label, kind.icon) {
                searchOpen = true
                viewModel.searchNearby(kind)
              }
            }
          }
          (added?.takeIf { navigating } ?: planner.error)?.let { note ->
            WorldPanel(spec, Modifier.fillMaxWidth()) { SkinText(note, spec.body, 15.sp, spec.accentText, Modifier.padding(14.dp), maxLines = 3) }
          }
          // The remote plans the car's trips: always a car's route.
          planner.destination?.takeIf { !navigating }?.let { PlaceSheet(spec, it, planner, saved, here, { viewModel.directions(com.thealgothrim.overworld.routing.TravelMode.CAR) }, embedded = true) }
        }
      }

      if (!searchOpen) {
        CarScreenSettings(spec, theme)
        DrivingSettings(spec, uiState) { settingsOpen = true }
      }
      Spacer(Modifier.height(8.dp))
    }
    if (settingsOpen) {
      SettingsScreen(
          theme = theme,
          uiState = uiState,
          testDrive = testDrive,
          saved = saved,
          onTestDrive = viewModel::setTestDrive,
          onMute = viewModel::toggleMute,
          onClose = { settingsOpen = false },
          carOn = true,
      )
    }
  }
}

/**
 * What's asked for on the road besides the car's look: the voice, how routes go, the units, the
 * phone-locked setup. Before, only the car's map settings were here and everything else meant
 * leaving the remote for the phone map. "All settings" opens the rest over the remote.
 */
@Composable
private fun DrivingSettings(spec: SkinSpec, uiState: NavigationUiState, onAll: () -> Unit) {
  val prefs = AppModule.prefs
  val vm = AppModule.viewModel
  val beep by vm.cameraBeep.collectAsState()
  val muted = uiState.isMuted ?: AppModule.ttsObserver.isMuted
  val volume by prefs.volume.collectAsState()
  val avoidTolls by prefs.avoidTolls.collectAsState()
  val avoidHighways by prefs.avoidHighways.collectAsState()
  val avoidFerries by prefs.avoidFerries.collectAsState()
  val fuelSaver by prefs.fuelSaver.collectAsState()
  val useGoogle by AppModule.themeStore.useGoogle.collectAsState()
  val units by prefs.units.collectAsState()
  val (lockedReady, setUpLocked) = com.thealgothrim.overworld.rememberLockedPhoneSetup()
  val level = when { !muted -> VoiceLevel.ON; beep -> VoiceLevel.ALERTS; else -> VoiceLevel.MUTED }
  WorldPanel(spec, Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
      SkinText(spec.title(tr("Driving")), spec.title, spec.titleSize(if (spec.vi) 22.sp else 20.sp, 24.sp), spec.fg, spacing = spec.titleSpacing)
      Spacer(Modifier.height(10.dp))
      SkinText(tr("Spoken directions"), spec.body, 15.sp, spec.sub)
      Spacer(Modifier.height(6.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        VoiceLevel.entries.forEach { l ->
          ChoiceChip(spec, l.label, l == level, {
            val wantVoice = l == VoiceLevel.ON
            if (wantVoice == muted) vm.toggleMute()
            vm.setAlertSounds(l != VoiceLevel.MUTED)
          }, Modifier.weight(1f))
        }
      }
      Spacer(Modifier.height(10.dp))
      SkinText(tr("Guidance volume"), spec.body, 15.sp, spec.sub)
      Spacer(Modifier.height(6.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GuidanceVolume.entries.forEach { v -> ChoiceChip(spec, v.label, v == volume, { prefs.setVolume(v) }, Modifier.weight(1f)) }
      }
      Spacer(Modifier.height(10.dp))
      SkinText(tr("Routes keep off, unless there's no other way"), spec.body, 15.sp, spec.sub, maxLines = 2)
      Spacer(Modifier.height(6.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ChoiceChip(spec, tr("No tolls"), avoidTolls, { prefs.setAvoidTolls(!avoidTolls) }, Modifier.weight(1f))
        ChoiceChip(spec, tr("No highways"), avoidHighways, { prefs.setAvoidHighways(!avoidHighways) }, Modifier.weight(1f))
        ChoiceChip(spec, tr("No ferries"), avoidFerries, { prefs.setAvoidFerries(!avoidFerries) }, Modifier.weight(1f))
      }
      Spacer(Modifier.height(4.dp))
      ToggleRow(spec, tr("Fuel-efficient routes"), tr("Of two routes about as quick, the shorter one."), checked = fuelSaver) { prefs.setFuelSaver(!fuelSaver) }
      SkinDivider(spec)
      ToggleRow(spec, tr("Google routes and search"), if (useGoogle) tr("Google's routes and traffic times, on the game map.") else tr("Only open map data."), checked = useGoogle) {
        AppModule.themeStore.setUseGoogle(!useGoogle)
      }
      SkinDivider(spec)
      Spacer(Modifier.height(8.dp))
      SkinText(tr("Distance units"), spec.body, 15.sp, spec.sub)
      Spacer(Modifier.height(6.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        com.thealgothrim.overworld.prefs.Units.entries.forEach { u ->
          ChoiceChip(spec, if (u == com.thealgothrim.overworld.prefs.Units.AUTO) tr("Auto ({0})", if (u.miles) "mi" else "km") else u.label, u == units, { prefs.setUnits(u) }, Modifier.weight(1f))
        }
      }
      Spacer(Modifier.height(4.dp))
      ToggleRow(
          spec, tr("Phone locked"),
          if (lockedReady) tr("Keeps navigating with the phone locked or in a pocket.") else tr("Tap to let the trip go on with the phone locked."),
          checked = lockedReady,
      ) { setUpLocked() }
      Spacer(Modifier.height(10.dp))
      SkinSecondaryButton(spec, tr("All settings"), onAll, Modifier.fillMaxWidth(), GameIcon.SETTINGS)
    }
  }
}

@Composable
private fun Header(spec: SkinSpec, theme: OverworldTheme, onShowMap: () -> Unit) {
  // In a panel: the page is the map's ground colour, pale in GTA VI's day and Red Dead's paper.
  Column(Modifier.fillMaxWidth().instrument(spec).padding(horizontal = 16.dp, vertical = 12.dp)) {
    SectionLabel(spec, theme.name, Modifier.padding(bottom = 6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
      // Red Dead's wide type cut it to "CAR REM…" beside the button (8 Nov sweep): it steps down instead.
      SkinFitText(spec.title(tr("Car remote")), spec.title, spec.titleSize(if (spec.vi) 28.sp else 26.sp, 30.sp), spec.fg, Modifier.weight(1f), spacing = spec.titleSpacing, minSize = 18.sp)
      Spacer(Modifier.width(10.dp))
      SkinSecondaryButton(spec, tr("Phone map"), onShowMap, icon = GameIcon.LAYERS)
    }
    // Android for Cars rule VI-1: the phone is looked at only when it's safe. Its own full-width
    // line, so it's never cut short.
    SkinText(tr("Android Auto is on. Only look at your phone when it's safe."), spec.body, 14.sp, spec.sub, Modifier.padding(top = 4.dp), maxLines = 3)
  }
}

@Composable
private fun Trip(
    spec: SkinSpec,
    uiState: NavigationUiState,
    extras: RouteExtras,
    remaining: Double?,
    hazard: HazardAhead?,
    onMute: () -> Unit,
    onEnd: () -> Unit,
    /** The stop added on the way, if one is still ahead, and how to drop it. */
    stop: String? = null,
    onSkipStop: () -> Unit = {},
) {
  TurnBanner(spec, uiState, hazard)
  WorldPanel(spec, Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
      remaining?.let { seconds ->
        TripMetrics(spec, seconds, uiState.progress?.distanceRemaining, extras.eta)
        SkinText(listOfNotNull(tr("Arrive at {0}", arrivalClock(seconds)), trafficNote(extras.eta)).joinToString("  ·  "), spec.body, 14.sp, spec.sub, Modifier.padding(top = 2.dp))
      }
      Spacer(Modifier.height(14.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SkinPrimaryButton(spec, tr("End trip"), onEnd, Modifier.weight(1f), GameIcon.CLOSE)
        val muted = uiState.isMuted == true
        SkinSecondaryButton(spec, if (muted) tr("Voice off") else tr("Voice on"), onMute, icon = if (muted) GameIcon.SOUND_OFF else GameIcon.SOUND_ON)
      }
      stop?.let {
        Spacer(Modifier.height(10.dp))
        SkinSecondaryButton(spec, tr("Skip stop: {0}", it), onSkipStop, Modifier.fillMaxWidth(), icon = GameIcon.CLOSE)
      }
    }
  }
}

@Composable
private fun Preview(spec: SkinSpec, preview: RoutePreview, extras: RouteExtras, testDrive: Boolean, onCancel: () -> Unit, onStart: () -> Unit) {
  WorldPanel(spec, Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
      SkinText(spec.title(preview.place.name), spec.title, spec.titleSize(if (spec.vi) 24.sp else 22.sp, 26.sp), spec.fg, maxLines = 2, spacing = spec.titleSpacing)
      val seconds = extras.eta?.travelSeconds ?: preview.durationSeconds
      Spacer(Modifier.height(6.dp))
      TripMetrics(spec, seconds, preview.distanceMeters, extras.eta)
      val facts = listOfNotNull(preview.via?.let { tr("via {0}", it) }, trafficNote(extras.eta), tr("on the car screen now"))
      SkinText(facts.joinToString("  ·  "), spec.body, 15.sp, spec.sub, Modifier.padding(top = 2.dp), maxLines = 2)
      Spacer(Modifier.height(14.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SkinPrimaryButton(spec, if (testDrive) tr("Start test drive") else tr("Start"), onStart, Modifier.weight(1f), GameIcon.NAVIGATE)
        SkinSecondaryButton(spec, tr("Cancel"), onCancel, icon = GameIcon.CLOSE)
      }
    }
  }
}

/** The car screen's own settings (the same ones as its Settings list), with theme cards. */
@Composable
private fun CarScreenSettings(spec: SkinSpec, theme: OverworldTheme) {
  val store = AppModule.themeStore
  val details by store.carDetails.collectAsState()
  val time by store.carMapTime.collectAsState()
  val gameHud by store.carGameHud.collectAsState()
  val camButton by store.carCamButton.collectAsState()
  val beep by AppModule.viewModel.cameraBeep.collectAsState()
  val overLimitSound by AppModule.prefs.overLimitSound.collectAsState()
  val themedLists by store.carThemedLists.collectAsState()
  val linked by store.linked.collectAsState()
  val wantedFlash by AppModule.prefs.wantedFlash.collectAsState()
  val live = AppModule.traffic.hasLiveTraffic
  WorldPanel(spec, Modifier.fillMaxWidth()) {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
      SkinText(spec.title(tr("Car screen")), spec.title, spec.titleSize(if (spec.vi) 22.sp else 20.sp, 24.sp), spec.fg, spacing = spec.titleSpacing)
      SkinText(if (linked) tr("Linked to the phone map") else tr("Car map only"), spec.body, 13.sp, spec.sub)
      Spacer(Modifier.height(12.dp))
      ThemeGrid(spec, theme.id) { store.selectCar(it) }
      Spacer(Modifier.height(8.dp))
      ToggleRow(
          spec, tr("Same settings in the car"),
          if (linked) tr("The world, time of day and map layers change on the phone too.") else tr("The car keeps its own world, time of day and map layers."),
          checked = linked,
      ) { store.setLinked(!linked) }
      if (theme.timeOfDay) {
        Spacer(Modifier.height(14.dp))
        SkinText(tr("Time of day. Auto follows the car's day and night."), spec.body, 15.sp, spec.sub, maxLines = 2)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          MapTime.entries.forEach { t ->
            if (t == time) SkinPrimaryButton(spec, t.label, {}, Modifier.weight(1f))
            else SkinSecondaryButton(spec, t.label, { store.setCarMapTime(t) }, Modifier.weight(1f))
          }
        }
      }
      // The route's colour for the car's world, as Settings > Display has it (missed here till 0.7.2).
      val looks = store.routeLooks(theme)
      if (looks.size > 1) {
        store.routeColourChanged.collectAsState().value
        Spacer(Modifier.height(14.dp))
        SkinText(tr("Route colour"), spec.body, 15.sp, spec.sub)
        Spacer(Modifier.height(6.dp))
        RouteSwatches(spec, looks, store.routeColourOf(theme), compact = true) { store.setRouteColour(theme, it) }
      }
      Spacer(Modifier.height(8.dp))
      ToggleRow(spec, tr("Place icons"), tr("Shops, food and petrol on the car's map."), checked = details.placeIcons) {
        store.setCarDetails(details.copy(placeIcons = !details.placeIcons))
      }
      SkinDivider(spec)
      ToggleRow(spec, tr("Place names"), tr("Towns, cities and areas by name."), checked = details.placeNames) {
        store.setCarDetails(details.copy(placeNames = !details.placeNames))
      }
      SkinDivider(spec)
      ToggleRow(
          spec, tr("Traffic on every road"),
          if (live) tr("Your route always shows its own.") else tr("Needs Google routes and search on."),
          checked = details.traffic && live, enabled = live,
      ) { store.setCarDetails(details.copy(traffic = !details.traffic)) }
      SkinDivider(spec)
      ToggleRow(spec, tr("Traffic lights"), tr("Signals along your route."), checked = details.signals) { store.setCarDetails(details.copy(signals = !details.signals)) }
      SkinDivider(spec)
      ToggleRow(spec, tr("North marker"), tr("The N at the edge of the car's map."), checked = details.north) { store.setCarDetails(details.copy(north = !details.north)) }
      if (AppModule.traffic.hasIncidents) {
        SkinDivider(spec)
        ToggleRow(spec, tr("Incidents"), tr("Accidents, works and closures, with alerts."), checked = details.incidents) {
          store.setCarDetails(details.copy(incidents = !details.incidents))
        }
      }
      if (theme.buildings3d) {
        SkinDivider(spec)
        ToggleRow(spec, tr("3D buildings"), tr("Off lays them flat."), checked = details.buildings3d) { store.setCarDetails(details.copy(buildings3d = !details.buildings3d)) }
      }
      // The old game HUD and Overworld's own car lists exist only in test builds; Play builds keep
      // Android Auto's own cards and lists (its rule NF-2).
      if (store.carGameHudAllowed) {
        SkinDivider(spec)
        ToggleRow(spec, tr("Game HUD"), tr("Turn, time and street in the game's style. Off uses Android Auto's cards."), checked = gameHud) { store.setCarGameHud(!gameHud) }
      }
      SkinDivider(spec)
      ToggleRow(spec, tr("Camera beep"), tr("Two notes as a speed camera comes within 500 m."), checked = beep) { AppModule.viewModel.setCameraBeep(!beep) }
      SkinDivider(spec)
      ToggleRow(spec, tr("Over-limit sound"), tr("Three low notes when you go over the road's limit on a trip, as your speed turns red."), checked = overLimitSound) { AppModule.viewModel.setOverLimitSound(!overLimitSound) }
      SkinDivider(spec)
      ToggleRow(spec, tr("+ Cam button"), tr("On a trip, a button up top marks a speed camera as you pass it."), checked = camButton) { store.setCarCamButton(!camButton) }
      SkinDivider(spec)
      ToggleRow(spec, tr("Wanted flash"), tr("GTA V and VI: pass a camera over the limit and the map flashes red and blue."), checked = wantedFlash) { AppModule.prefs.setWantedFlash(!wantedFlash) }
      if (store.carGameHudAllowed) {
        SkinDivider(spec)
        ToggleRow(
            spec, tr("Themed car lists"),
            tr("Settings, Saved and Nearby in the game's look over the map. Off uses Android Auto's plain lists."),
            checked = themedLists,
        ) { store.setCarThemedLists(!themedLists) }
      }
    }
  }
}
