package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.trn
import com.thealgothrim.overworld.lang.tr
import com.thealgothrim.overworld.shownInstruction
import com.thealgothrim.overworld.ui.skin.SkinPillButton
import com.thealgothrim.overworld.ui.skin.SkinRecenterButton
import com.thealgothrim.overworld.ui.skin.SkinRoundButton
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.ui.skin.GameIconView
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.thealgothrim.overworld.CueAhead
import com.thealgothrim.overworld.HazardAhead
import com.thealgothrim.overworld.RouteExtras
import com.thealgothrim.overworld.RoutePreview
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.ui.gta.GtaText
import com.thealgothrim.overworld.ui.rdr.Rdr
import com.thealgothrim.overworld.ui.rdr.RdrText
import com.thealgothrim.overworld.ui.vi.Vi
import com.thealgothrim.overworld.ui.vi.ViText
import com.thealgothrim.overworld.ui.vi.ViTurnRow
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.SkinPrimaryButton
import com.thealgothrim.overworld.ui.skin.SkinSecondaryButton
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.skinPanel
import com.thealgothrim.overworld.ui.skin.spec

/**
 * The game HUD on the Android Auto screen. Ours is the left side, Android Auto's the right: turn
 * card and road alerts top-left, time card and speedometer bottom-left, street name along the
 * bottom. Android Auto's buttons, action strip and rail keep the right. Its own cards are not sent
 * in this mode.
 */
@Composable
fun BoxScope.CarGameHud(
    theme: OverworldTheme,
    uiState: NavigationUiState,
    area: String?,
    extras: RouteExtras,
    remaining: Double?,
    hazard: HazardAhead?,
    preview: RoutePreview?,
    /** The themed strip's and panel's actions (see CarThemedStrip); no strip without them. */
    actions: CarPanelActions? = null,
) {
  val spec = theme.spec
  val trip = uiState.isNavigating() && uiState.progress != null
  val progress = uiState.progress
  val lost by AppModule.viewModel.gpsLost.collectAsState()
  if (!uiState.isNavigating() || progress == null) {
    val estimate by AppModule.viewModel.estimatedKmh.collectAsState()
    // GPS speed, or the speed worked out from movement when a fix has none.
    val moving = rememberFreeDriving(uiState.location?.speed?.value ?: estimate?.div(3.6) ?: 0.0)
    // Under the themed panel they showed through it; it has its own buttons.
    if (preview == null && CarPanels.open == null) MapButtons(spec, uiState, Modifier.align(Alignment.BottomEnd).padding(bottom = 24.dp), trip = false)
    when {
      preview != null -> Appear(Modifier.align(Alignment.TopStart)) { PreviewCard(spec, preview, extras, Modifier) }
      lost -> Appear(Modifier.align(Alignment.TopStart)) { LostCard(spec, Modifier) }
      // Driving without a trip: the map, the speed and camera alerts, and where the car is, like
      // Google's free drive. The "Where to?" card comes back once the car is parked.
      moving -> {
        StreetLine(spec, listOfNotNull(area), Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp))
        Column(Modifier.align(Alignment.TopStart), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          hazard?.let { HazardRow(spec, it, Modifier.widthIn(max = 420.dp).skinPanel(spec).padding(horizontal = 20.dp, vertical = 14.dp), textSize = 20.sp, icon = 40.dp) }
          actions?.let { CarMenuReveal(spec, trip = false, actions = it) }
        }
        val speed = rememberSpeedNow(uiState)
        // The speed circle in the same corner as on a trip, beside + Cam.
        Row(Modifier.align(Alignment.BottomStart), verticalAlignment = Alignment.Bottom) {
          SpeedCircle(spec, speed, CAR_SPEED_CIRCLE, Modifier.padding(end = 12.dp))
          CameraButton(spec, Modifier)
        }
      }
      else -> Appear(Modifier.align(Alignment.TopStart)) { if (actions != null) CarWhereToCard(spec, actions) else ParkedCard(spec, Modifier) }
    }
    return
  }

  // Nearby, Settings and End come up under the turn card at a touch. Over the speedometer they
  // widened the time card's column and pushed the limit sign aside.
  androidx.compose.runtime.DisposableEffect(Unit) {
    onDispose {
      CarHudBlocks.turn = null
      CarHudBlocks.bottom = null
      CarHudBlocks.street = null
    }
  }
  Column(Modifier.align(Alignment.TopStart).onGloballyPositioned { CarHudBlocks.turn = it.boundsInRoot() }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val cue = AppModule.viewModel.levelCueAhead(uiState, extras)
    Appear(Modifier) { TurnCard(spec, uiState, hazard, cue, Modifier) }
    actions?.let { CarMenuReveal(spec, trip = true, actions = it) }
  }

  Row(Modifier.align(Alignment.BottomStart).fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
    val left = remaining ?: progress.durationRemaining
    val speed = rememberSpeedNow(uiState)
    // The speed circle stands on the time card, like a car's speedometer over its trip computer;
    // + Cam stands on the card's bottom line, like everything along the bottom.
    Row(Modifier.onGloballyPositioned { CarHudBlocks.bottom = it.boundsInRoot() }, verticalAlignment = Alignment.Bottom) {
      Column {
        SpeedCircle(spec, speed, CAR_SPEED_CIRCLE, Modifier.padding(start = 6.dp, bottom = 8.dp))
        Column(
            Modifier.widthIn(min = 230.dp).skinPanel(spec).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        ) {
          SkinText(formatDuration(left).uppercase(), spec.big, 34.sp, spec.trafficColor(extras.eta))
          SkinText("${arrivalClock(left)}  ·  ${formatDistance(progress.distanceRemaining)}", spec.body, 19.sp, spec.fg)
          trafficNote(extras.eta)?.let { SkinText(it, spec.body, 16.sp, spec.sub) }
        }
      }
      CameraButton(spec, Modifier.padding(start = 12.dp))
    }
    BoxWithConstraints(Modifier.weight(1f).padding(bottom = 6.dp), contentAlignment = Alignment.Center) {
      // With no fix the street would be the last one seen: say so instead, a size down on a narrow
      // head unit (800 dp wide), where this slot beside the time card is only about 240 dp.
      if (lost) LostCard(spec, Modifier, compact = maxWidth < 460.dp)
      else StreetLine(spec, listOfNotNull(uiState.currentStepRoadName?.takeIf { it.isNotBlank() }, area), Modifier.onGloballyPositioned { CarHudBlocks.street = it.boundsInRoot() })
    }
    // Keeps the street name clear of the map buttons on the right.
    Spacer(Modifier.width(96.dp))
  }
  if (CarPanels.open == null) MapButtons(spec, uiState, Modifier.align(Alignment.BottomEnd).padding(bottom = 24.dp))
}

@Composable
private fun TurnCard(spec: SkinSpec, uiState: NavigationUiState, hazard: HazardAhead?, cue: CueAhead?, modifier: Modifier) {
  val content = uiState.shownInstruction?.primaryContent
  val distance = uiState.progress?.distanceToNextManeuver?.let(::formatDistance).orEmpty()
  val road = content?.text?.trim().orEmpty()
  val next = uiState.remainingSteps?.getOrNull(1)
  val then = next?.visualInstructions?.firstOrNull()?.primaryContent?.takeIf { next.distance < 500 }

  // One card, like Google's: the turn, then "Then", then any alert, split by hairlines. As wide as
  // its widest row; the dividers and GTA VI's row (its square sits on the right edge) take that width.
  WidestColumn(modifier.skinPanel(spec), min = 300.dp, max = 440.dp) {
    if (spec.rounded) {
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
          titleSize = if (spec.algo) 25.sp else 30.sp,
          lineSize = if (spec.algo) 21.sp else 23.sp,
          modifier = Modifier.layoutId(Stretch),
          look = spec.look,
      )
    } else Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
      Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) { content?.let { TurnArrow(it, uiState.remainingSteps?.firstOrNull()?.drivingSide, spec.fg) } }
      Spacer(Modifier.width(18.dp))
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (uiState.isCalculatingNewRoute == true) {
          SkinText(spec.title(tr("Rerouting")), spec.title, 28.sp, spec.fg)
        } else {
          if (spec.gta) GtaText(distance, 40.sp) else RdrText(distance.uppercase(), 40.sp, spacing = 1.sp)
          if (road.isNotEmpty()) SkinText(road, spec.body, 22.sp, spec.fg, maxLines = 2)
        }
      }
    }
    // The flyover or underpass choice: under its turn, or before the next turn with how far.
    cue?.takeIf { uiState.isCalculatingNewRoute != true }?.let {
      CardDivider(spec, Modifier.layoutId(Stretch))
      LevelCueRow(spec, it, Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
    }
    then?.let {
      CardDivider(spec, Modifier.layoutId(Stretch))
      Row(Modifier.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (spec.vi) SkinText(tr("Then").uppercase(), Vi.condensed, 19.sp, spec.sub, spacing = 0.8.sp) else SkinText(tr("Then"), spec.body, 18.sp, spec.sub)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) { TurnArrow(it, next?.drivingSide, spec.fg) }
      }
    }
    hazard?.let {
      CardDivider(spec, Modifier.layoutId(Stretch))
      HazardRow(spec, it, Modifier.padding(horizontal = 20.dp, vertical = 14.dp), textSize = 20.sp, icon = 40.dp)
    }
  }
}

/** Marks a row of [WidestColumn] that takes the column's whole width: a divider, GTA VI's turn row. */
private object Stretch

/**
 * A column as wide as its widest row, between [min] and [max], each row measured once. The turn card
 * was a Column with width(IntrinsicSize.Max), which asks every row how wide it would like to be
 * before measuring any, and that question lays a row's text out as well (a padded row is asked its
 * height along with its width): the card's text was laid out three times over at every GPS fix,
 * since the distance in it changes with each one. Here the rows are measured at their own width
 * first and the widest sets the card's; only rows marked [Stretch] are measured after, at that
 * width, and they say how wide they would like to be without laying anything out.
 */
@Composable
private fun WidestColumn(modifier: Modifier, min: Dp, max: Dp, content: @Composable () -> Unit) {
  val policy =
      remember(min, max) {
        MeasurePolicy { measurables, constraints ->
          val most = max.roundToPx().coerceAtMost(constraints.maxWidth)
          val placed = arrayOfNulls<Placeable>(measurables.size)
          var width = min.roundToPx()
          measurables.forEachIndexed { i, row ->
            if (row.layoutId === Stretch) width = maxOf(width, row.maxIntrinsicWidth(Constraints.Infinity))
            else placed[i] = row.measure(Constraints(maxWidth = most)).also { width = maxOf(width, it.width) }
          }
          width = width.coerceAtMost(most)
          measurables.forEachIndexed { i, row -> if (placed[i] == null) placed[i] = row.measure(Constraints.fixedWidth(width)) }
          layout(width, placed.sumOf { it!!.height }.coerceAtMost(constraints.maxHeight)) {
            var y = 0
            placed.forEach {
              it!!.place(0, y)
              y += it.height
            }
          }
        }
      }
  Layout(content, modifier, policy)
}
/**
 * Where the car screen's drawn buttons are, in surface pixels. Android Auto hands map taps to the
 * app (see passTapsTo); the car screen checks them against these.
 */
/**
 * Where the car HUD's blocks sit on the screen (px), for the map's edge markers to step round:
 * the turn card, the speed and time card, the street name. Null when not shown.
 */
object CarHudBlocks {
  var turn by androidx.compose.runtime.mutableStateOf<Rect?>(null)
  var bottom by androidx.compose.runtime.mutableStateOf<Rect?>(null)
  var street by androidx.compose.runtime.mutableStateOf<Rect?>(null)

  val all: List<Rect>
    get() = listOfNotNull(turn, bottom, street)
}

object CarTapTargets {
  @Volatile var start: Rect? = null
  @Volatile var cancel: Rect? = null
  @Volatile var camera: Rect? = null
  @Volatile var home: Rect? = null
  @Volatile var work: Rect? = null
  @Volatile var mute: Rect? = null
  @Volatile var zoomIn: Rect? = null
  @Volatile var zoomOut: Rect? = null
  @Volatile var overview: Rect? = null
  /** When the car screen was last touched (any tap on the map): brings up the buttons that hide while driving. */
  val touchedAt = mutableLongStateOf(0L)
  /** Whether the map follows the car (set by the car screen): the overview button shows the route or the car. */
  val following = mutableStateOf(true)
  /**
   * Whether Android Auto's own buttons (End, Nearby) are up, read from the surface's visible area
   * (see passTapsTo); null until the head unit has said. Ours come and go with them.
   */
  val hostButtonsUp = mutableStateOf<Boolean?>(null)
  /** A zoom of the driver's own is being held (see AutoZoomEffect)... */
  val zoomHeld = mutableStateOf(false)
  /** ...until re-centre sets this. */
  val zoomReleasedAt = mutableLongStateOf(0L)
  /** When the driver last zoomed: + or -, or a pinch. */
  val zoomedAt = mutableLongStateOf(0L)
  /** When the hidden map buttons last came up, and the bottom one: a tap that came with them presses none. */
  @Volatile var buttonsUpAt = 0L
  @Volatile var overviewUpAt = 0L
  /** The map button last pressed and when, for its pulse. */
  val pressed = mutableStateOf<Pair<String, Long>?>(null)
  /** Android Auto's own list is open beside the map (Settings, Saved, Nearby): the HUD keeps to the part it leaves. */
  val panelOpen = mutableStateOf(false)
  /** The "Where to?" card's parts (see CarWhereToCard), always pressable while it shows. */
  val cardTargets = java.util.concurrent.ConcurrentHashMap<String, Pair<Rect, () -> Unit>>()
  /** The menu row that comes up with a touch (see CarMenuReveal), by key. */
  val stripTargets = java.util.concurrent.ConcurrentHashMap<String, Pair<Rect, () -> Unit>>()
  /** The themed car panel's tap areas (see CarPanelView), by key; "panel" is the panel itself. */
  val panelTargets = java.util.concurrent.ConcurrentHashMap<String, Pair<Rect, () -> Unit>>()
}

/**
 * Marks a speed camera where the car is: OpenStreetMap knows few of Delhi's, so the ones passed
 * daily fill in from here. Says "Saved" for a few seconds after a tap. Pressed through map taps
 * (see CarNavigationScreen).
 */
@Composable
private fun CameraButton(spec: SkinSpec, modifier: Modifier) {
  val markedAt by AppModule.viewModel.cameraMarkedAt.collectAsState()
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(markedAt) {
    now = System.currentTimeMillis()
    delay(3_000)
    now = System.currentTimeMillis()
  }
  val saved = markedAt > 0 && now - markedAt < 3_000
  // Only when turned on in Settings, and then only for a few seconds after a touch on the screen,
  // standing still or not (that touch doesn't mark anything: hidden, it isn't a target).
  val enabled by AppModule.themeStore.carCamButton.collectAsState()
  val shown = enabled && (rememberTouchedRecently() || saved)
  AnimatedVisibility(shown, modifier, enter = fadeIn(), exit = fadeOut()) { CameraButtonFace(spec, saved) }
}

@Composable
private fun CameraButtonFace(spec: SkinSpec, saved: Boolean) {
  DisposableEffect(Unit) { onDispose { CarTapTargets.camera = null } }
  Row(
      Modifier.height(56.dp).skinPanel(spec).onGloballyPositioned { CarTapTargets.camera = it.boundsInRoot() }.padding(horizontal = 14.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    GameIconView(GameIcon.CAMERA, spec.fg, Modifier.size(28.dp))
    Spacer(Modifier.width(8.dp))
    SkinText(spec.title(if (saved) tr("Saved") else tr("+ Cam")), spec.title, if (spec.vi) 20.sp else 18.sp, if (saved) spec.good else spec.fg, spacing = if (spec.vi) spec.titleSpacing else androidx.compose.ui.unit.TextUnit.Unspecified)
  }
}

/** The phone's route preview on the car, in the theme: place, time, the road's details, Start. */
@Composable
private fun PreviewCard(spec: SkinSpec, preview: RoutePreview, extras: RouteExtras, modifier: Modifier) {
  val seconds = extras.eta?.travelSeconds ?: preview.durationSeconds
  DisposableEffect(Unit) {
    onDispose {
      CarTapTargets.start = null
      CarTapTargets.cancel = null
    }
  }
  Column(modifier.width(420.dp).skinPanel(spec).padding(horizontal = 20.dp, vertical = 16.dp)) {
    SkinText(spec.title(preview.place.name), spec.title, spec.titleSize(if (spec.vi) 31.sp else 28.sp, 30.sp), spec.fg, maxLines = 2, spacing = spec.titleSpacing)
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
      SkinText(formatDuration(seconds).uppercase(), spec.big, 32.sp, spec.trafficColor(extras.eta))
      Spacer(Modifier.width(10.dp))
      SkinText("${formatDistance(preview.distanceMeters)}  ·  ${arrivalClock(seconds)}", spec.body, 19.sp, spec.fg, Modifier.padding(bottom = 3.dp))
    }
    val facts =
        listOfNotNull(
            preview.via?.let { tr("via {0}", it) },
            extras.lightsOnRoute.takeIf { it > 0 }?.let { tr("{0} traffic lights", it) },
            extras.markedIncidents.size.takeIf { it > 0 }?.let { trn(it, "{0} incident", "{0} incidents") },
            trafficNote(extras.eta),
        )
    if (facts.isNotEmpty()) SkinText(facts.joinToString("  ·  "), spec.body, 17.sp, spec.sub, Modifier.padding(top = 2.dp), maxLines = 2)
    Row(Modifier.padding(top = 14.dp)) {
      SkinPrimaryButton(
          spec, spec.title(tr("Start")), {},
          Modifier.weight(1f).onGloballyPositioned { CarTapTargets.start = it.boundsInRoot() },
          icon = GameIcon.NAVIGATE,
      )
      Spacer(Modifier.width(10.dp))
      SkinSecondaryButton(
          spec, spec.title(tr("Cancel")), {},
          Modifier.onGloballyPositioned { CarTapTargets.cancel = it.boundsInRoot() },
      )
    }
  }
}

/** The street and area along the bottom, in each game's own lettering. */
@Composable
private fun StreetLine(spec: SkinSpec, parts: List<String>, modifier: Modifier) {
  if (parts.isEmpty()) return
  when {
    spec.gta -> Box(modifier) { GtaText(parts.joinToString("  |  "), 24.sp, align = TextAlign.Center) }
    // GTA VI: the minimap's clean grotesk, white with a thin dark edge.
    spec.rounded -> Box(modifier) { ViText(parts.joinToString("  ·  "), 22.sp, font = spec.look.street, align = TextAlign.Center) }
    else ->
        RdrText(
            parts.joinToString(",  ").uppercase(),
            20.sp,
            modifier.skinPanel(spec, elevated = false).padding(horizontal = 18.dp, vertical = 6.dp),
            color = Rdr.GreyLight,
            align = TextAlign.Center,
            spacing = 1.sp,
        )
  }
}

/**
 * No location, said big and plainly on the car screen (his ask, 8 Nov): the world's title type over
 * one calm line. With the phone's location switched off it says to turn it on only when it's safe
 * (Android Auto's rule for anything that sends the driver to the phone); with only the signal gone
 * (a tunnel) it asks nothing of the driver.
 */
@Composable
private fun LostCard(spec: SkinSpec, modifier: Modifier, compact: Boolean = false) {
  val off by AppModule.viewModel.locationOff.collectAsState()
  Row(
      modifier.widthIn(max = 560.dp).skinPanel(spec)
          .padding(horizontal = if (compact) 16.dp else 26.dp, vertical = if (compact) 12.dp else 18.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    GameIconView(GameIcon.LOCATE, if (off) spec.accent else spec.sub, Modifier.size(if (compact) 30.dp else 44.dp))
    Spacer(Modifier.width(if (compact) 12.dp else 18.dp))
    Column {
      val title = if (compact) spec.titleSize(if (spec.vi) 26.sp else 24.sp, 26.sp) else spec.titleSize(if (spec.vi) 36.sp else 34.sp, 36.sp)
      SkinText(spec.title(if (off) tr("No location") else tr("No GPS signal")), spec.title, title, spec.fg, spacing = spec.titleSpacing)
      SkinText(
          if (off) tr("Turn on location when it's safe to do so.") else tr("Waiting for the signal to come back."),
          spec.body, if (compact) 16.sp else 20.sp, spec.sub, Modifier.padding(top = 4.dp), maxLines = 3,
      )
    }
  }
}

/**
 * Parked with no trip: "Where to?" with Home and Work one tap away (pressed through map taps, see
 * CarTapTargets), like Google's suggestions. Without either saved, it points to Search and Nearby,
 * never to the phone (Android for Cars rule VI-1).
 */
@Composable
private fun ParkedCard(spec: SkinSpec, modifier: Modifier) {
  val saved by AppModule.saved.state.collectAsState()
  DisposableEffect(Unit) {
    onDispose {
      CarTapTargets.home = null
      CarTapTargets.work = null
    }
  }
  Column(modifier.widthIn(max = 420.dp).skinPanel(spec).padding(horizontal = 20.dp, vertical = 16.dp)) {
    SkinText(spec.title(tr("Where to?")), spec.title, spec.titleSize(if (spec.vi) 32.sp else 28.sp, 32.sp), spec.fg, spacing = spec.titleSpacing)
    if (saved.home == null && saved.work == null) {
      SkinText(tr("Tap Search or Nearby to find a place."), spec.body, 19.sp, spec.sub, Modifier.padding(top = 4.dp), maxLines = 2)
    } else {
      Row(Modifier.padding(top = 12.dp)) {
        if (saved.home != null) {
          SkinSecondaryButton(spec, spec.title(tr("Home")), {}, Modifier.onGloballyPositioned { CarTapTargets.home = it.boundsInRoot() }, icon = GameIcon.HOME)
        }
        if (saved.home != null && saved.work != null) Spacer(Modifier.width(10.dp))
        if (saved.work != null) {
          SkinSecondaryButton(spec, spec.title(tr("Work")), {}, Modifier.onGloballyPositioned { CarTapTargets.work = it.boundsInRoot() }, icon = GameIcon.WORK)
        }
      }
    }
  }
}

/**
 * Free driving (no trip) from the speed in m/s, held through slow traffic: crawling along, the speed
 * kept dipping under the line and the HUD flipped between the speedometer and "Where to?" with every
 * fix. On at once above [FREE_DRIVE_SPEED]; off only once the car has stood still for
 * [STOPPED_HOLD_MS]. That was 20 s, shorter than most Delhi red lights, so "Where to?" came back
 * at nearly every signal.
 */
@Composable
private fun rememberFreeDriving(speed: Double): Boolean {
  val fast = speed > FREE_DRIVE_SPEED
  val stopped = speed < STOPPED_SPEED
  var driving by remember { mutableStateOf(fast) }
  LaunchedEffect(fast, stopped) {
    if (fast) driving = true
    else if (stopped) {
      delay(STOPPED_HOLD_MS)
      driving = false
    }
  }
  return driving
}

/** About 11 km/h: faster than this with no trip, the car is free driving. */
private const val FREE_DRIVE_SPEED = 3.0
/** About 4 km/h: slower than this the car is standing. */
private const val STOPPED_SPEED = 1.0
/** Three minutes standing still: parked, not waiting at a light. */
private const val STOPPED_HOLD_MS = 180_000L

/** The map buttons show for this long after a touch, as long as Android Auto keeps its own up (10 s). */
/**
 * Android Auto's own buttons stay 10 s after the last touch (measured on the DHU, 3 Nov). Ours hear
 * of the touch a few frames late, so they count from that moment for a little less, to leave with it.
 */
private const val CAM_SHOWN_MS = 9_750L

/**
 * A card that fades and settles in (a slight grow on a soft spring) when it appears, instead of
 * popping onto the car screen.
 */
@Composable
private fun Appear(modifier: Modifier, content: @Composable () -> Unit) {
  val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
  AnimatedVisibility(
      shown,
      modifier,
      enter = fadeIn(com.thealgothrim.overworld.map.layoutSpring()) + scaleIn(com.thealgothrim.overworld.map.layoutSpring(), initialScale = 0.94f),
      exit = fadeOut(),
  ) {
    content()
  }
}

/**
 * Whether the buttons that keep out of the way should show: like Google Maps, only for a few
 * seconds after a touch, moving or not (they used to stay whenever the car was under 8 km/h, which
 * in Delhi traffic was nearly always). Shown for [CAM_SHOWN_MS] after the screen is touched, and
 * gone early when Android Auto puts its own buttons away, so both leave together. Android Auto's
 * signal alone isn't trusted to show them: where its area never changes (split screen, the idle
 * strip) it read as "up" for good and kept ours on.
 */
@Composable
internal fun rememberTouchedRecently(): Boolean {
  val hostUp by CarTapTargets.hostButtonsUp
  val touchedAt by CarTapTargets.touchedAt
  var touched by remember { mutableStateOf(false) }
  LaunchedEffect(touchedAt) {
    if (touchedAt == 0L) return@LaunchedEffect
    touched = true
    // From the touch itself, not from when this ran.
    delay((CAM_SHOWN_MS - (System.currentTimeMillis() - touchedAt)).coerceAtLeast(0L))
    touched = false
  }
  // Android Auto's buttons went away after the touch: ours go too.
  var hostWentDown by remember { mutableStateOf(false) }
  LaunchedEffect(touchedAt) { hostWentDown = false }
  LaunchedEffect(hostUp) { if (hostUp == false && touched) hostWentDown = true }
  return touched && !hostWentDown
}

/**
 * The map's own buttons down the right, in the game's round style: sound, zoom in and out, and the
 * route overview (sound and overview on a trip only). Android Auto's were plain grey ones it draws
 * itself, and it ignores the colours an app asks for, so these replace them. Pressed through map taps (see
 * CarNavigationScreen); they keep out of the way while driving, except that once the map has been
 * moved (dragged, zoomed, the overview) the bottom one turns into a Re-centre pill and stays.
 *
 * Android Auto passes a tap on the map on about half a second after the finger lifts (it waits to
 * see if a second tap makes a double-tap zoom), so the buttons come up at the touch itself, and a
 * press shows at once with a pulse when it lands.
 */
@Composable
private fun MapButtons(spec: SkinSpec, uiState: NavigationUiState, modifier: Modifier, trip: Boolean = true) {
  val following by CarTapTargets.following
  val zoomHeld by CarTapTargets.zoomHeld
  val moved = !following || zoomHeld
  val shown = rememberTouchedRecently()
  // A quick plain fade, like Android Auto's own buttons beside them: they used to slide in on a
  // spring and landed after Android Auto's had already appeared, which looked off.
  val enter = fadeIn(tween(HOST_FADE_MS))
  val exit = fadeOut(tween(HOST_FADE_MS))
  // With no trip there's no route to show, so only re-centre.
  val bottomShown = if (trip) shown || moved else moved
  // The tap that brings buttons up is not a press of one (see passTapsTo).
  LaunchedEffect(shown) { if (shown) CarTapTargets.buttonsUpAt = System.currentTimeMillis() }
  LaunchedEffect(bottomShown) { if (bottomShown) CarTapTargets.overviewUpAt = System.currentTimeMillis() }
  Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.End) {
    AnimatedVisibility(shown, enter = enter, exit = exit) {
      Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (trip) MapButton(spec, if (uiState.isMuted == true) GameIcon.SOUND_OFF else GameIcon.SOUND_ON, "mute") { CarTapTargets.mute = it }
        MapButton(spec, GameIcon.ZOOM_IN, "zoomIn") { CarTapTargets.zoomIn = it }
        MapButton(spec, GameIcon.ZOOM_OUT, "zoomOut") { CarTapTargets.zoomOut = it }
      }
    }
    AnimatedVisibility(bottomShown, enter = enter, exit = exit) {
      if (moved) MapButton(spec, GameIcon.NAVIGATE, "overview", label = tr("Re-centre")) { CarTapTargets.overview = it }
      else MapButton(spec, GameIcon.OVERVIEW, "overview") { CarTapTargets.overview = it }
    }
  }
}

@Composable
private fun MapButton(spec: SkinSpec, icon: GameIcon, key: String, label: String? = null, target: (Rect?) -> Unit) {
  DisposableEffect(Unit) { onDispose { target(null) } }
  // A quick dip when Android Auto's tap lands on this button.
  val press by CarTapTargets.pressed
  val dip = remember { androidx.compose.animation.core.Animatable(1f) }
  LaunchedEffect(press) {
    if (press?.first != key) return@LaunchedEffect
    dip.snapTo(0.84f)
    dip.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 900f))
  }
  val modifier =
      Modifier.onGloballyPositioned { target(it.boundsInRoot()) }.graphicsLayer {
        scaleX = dip.value
        scaleY = dip.value
      }
  when {
    key == "overview" && label != null -> SkinRecenterButton(spec, {}, modifier, label = label, size = 60.dp)
    label != null -> SkinPillButton(spec, icon, label, {}, modifier.height(60.dp))
    else -> SkinRoundButton(spec, icon, key, {}, modifier.size(60.dp))
  }
}

