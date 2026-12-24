package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.Lang
import com.thealgothrim.overworld.lang.trn
import com.thealgothrim.overworld.lang.tr
import com.thealgothrim.overworld.ui.skin.Shade
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.thealgothrim.overworld.ui.skin.SkinFitText
import com.thealgothrim.overworld.shownInstruction
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.thealgothrim.overworld.HazardAhead
import com.thealgothrim.overworld.RouteExtras
import com.thealgothrim.overworld.RoutePreview
import com.thealgothrim.overworld.ui.gta.Gta
import com.thealgothrim.overworld.ui.gta.GtaHudBars
import com.thealgothrim.overworld.ui.gta.GtaText
import com.thealgothrim.overworld.ui.rdr.Rdr
import com.thealgothrim.overworld.ui.rdr.RdrText
import com.thealgothrim.overworld.ui.vi.Vi
import com.thealgothrim.overworld.ui.vi.ViProgress
import com.thealgothrim.overworld.ui.vi.ViText
import com.thealgothrim.overworld.ui.vi.ViTurnRow
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.GameIconView
import com.thealgothrim.overworld.ui.skin.SkinDivider
import com.thealgothrim.overworld.ui.skin.SkinPrimaryButton
import com.thealgothrim.overworld.ui.skin.SkinRow
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinRecenterButton
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.skinPanel

// ================================================================ route preview

/** Directions preview: back and the destination on top, time, distance and Start at the bottom. */
@Composable
fun BoxScope.PreviewLayer(
    spec: SkinSpec,
    preview: RoutePreview,
    extras: RouteExtras,
    testDrive: Boolean,
    onBack: () -> Unit,
    onStart: () -> Unit,
    /** The mode on screen, and each mode's time for the tabs (Google's Car / Bike / Walk tabs). */
    mode: com.thealgothrim.overworld.routing.TravelMode = preview.mode,
    modeTimes: Map<com.thealgothrim.overworld.routing.TravelMode, Double> = emptyMap(),
    routing: Boolean = false,
    onMode: ((com.thealgothrim.overworld.routing.TravelMode) -> Unit)? = null,
    /** This route is already a saved trip: its star is lit. */
    saved: Boolean = false,
    onSaveTrip: (() -> Unit)? = null,
    /** The top card's bottom edge with its margin, px in the window: the location pill goes under it. */
    onTopCard: (Float) -> Unit = {},
) {
  @Composable
  fun RouteHeader(modifier: Modifier) {
    Column(modifier.onGloballyPositioned { onTopCard(it.boundsInRoot().bottom) }
        .entrance(rise = -16).padding(12.dp).instrument(spec)
        .padding(horizontal = 12.dp, vertical = 10.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        WorldAction(spec, GameIcon.BACK, tr("Back to place"), onBack)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
          SkinText(tr("Your location"), spec.body, 14.sp, spec.sub)
          SkinText(preview.place.name, spec.body, 18.sp, spec.fg)
        }
      }
      if (onMode != null) {
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          com.thealgothrim.overworld.routing.TravelMode.entries.forEach { m ->
            val t = modeTimes[m]
            val time =
                when {
                  // No route this way: even on the lit tab, whose sheet still shows the last route found.
                  t?.isNaN() == true -> tr("None")
                  // The lit tab says what the sheet below says: live traffic when there is some.
                  m == mode && !routing && preview.mode == m -> formatDuration(extras.eta?.travelSeconds?.takeIf { m.vehicle } ?: preview.durationSeconds)
                  m == mode && !routing -> formatDuration(t ?: preview.durationSeconds)
                  t == null -> if (m == mode) "…" else "·"
                  else -> formatDuration(t)
                }
            ChoiceChip(spec, time, m == mode, { onMode(m) }, Modifier.weight(1f).semantics { contentDescription = m.label }, when (m) { com.thealgothrim.overworld.routing.TravelMode.CAR -> GameIcon.CAR; com.thealgothrim.overworld.routing.TravelMode.BIKE -> GameIcon.BIKE; com.thealgothrim.overworld.routing.TravelMode.WALK -> GameIcon.WALK })
          }
        }
      }
    }
  }

  @Composable
  fun RouteSummary(modifier: Modifier) {
    WorldPanel(spec, modifier.entrance(rise = 40).mapSheet(spec), raised = true) {
      Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp)) {
        val walking = preview.mode == com.thealgothrim.overworld.routing.TravelMode.WALK
        // Live-traffic time when TomTom is set up, otherwise the routing engine's estimate. A walk has no traffic.
        val eta = extras.eta.takeIf { !walking }
        val seconds = eta?.travelSeconds ?: preview.durationSeconds
        TripMetrics(spec, seconds, preview.distanceMeters, eta)
        val prefs = com.thealgothrim.overworld.AppModule.prefs
        val avoiding =
            listOfNotNull(tr("tolls").takeIf { prefs.avoidTolls.value && !walking }, tr("highways").takeIf { prefs.avoidHighways.value && !walking }, tr("ferries").takeIf { prefs.avoidFerries.value })
                .takeIf { it.isNotEmpty() }
                ?.let { tr("Avoiding {0}", it.joinToString(tr(" and "))) }
        val facts =
            listOfNotNull(
                preview.via?.let { tr("via {0}", it) },
                avoiding,
                trafficNote(eta),
                extras.lightsOnRoute.takeIf { it > 0 && !walking }?.let { trn(it, "{0} traffic light", "{0} traffic lights") },
                extras.markedIncidents.size.takeIf { it > 0 && !walking }?.let { trn(it, "{0} incident on route", "{0} incidents on route") },
            )
        if (facts.isNotEmpty()) SkinText(facts.joinToString("  ·  "), spec.body, 16.sp, spec.fg, Modifier.padding(top = 4.dp), maxLines = roomyLines(2))
        SkinText(
            when {
              testDrive -> tr("Test drive is on: the trip will be simulated. Turn it off in Settings.")
              walking -> tr("Arrive at {0}  ·  walking at {1} km/h", arrivalClock(seconds), "%.1f".format(Lang.locale, prefs.walkPace.value.kmh))
              else -> tr("Arrive at {0}{1}", arrivalClock(seconds), if (eta == null) tr("  ·  typical traffic") else tr("  ·  live traffic"))
            },
            // In the body colour: Red Dead's and Algothrim's red on their dark panels was hard to read
            // (Codex review, 5 Dec). The Start button below already says "test drive".
            spec.body, 14.sp, if (testDrive) spec.fg else spec.sub, Modifier.padding(top = 4.dp), maxLines = 3,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          SkinPrimaryButton(spec, if (testDrive) tr("Start test drive") else tr("Start"), onStart, Modifier.weight(1f), GameIcon.NAVIGATE)
          onSaveTrip?.let { save ->
            // Save this trip (You > Saved > Saved trips), like Google's pinned trips.
            if (saved) {
              Box(Modifier.size(50.dp).semantics { contentDescription = tr("Trip saved") },
                  contentAlignment = Alignment.Center) {
                GameIconView(GameIcon.STAR_FILLED, spec.fg, Modifier.size(24.dp))
              }
            } else {
              com.thealgothrim.overworld.ui.skin.SkinSecondaryButton(spec, "", save,
                  Modifier.semantics { contentDescription = tr("Save trip") }, icon = GameIcon.STAR)
            }
          }
        }
      }
    }
  }

  // Keep Start and the mode switcher separate, including in split screen.
  BoxWithConstraints(Modifier.fillMaxSize()) {
    if (maxWidth >= 640.dp && maxHeight < 500.dp) {
      val card = Modifier.width(minOf(maxWidth / 2, 390.dp))
      RouteHeader(card.align(Alignment.TopStart))
      RouteSummary(card.align(Alignment.BottomEnd))
    } else {
      Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween,
          horizontalAlignment = Alignment.CenterHorizontally) {
        RouteHeader(Modifier.widthIn(max = 520.dp).fillMaxWidth())
        RouteSummary(Modifier.weight(1f, fill = false))
      }
    }
  }
}

// ================================================================ navigating

/**
 * Driving: turn banner on top, sound and overview buttons on the right, re-centre and the street
 * name above a bottom sheet with time to go, distance and arrival, like Google Maps navigation.
 */
@Composable
fun BoxScope.NavigationLayer(
    spec: SkinSpec,
    uiState: NavigationUiState,
    extras: RouteExtras,
    remaining: Double?,
    hazard: HazardAhead?,
    onLayers: () -> Unit,
    area: String?,
    following: Boolean,
    onRecenter: () -> Unit,
    onOverview: () -> Unit,
    onMute: () -> Unit,
    onEnd: () -> Unit,
    onSettings: () -> Unit,
    /** Search for a place to stop at on the way (a friend's address, petrol). */
    onAddStop: () -> Unit = {},
    /** The stop added on the way, while it's still ahead, and how to drop it. */
    stop: String? = null,
    onSkipStop: () -> Unit = {},
    /** How tall the bottom part (street line and trip sheet) is, so the arrow can stay above it. */
    onBottomBlocked: (Dp) -> Unit = {},
    /** The part of the window the cards leave clear, for what GTA VI pins to the map's edge. */
    onMapRoom: (PaddingValues) -> Unit = {},
    /** Where the speed readout sits in the window (px), or null: the map's edge markers step round it. */
    onSpeedBox: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
    /** Where the street name sits (px), or null: the edge markers step round it too. */
    onStreetBox: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
    /** The OpenStreetMap credit's line, for the edge markers to step round (null when gone). */
    onCreditBox: (androidx.compose.ui.geometry.Rect?) -> Unit = {},
) {
  var expanded by remember { mutableStateOf(false) }
  val progress = uiState.progress
  val density = LocalDensity.current

  // Landscape (a phone in a sideways mount): the cards make a column down the left, as on the car
  // screen and in Google Maps, and the map buttons stand at the right edge; the camera keeps the
  // arrow in the open map to the right. Full-width cards left a strip of map with the arrow under them.
  val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

  // Where the turn banner and the trip sheet sit in the window (px). The round buttons are left out:
  // kept clear of them, the edge ran down the middle of the map below them.
  var bannerBottom by remember { mutableFloatStateOf(0f) }
  var bannerRight by remember { mutableFloatStateOf(0f) }
  var sheetTop by remember { mutableFloatStateOf(Float.NaN) }
  val window = LocalWindowInfo.current.containerSize
  val room =
      with(density) {
        if (wide) PaddingValues(start = bannerRight.toDp())
        else PaddingValues(top = bannerBottom.toDp(), bottom = if (sheetTop.isNaN()) 0.dp else (window.height - sheetTop).coerceAtLeast(0f).toDp())
      }
  LaunchedEffect(room) { onMapRoom(room) }

  val buttons: @Composable () -> Unit = {
    MapTools(spec) {
      val muted = uiState.isMuted == true
      MapTool(spec, if (muted) GameIcon.SOUND_OFF else GameIcon.SOUND_ON,
          if (muted) tr("Unmute voice") else tr("Mute voice"), onMute, first = true)
      MapTool(spec, if (following) GameIcon.OVERVIEW else GameIcon.NAVIGATE,
          if (following) tr("Route overview") else tr("Re-centre"), if (following) onOverview else onRecenter)
      // Layers stays on the browsing map: two buttons on a trip, not three (23 Nov, "overwhelming").
    }
  }

  // ---- top: turn banner, then map buttons on the right
  Column(
      (if (wide) Modifier.align(Alignment.TopStart).width(LANDSCAPE_COLUMN) else Modifier.align(Alignment.TopCenter).fillMaxWidth())
          .entrance(rise = -16)
          .padding(horizontal = 12.dp, vertical = 10.dp)
  ) {
    Box(
        Modifier.onGloballyPositioned {
          val bounds = it.boundsInRoot()
          bannerBottom = bounds.bottom
          bannerRight = bounds.right
        }
    ) {
      TurnBanner(spec, uiState, hazard)
    }
    if (!wide) {
      Spacer(Modifier.height(12.dp))
      // The map's credit in the corner under the turn card, opposite the buttons: at the bottom it
      // shared a line with the street name and both read as loose (Gaurav, 5 Dec).
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Box(Modifier.weight(1f)) {
          androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onCreditBox(null) } }
          MapCredit(spec, Modifier.padding(start = 2.dp).onGloballyPositioned { c -> onCreditBox(c.boundsInRoot().takeIf { it.width > 0f && it.height > 0f }) })
        }
        buttons()
      }
    }
  }
  if (wide) Box(Modifier.align(Alignment.TopEnd).padding(horizontal = 12.dp, vertical = 10.dp)) { buttons() }

  // Keep the narrow landscape stack. In portrait the road, speed and trip share one surface.
  val joined = !wide && following && progress != null
  // Keep the actions below the live banner even when it grows to fit a hazard.
  val safeBottom = WindowInsets.safeDrawing.getBottom(density)
  val available = with(density) { (window.height - bannerBottom - safeBottom).toDp() } - 10.dp
  val actionsOpen = expanded && progress != null
  androidx.activity.compose.BackHandler(enabled = actionsOpen) { expanded = false }
  Column(
      (if (wide) Modifier.align(Alignment.BottomStart).width(LANDSCAPE_COLUMN) else Modifier.align(Alignment.BottomCenter).fillMaxWidth())
          // In landscape the arrow is beside this column, not above it, so it covers nothing of the road.
          .entrance(rise = 32)
          .then(if (actionsOpen) Modifier.heightIn(max = available.coerceAtLeast(140.dp)) else Modifier)
          .onGloballyPositioned { if (!actionsOpen) onBottomBlocked(if (wide) 0.dp else with(density) { it.size.height.toDp() }) }
  ) {
    if (!joined && !actionsOpen) Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = if (wide) 0.dp else 8.dp)) {
      if (!following) {
        SkinRecenterButton(spec, onRecenter, Modifier.align(Alignment.CenterStart), label = tr("Re-centre"), size = 48.dp)
      }
      if (following) RoadLine(spec, uiState, area, onSpeedBox, onStreetBox, joined = false)
    }
    // Landscape keeps it here, under the column: the top-left corner is the turn card's there.
    if (wide) MapCredit(
        spec,
        Modifier.align(Alignment.End)
            .padding(end = 12.dp, top = 2.dp, bottom = 6.dp)
            .onGloballyPositioned { c -> onCreditBox(c.boundsInRoot().takeIf { it.width > 0f && it.height > 0f }) },
    )

    if (progress != null) {
      // GTA VI and Algothrim float the panel off the edges; GTA V and Red Dead run it edge to edge.
      Column(Modifier.then(if (spec.rounded) Modifier.padding(horizontal = 12.dp, vertical = if (wide) 0.dp else 8.dp) else Modifier)
          .fillMaxWidth().onGloballyPositioned { sheetTop = it.boundsInRoot().top }.instrument(spec)) {
        if (joined && !expanded) RoadLine(spec, uiState, area, onSpeedBox, onStreetBox, joined = true)
        TripProgressBar(spec, uiState)
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
          SheetIconButton(spec, GameIcon.CLOSE, onEnd, tint = spec.accent)
          Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            val left = remaining ?: progress.durationRemaining
            SkinFitText(formatDuration(left).uppercase(), spec.big, 24.sp, spec.trafficColor(extras.eta))
            SkinFitText(
                "${formatDistance(progress.distanceRemaining)} · ${arrivalClock(left)}",
                spec.body, 13.sp, spec.sub,
            )
          }
          // Add a stop, one tap from the trip (26 Nov: dropping a friend without one rerouted 15 times).
          SheetIconButton(spec, GameIcon.ADD_STOP, onAddStop)
          Spacer(Modifier.width(8.dp))
          SheetIconButton(spec, if (expanded) GameIcon.CHEVRON_DOWN else GameIcon.CHEVRON_UP, { expanded = !expanded })
        }
        if (expanded) {
          Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            SkinDivider(spec)
            SkinRow(spec, tr("Add a stop"), { expanded = false; onAddStop() }, icon = GameIcon.ADD_STOP)
            stop?.let { SkinRow(spec, tr("Skip stop: {0}", it), { expanded = false; onSkipStop() }, icon = GameIcon.CLOSE) }
            SkinRow(spec, if (uiState.isMuted == true) tr("Unmute voice") else tr("Mute voice"), onMute, icon = if (uiState.isMuted == true) GameIcon.SOUND_ON else GameIcon.SOUND_OFF)
            SkinRow(spec, tr("Route overview"), { expanded = false; onOverview() }, icon = GameIcon.OVERVIEW)
            if (!com.thealgothrim.overworld.AppModule.viewModel.camerasOff.collectAsState().value)
                SkinRow(spec, tr("Mark a camera here"), { expanded = false; com.thealgothrim.overworld.AppModule.viewModel.markCamera() }, icon = GameIcon.CAMERA)
            SkinRow(spec, tr("Settings"), onSettings, icon = GameIcon.SETTINGS)
            SkinRow(spec, tr("End trip"), onEnd, icon = GameIcon.CLOSE)
          }
        }
      }
    }
  }
}

@Composable
private fun RoadLine(
    spec: SkinSpec, uiState: NavigationUiState, area: String?,
    onSpeedBox: (androidx.compose.ui.geometry.Rect?) -> Unit,
    onStreetBox: (androidx.compose.ui.geometry.Rect?) -> Unit,
    joined: Boolean,
) {
  androidx.compose.runtime.DisposableEffect(Unit) {
    onDispose { onSpeedBox(null); onStreetBox(null) }
  }
  val street = listOfNotNull(uiState.currentStepRoadName, area).filter { it.isNotBlank() }.distinct()
  Row(Modifier.fillMaxWidth().then(if (joined) Modifier.padding(horizontal = 10.dp, vertical = 5.dp) else Modifier),
      verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.onGloballyPositioned { c -> onSpeedBox(c.boundsInRoot().takeIf { it.width > 0f && it.height > 0f }) }) {
      SpeedBadge(spec, uiState, size = if (joined) 62.dp else 64.dp)
    }
    Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
      if (street.isNotEmpty()) {
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { onStreetBox(null) } }
        Box(Modifier.onGloballyPositioned { onStreetBox(it.boundsInRoot()) }
            .then(if (joined) Modifier else Modifier.skinPanel(spec, elevated = false))
            .padding(horizontal = 6.dp, vertical = 6.dp)) {
          when {
            spec.gta -> GtaText(street.joinToString("  |  "), 16.sp, align = TextAlign.Center)
            spec.rounded -> ViText(street.joinToString("  ·  "), 14.sp, font = spec.look.street, align = TextAlign.Center)
            else -> RdrText(street.joinToString(",  ").uppercase(), 13.sp, color = Rdr.GreyLight, align = TextAlign.Center, spacing = 1.sp)
          }
        }
      }
    }
  }
}

@Composable
private fun SheetIconButton(spec: SkinSpec, icon: GameIcon, onClick: () -> Unit, tint: Color = spec.fg) {
  val label = when (icon) {
    GameIcon.CLOSE -> tr("End trip")
    GameIcon.ADD_STOP -> tr("Add stop")
    GameIcon.CHEVRON_DOWN -> tr("Close trip actions")
    else -> tr("More trip actions")
  }
  Box(
      Modifier.size(48.dp).semantics { contentDescription = label }
          .then(
              when {
                spec.rounded -> Modifier.clip(RoundedCornerShape(12.dp)).background(Shade.White12)
                spec.gta -> Modifier.background(Shade.White15)
                else -> Modifier.background(Shade.Black20)
              }
          )
          .clickable(onClick = onClick),
      contentAlignment = Alignment.Center,
  ) {
    GameIconView(icon, tint, Modifier.size(20.dp))
  }
}

/** The turn banner, in the game's HUD box. Adds a "Then" strip when the next turn follows quickly. */
@Composable
internal fun TurnBanner(spec: SkinSpec, uiState: NavigationUiState, hazard: HazardAhead?) {
  val content = uiState.shownInstruction?.primaryContent
  val distance = uiState.progress?.distanceToNextManeuver?.let(::formatDistance).orEmpty()
  val road = content?.text?.trim().orEmpty()
  val next = uiState.remainingSteps?.getOrNull(1)
  val then = next?.visualInstructions?.firstOrNull()?.primaryContent?.takeIf { next.distance < 500 }

  // A new move fades up in place; the card grows and shrinks smoothly as "Then" and alerts come and go.
  // Steps left drops by one at each turn passed, and changes on a new route.
  val swap = Modifier.swapIn(uiState.remainingSteps?.size to (uiState.isCalculatingNewRoute == true))

  // One card, like Google's: the turn, then "Then", then any alert, split by hairlines.
  Column(Modifier.fillMaxWidth().animateContentSize(androidx.compose.animation.core.tween(Motion.MEDIUM, easing = Motion.Emphasized)).instrument(spec)) {
    // Rerouting is read out; the distance isn't (it changes every second, and the voice says turns).
    if (spec.rounded) Box(swap.then(if (uiState.isCalculatingNewRoute == true) Modifier.announces() else Modifier)) {
      // GTA VI: the game's own card, the move in words over the distance and the pink arrow square on
      // the right. Algothrim: the same card in Unbounded with a crimson square.
      val rerouting = uiState.isCalculatingNewRoute == true
      ViTurnRow(
          title = if (rerouting) tr("Rerouting") else content?.let(::viManeuver).orEmpty(),
          // Unnamed roads come through as a sentence ("Bear right."), which the title already says.
          // The distance bold and as big as the move, the street smaller after it, as the game's card
          // gives the distance its own big line (both reviews, 5 Dec).
          distance = if (rerouting) "" else distance,
          line = if (rerouting) "" else road.takeUnless { it.endsWith(".") }.orEmpty(),
          content = content,
          side = uiState.remainingSteps?.firstOrNull()?.drivingSide,
          titleSize = if (spec.algo) 17.sp else 19.sp,
          lineSize = if (spec.algo) 14.sp else 15.sp,
          look = spec.look,
      )
    } else Row(
        Modifier.fillMaxWidth().then(swap).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        content?.let { TurnArrow(it, uiState.remainingSteps?.firstOrNull()?.drivingSide, if (spec.gta) Gta.White else Rdr.White) }
      }
      Spacer(Modifier.width(14.dp))
      Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (uiState.isCalculatingNewRoute == true) {
          SkinText(spec.title(tr("Rerouting")), spec.title, 20.sp, spec.fg, Modifier.announces())
        } else {
          if (spec.gta) GtaText(distance, 24.sp) else RdrText(distance.uppercase(), 24.sp, spacing = 1.sp)
          if (road.isNotEmpty()) SkinText(road, spec.body, 15.sp, spec.fg, maxLines = 2)
        }
      }
    }
    // The flyover or underpass choice, as on the car's card.
    val extras by com.thealgothrim.overworld.AppModule.viewModel.extras.collectAsState()
    com.thealgothrim.overworld.AppModule.viewModel.levelCueAhead(uiState, extras)?.takeIf { uiState.isCalculatingNewRoute != true }?.let {
      CardDivider(spec)
      LevelCueRow(spec, it, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), textSize = 15.sp, glyph = 22.dp)
    }
    then?.takeUnless { uiState.isCalculatingNewRoute == true }?.let {
      CardDivider(spec)
      Row(Modifier.fillMaxWidth().entrance(rise = 6).padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (spec.vi) SkinText(tr("Then").uppercase(), Vi.condensed, 13.sp, spec.sub, spacing = 0.8.sp) else SkinText(tr("Then"), spec.body, 13.sp, spec.sub)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { TurnArrow(it, next?.drivingSide, spec.fg) }
      }
    }
    hazard?.let {
      CardDivider(spec)
      HazardRow(spec, it, Modifier.fillMaxWidth().entrance(rise = 6).padding(horizontal = 16.dp, vertical = 12.dp))
    }
  }
}

/**
 * Trip progress along the top of the sheet: GTA V's health/armour bars, GTA VI's thin pink line,
 * or Red Dead's red rule.
 */
@Composable
private fun TripProgressBar(spec: SkinSpec, uiState: NavigationUiState) {
  val progress = uiState.progress ?: return
  val routeLength = remember(uiState.routeGeometry) { uiState.routeGeometry?.let(::lengthMeters) ?: 0.0 }
  // Against the whole trip, kept from its first route: a new route after a detour starts where the
  // car is, and measured against that the bar dropped back to empty.
  val tripLength = remember(uiState.routeGeometry?.lastOrNull()) { routeLength }
  val done = if (tripLength > 0) (1 - progress.distanceRemaining / tripLength).toFloat().coerceIn(0f, 1f) else 0f
  if (spec.rounded) {
    ViProgress(done, Modifier.padding(horizontal = 16.dp).padding(top = 5.dp), look = spec.look)
  } else if (spec.gta) {
    val stepLength = uiState.remainingSteps?.firstOrNull()?.distance ?: 0.0
    val turn = if (stepLength > 0) (1 - progress.distanceToNextManeuver / stepLength).toFloat() else 0f
    GtaHudBars(done, turn, Modifier.fillMaxWidth())
  } else {
    Canvas(Modifier.fillMaxWidth().height(10.dp)) {
      val y = size.height / 2f
      drawLine(Rdr.GreyDark, Offset(0f, y), Offset(size.width, y), strokeWidth = 3.dp.toPx())
      drawLine(Rdr.Red, Offset(0f, y), Offset(size.width * done, y), strokeWidth = 3.dp.toPx())
      val c = Offset(size.width * done, y)
      val r = 5.dp.toPx()
      val d = Path().apply { moveTo(c.x, c.y - r); lineTo(c.x + r, c.y); lineTo(c.x, c.y + r); lineTo(c.x - r, c.y); close() }
      drawPath(d, Rdr.Red)
      drawPath(d, Rdr.White, style = Stroke(width = 1.dp.toPx()))
    }
  }
}
private val LANDSCAPE_COLUMN = 340.dp
