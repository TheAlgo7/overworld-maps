package com.thealgothrim.overworld.map

import com.thealgothrim.overworld.lang.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.thealgothrim.overworld.car.CarMapGestures
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.stadiamaps.ferrostar.core.NavigationViewModel
import com.stadiamaps.ferrostar.maplibreui.NavigationMapClickResult
import com.stadiamaps.ferrostar.maplibreui.NavigationMapView
import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationCameraMode
import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationCameraOptions
import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationMapState
import com.stadiamaps.ferrostar.ui.maplibre.car.app.runtime.SurfaceAreaTracker
import com.stadiamaps.ferrostar.ui.maplibre.car.app.runtime.screenSurfaceState
import com.stadiamaps.ferrostar.ui.maplibre.car.app.runtime.SurfaceArea
import androidx.compose.ui.text.style.TextAlign
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.RouteExtras
import com.thealgothrim.overworld.theme.MapDetails
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.traffic.RoadFeature
import com.thealgothrim.overworld.traffic.RoadFeatureKind
import com.thealgothrim.overworld.ui.CarGameHud
import com.thealgothrim.overworld.ui.LevelCallout
import com.thealgothrim.overworld.ui.CarTapTargets
import com.thealgothrim.overworld.ui.CarPanelActions
import com.thealgothrim.overworld.ui.CarPanelView
import com.thealgothrim.overworld.ui.CarMotion
import com.thealgothrim.overworld.ui.CarStartUp
import com.thealgothrim.overworld.ui.entrance
import com.thealgothrim.overworld.ui.CarPanels
import com.thealgothrim.overworld.ui.skin.spec
import com.thealgothrim.overworld.ui.PaperOverlay
import com.thealgothrim.overworld.ui.skin.LocalIconSkin
import com.thealgothrim.overworld.ui.MinimapEdge
import com.thealgothrim.overworld.ui.vi.ViMapLight
import com.thealgothrim.overworld.theme.Skin
import com.thealgothrim.overworld.theme.StyleCache
import com.thealgothrim.overworld.theme.family
import com.thealgothrim.overworld.theme.style
import com.thealgothrim.overworld.theme.weight
import org.maplibre.compose.map.MapOptions
import org.maplibre.compose.map.OrnamentOptions
import org.maplibre.compose.map.RenderOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.util.MaplibreComposable
import uniffi.ferrostar.GeographicCoordinate
import uniffi.ferrostar.TripState
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import com.thealgothrim.overworld.search.Place
import kotlinx.serialization.json.JsonPrimitive
import org.maplibre.compose.camera.CameraProjection
import org.maplibre.spatialk.geojson.Point
import org.maplibre.compose.map.GestureOptions

/** The phone map: themed style, route, arrow and waypoint over Ferrostar's navigation camera. */
@Composable
fun OverworldPhoneMap(
    theme: OverworldTheme,
    uiState: NavigationUiState,
    mapState: NavigationMapState,
    cameraOptions: NavigationCameraOptions,
    pickedDestination: GeographicCoordinate?,
    onLongPress: (GeographicCoordinate) -> Unit,
    previewRoute: List<GeographicCoordinate>? = null,
    /** A shop, temple, petrol pump... tapped on the map: picked like a search result. */
    onPlaceTap: (Place) -> Unit = {},
    /** A Timeline day shown on the map (You > Timeline > Show on map). */
    timelineDay: List<com.thealgothrim.overworld.timeline.Segment>? = null,
    /** Settings > Navigation > Keep map north up: on a trip the camera stays north while the arrow turns. */
    northUp: Boolean = false,
) {
  val context = LocalContext.current
  val details by AppModule.themeStore.details.collectAsState()
  val extras by AppModule.viewModel.extras.collectAsState()
  val trafficTiles = AppModule.traffic.flowTilesUrl?.takeIf { details.traffic }
  // GTA VI changes palette with the time of day (day, golden hour, night); the others keep a single palette.
  val variant by AppModule.viewModel.mapVariant.collectAsState()
  val flat = !details.buildings3d
  // No shop and temple icons on a trip (his 23 Nov "too much going on"): like the game's minimap,
  // the drive shows the route and the road; the icons come back when the trip ends.
  val places = details.placeIcons && uiState.progress == null
  val (builtFor, baseStyle) = rememberBuiltStyle(StyleKey(theme, car = false, trafficTiles, variant, flat, places, details.placeNames)) { k ->
    BaseStyle.Json(StyleCache.json(context, k.theme, k.car, k.trafficTiles, k.variant, k.flat, k.places, k.names))
  }
  val smoothed = rememberSmoothedUiState(uiState)
  // One glide for the arrow, the route and the camera (see rememberCameraUiState).
  val shown = rememberDisplayedPosition(smoothed)
  mapState.glide.northUp = northUp
  Box(Modifier.fillMaxSize().tiltGesture(mapState)) {
    FollowedMapView(
        name = "phone",
        baseStyle = baseStyle,
        mapState = mapState,
        uiState = smoothed,
        shown = shown,
        northUp = northUp,
        // No MapLibre ornaments: its (i) attribution button moved around with the camera padding.
        // The OpenStreetMap credit is drawn by the screen instead (MapCredit).
        // Tilt is ours (tiltGesture): MapLibre's started late and moved half as far.
        mapOptions = PHONE_MAP_OPTIONS,
        cameraOptions = cameraOptions,
        onMapLongClick = { coordinate, _ ->
          if (uiState.isNavigating()) NavigationMapClickResult.Pass
          else {
            onLongPress(coordinate)
            NavigationMapClickResult.Consume
          }
        },
        onMapClick = { _, at ->
          val place = if (uiState.isNavigating() || !MapAnswers.check(mapState.cameraState)) null else mapState.cameraState.projection?.let { placeAt(it, at) }
          if (place == null) NavigationMapClickResult.Pass
          else {
            onPlaceTap(place)
            NavigationMapClickResult.Consume
          }
        },
    ) {
      timelineDay?.let { TimelineDayLayer(it, theme) }
      // A new style gets all-new layers and sources: the style is built in the background, so a
      // world's own layers (Red Dead's contours) appeared on the old style first, and when the new
      // one landed MapLibre was asked to add those same sources again and crashed ("Cannot add
      // source twice", switching to Red Dead mid-trip, 21 Nov).
      key(baseStyle) {
        OverworldLayers(smoothed, shown, builtFor.theme, car = false, extras, details, previewRoute, pickedDestination, style = baseStyle, headingUp = { mapState.headingUp() && !northUp }, glide = mapState.glide, camera = mapState.cameraState)
      }
    }
    // "Take flyover" on the map at the split, clear of the turn banner and the trip sheet.
    val levels = extras.levels
    AppModule.viewModel.levelCueAhead(uiState, extras)?.takeIf { levels != null && uiState.isCalculatingNewRoute != true }?.let { cue ->
      LevelCallout(mapState.cameraState, levels!!.pointAt(cue.cue.at), cue, theme.spec, PaddingValues(top = 170.dp, bottom = 230.dp))
    }
  }
  RecenterGlideEffect(mapState)
  FrameBenchEffect(mapState)
}

/**
 * The Android Auto map, drawn onto the car's surface. Same pieces as the phone but the calmer car
 * style, and everything kept inside the stable area Android Auto leaves free of its own cards.
 */
@Composable
fun OverworldCarMap(
    theme: OverworldTheme,
    viewModel: NavigationViewModel,
    mapState: NavigationMapState,
    cameraOptions: NavigationCameraOptions,
    surfaceAreaTracker: SurfaceAreaTracker,
    /** What the themed Settings, Saved and Nearby panel's taps do; no panel without them. */
    panelActions: CarPanelActions? = null,
) {
  val uiState by viewModel.navigationUiState.collectAsState()
  surfaceAreaTracker.rememberGestureDelegate(mapState)
  val surfaceArea by screenSurfaceState(surfaceAreaTracker)
  val density = LocalDensity.current
  // Drags, flicks and pinches go to our own handling (see CarMapGestures), Ferrostar's only as a fallback.
  val gestureScope = rememberCoroutineScope()
  val currentDensity by rememberUpdatedState(density.density)
  DisposableEffect(mapState) {
    val gestures = CarMapGestures(mapState, gestureScope) { currentDensity }
    CarMapGestures.active = gestures
    onDispose { if (CarMapGestures.active === gestures) CarMapGestures.active = null }
  }
  val roomTarget = carHudInsets(surfaceArea)
  val stable = animatedPadding(roomTarget, "hud-room")
  val details by AppModule.themeStore.carDetails.collectAsState()
  val extras by AppModule.viewModel.extras.collectAsState()
  val trafficTiles = AppModule.traffic.flowTilesUrl?.takeIf { details.traffic }
  val planner by AppModule.viewModel.planner.collectAsState()
  // Android Auto's own cards (every Play build) or, in test builds only, the old game HUD.
  val gameHud by AppModule.themeStore.carGameHud.collectAsState()

  Box(Modifier.fillMaxSize()) {
    CarMapView("car", theme, uiState, mapState, cameraOptions, trafficTiles, extras, details, planner.preview?.route?.geometry, maximumFps = rememberCarFrameCap())

    // Same paper as the phone, a little lighter so the roads stay crisp at a glance.
    if (theme.paperOverlay) PaperOverlay(strength = 0.75f)
    if (theme.skin == Skin.GTA6) {
      val variant by AppModule.viewModel.carMapVariant.collectAsState()
      ViMapLight(variant)
    }
    // The minimap's north and, when the destination is off the map, its waypoint on the edge.
    val destination = (uiState.routeGeometry?.takeIf { uiState.isNavigating() } ?: planner.preview?.route?.geometry)?.lastOrNull()
    // With Android Auto's cards: the time card's box (where Android Auto draws it, the same sums as
    // CarDriveInfo's place above it) and our speed row, for the markers to step round. They had only
    // the old game HUD's boxes, so the N slid in under the time card (GTA V - 43; review, 5 Dec).
    var driveInfoBox by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    val surfaceSize = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val cardStart = aaCardStart(surfaceArea)
    val timeCard =
        with(density) {
          androidx.compose.ui.geometry.Rect(0f, surfaceSize.height - AA_TIME_CARD_BLOCK.toPx(), (cardStart + AA_CARD_WIDTH).toPx(), surfaceSize.height.toFloat())
        }
    // The bottom of what the car shows, plus half a marker: on the screen's very edge the N was cut
    // in half by the head unit's bottom (Algothrim - 40, 42).
    val visibleBottom =
        with(density) { surfaceArea?.visibleArea?.let { (surfaceSize.height - it.bottom).coerceAtLeast(0).toDp() } ?: 0.dp } + 8.dp
    MinimapEdge(
        theme, mapState.cameraState, destination,
        // The old HUD kept the edge clear. With Android Auto's cards the markers ride the screen's
        // own border and step past the cards (see MinimapEdge's cards).
        room = if (gameHud) stable else PaddingValues(bottom = visibleBottom),
        avoid = if (gameHud) com.thealgothrim.overworld.ui.CarHudBlocks.all else listOfNotNull(timeCard, driveInfoBox),
        cards = !gameHud,
        // The waypoint on the edge stays: it says where the trip ends (Settings > North marker).
        showNorth = details.north,
        // The N rides the screen's very edge, cut in half there like the game's radar (Gaurav, 17
        // Dec). The visible area sat it 15 px above the car's bottom edge, floating.
        northRoom = PaddingValues(0.dp),
    )
    if (!gameHud) {
      // Android Auto's cards hold the turn and the time; the map keeps the drive's own facts, in
      // the world's art: the speed and the limit sign (NF-2's "speed limit, road
      // obstructions" on the safe area). No street line: names aren't on the games' radar either.
      // Google Maps' place for them: in the cards' column, lined up with them, just above the time
      // card (Gaurav's pick, 21 Nov; on the right they floated loose and pulled the eye).
      CompositionLocalProvider(LocalIconSkin provides theme.skin) {
        com.thealgothrim.overworld.ui.CarDriveInfo(
            theme, uiState,
            Modifier.align(Alignment.BottomStart)
                .padding(start = aaCardStart(surfaceArea), bottom = AA_TIME_CARD_BLOCK)
                .onGloballyPositioned { c -> driveInfoBox = c.boundsInRoot().takeIf { it.width > 0f && it.height > 0f } },
        )
      }
    }
    // The old HUD's extras. With Android Auto's cards nothing on the map moves but the map (rule
    // SA-1: no animation while driving): there is no camera flash, and the
    // flyover choice is said in Android Auto's turn card, where turn directions belong (NF-2).
    if (gameHud) {
      com.thealgothrim.overworld.ui.WantedFlash(theme, car = true)
      // "Take flyover" on the map at the split, like Google Maps' callout (the turn card says it too).
      val levels = extras.levels
      AppModule.viewModel.levelCueAhead(uiState, extras)?.takeIf { levels != null && uiState.isCalculatingNewRoute != true }?.let { cue ->
        LevelCallout(mapState.cameraState, levels!!.pointAt(cue.cue.at), cue, theme.spec, stable)
      }
    }

    // The HUD was drawn for the Curvv's wide screen. Smaller head units, and the map's half of a
    // split screen (Spotify beside it), get the same HUD scaled down to fit instead of overlapping.
    val hudScale = animatedScale(carHudScale(roomTarget), "hud-scale")
    // The room Android Auto leaves (stable) at the screen's real density, the HUD scaled inside it.
    // Applied inside the scaling, the room shrank with the HUD: in the split screen, where the map
    // starts a media card's width in, the cards slid under the media card and were cut off.
    Box(Modifier.fillMaxSize().padding(stable)) {
    CompositionLocalProvider(LocalDensity provides Density(density.density * hudScale, density.fontScale), LocalIconSkin provides theme.skin) {
    Box(Modifier.fillMaxSize().padding(12.dp)) {
      val area by AppModule.viewModel.area.collectAsState()
      val panelUp = CarPanels.open != null && themedListsOn() && panelActions != null
      // The panel takes the left column, in place of the HUD's cards.
      if (gameHud && !panelUp) {
        val vm = AppModule.viewModel
        CarGameHud(theme, uiState, area, extras, vm.remainingSeconds(uiState, extras), vm.hazardAhead(uiState, extras), planner.preview, panelActions)
      }
      // Settings, Saved or Nearby, in the theme, in the left column.
      val panel = CarPanels.open
      if (panelUp && panel != null && panelActions != null) {
        // Each list slides in from the cards' side, parked only (rule SA-1); driving, it just shows.
        val slide = remember(panel) { CarMotion.parked(uiState) }
        androidx.compose.runtime.key(panel) {
          CarPanelView(panel, theme, theme.spec, panelActions, Modifier.align(Alignment.TopStart).then(if (slide) Modifier.entrance(rise = 0, shift = -32) else Modifier))
        }
      }
    }
    }
    }
    // OpenStreetMap attribution stays readable on the car screen too, tucked in the map's own corner,
    // with Open Waters where the sea is shaded by its depth data (CC BY 4.0).
    val creditVariant by AppModule.viewModel.carMapVariant.collectAsState()
    Text(
        text = if (theme.seaDepth) tr("© OpenStreetMap contributors · Open Waters") else tr("© OpenStreetMap contributors"),
        color = if (theme.isDark(creditVariant)) Color.White.copy(alpha = 0.7f) else Color.Black.copy(alpha = 0.75f),
        fontSize = 10.sp,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 6.dp),
    )
    // Overworld turning on: the world's name over its darkest colour, lifting off the map.
    CarStartUp(theme, CarMotion.parked(uiState)) {
      val camera = mapState.cameraState
      // Zoomed out past a city: the camera is still at its starting place, not on the car.
      camera.projection?.takeIf { camera.position.zoom > 8.0 }
          ?.screenLocationFromPosition(camera.position.target)
          ?.let { with(density) { androidx.compose.ui.geometry.Offset(it.x.toPx(), it.y.toPx()) } }
    }
  }
}

/**
 * The map in the car's instrument cluster, between the dials (Android Auto's cluster display, in
 * cars that have one, like the Curvv): the car screen's themed map, route and arrow, and no cards,
 * since the cluster prints the next turn and the time itself from the trip Android Auto is sent.
 * Android's rule for cluster displays is the map and the route only; GTA VI keeps its minimap's
 * "N" and waypoint dot on the edge, which are part of its map.
 */
@Composable
fun OverworldClusterMap(
    theme: OverworldTheme,
    viewModel: NavigationViewModel,
    mapState: NavigationMapState,
    cameraOptions: NavigationCameraOptions,
    /** The part of the cluster's map the car leaves clear of its own turn and time cards. */
    room: PaddingValues,
) {
  val uiState by viewModel.navigationUiState.collectAsState()
  val details by AppModule.themeStore.carDetails.collectAsState()
  val extras by AppModule.viewModel.extras.collectAsState()
  val trafficTiles = AppModule.traffic.flowTilesUrl?.takeIf { details.traffic }
  val planner by AppModule.viewModel.planner.collectAsState()
  Box(Modifier.fillMaxSize()) {
    // Roads and the route only: place icons are clutter at the cluster's size and distance. Flat
    // buildings and at most 30 frames a second: the cluster draws all drive long beside the main
    // screen, often unseen (the car shows it only in its map view), and two full 3D maps at once
    // were more than the phone needed to spend in a hot car.
    CarMapView(
        "cluster", theme, uiState, mapState, cameraOptions, trafficTiles, extras, details.copy(placeIcons = false, buildings3d = false, placeNames = false), planner.preview?.route?.geometry,
        maximumFps = CLUSTER_MAX_FPS,
    )
    if (theme.paperOverlay) PaperOverlay(strength = 0.75f)
    if (theme.skin == Skin.GTA6) {
      val variant by AppModule.viewModel.carMapVariant.collectAsState()
      ViMapLight(variant)
    }
    // No north (Gaurav, 24 Nov) and no waypoint riding round the edge (27 Nov: "the floating dot is
    // distracting") on the cluster: it only follows the road ahead, and the next turn is Android
    // Auto's small card there (see CarClusterScreen).
  }
}

/**
 * The car HUD's room: inside Android Auto's stable area, the part it keeps clear even while its
 * buttons show (Android's guidance for persistent content). It used the visible area, which changes
 * as those buttons come and go, so the HUD could resize at a touch. The top edge is pinned:
 * Android Auto's buttons only use the right side, and following the top made the cards jump.
 */
@Composable
fun carHudInsets(surfaceArea: SurfaceArea?): PaddingValues {
  // With a list open over the map, the stable area still takes in the list's side; the visible
  // area is what the list leaves, and the cards move over to it.
  val panel = CarTapTargets.panelOpen.value
  val area = (if (panel) surfaceArea?.visibleArea else null) ?: surfaceArea?.stableArea ?: return PaddingValues(0.dp)
  val surfaceSize = LocalWindowInfo.current.containerSize
  // In split screen the map is a smaller window with round corners, and the HUD's own margin
  // shrinks with the HUD: "Where to?" sat right in the corner and had its edge cut off in the
  // Curvv. A margin that doesn't shrink keeps the cards clear of the corner.
  val split = surfaceSize.width > 0 && area.width() < surfaceSize.width * 0.75f
  val corner = if (split) 16.dp else 0.dp
  return with(LocalDensity.current) {
    PaddingValues(
        start = area.left.coerceAtLeast(0).toDp() + corner,
        top = corner,
        end = (surfaceSize.width - area.right).coerceAtLeast(0).toDp(),
        bottom = (surfaceSize.height - area.bottom).coerceAtLeast(0).toDp(),
    )
  }
}

/** [hudScale] for the room [insets] leave on this car screen. */
@Composable
fun carHudScale(insets: PaddingValues): Float {
  val surfaceSize = LocalWindowInfo.current.containerSize
  return with(LocalDensity.current) {
    val width = (surfaceSize.width.toDp() - insets.calculateLeftPadding(LayoutDirection.Ltr) - insets.calculateRightPadding(LayoutDirection.Ltr)).value
    val height = (surfaceSize.height.toDp() - insets.calculateTopPadding() - insets.calculateBottomPadding()).value
    hudScale(width, height)
  }
}

/**
 * How much to shrink the car HUD for a map area of [widthDp] x [heightDp]: 1 on the Curvv (about
 * 1500 x 540 dp), less on smaller screens and split screens, never under 0.6 so it stays readable.
 */
fun hudScale(widthDp: Float, heightDp: Float): Float =
    minOf(1f, heightDp / HUD_DESIGN_HEIGHT_DP, widthDp / HUD_DESIGN_WIDTH_DP).coerceAtLeast(0.6f)

/** The smallest map area the HUD fits at full size: the turn card and time card stacked, plus the street. */
private const val HUD_DESIGN_HEIGHT_DP = 500f
private const val HUD_DESIGN_WIDTH_DP = 1000f

/**
 * The map itself, in its own function: the arrow glides every frame, and only this part should run
 * again for that, not the HUD and the paper drawn over it.
 */
@Composable
private fun CarMapView(
    /** This screen in the drive log: "car" or "cluster". */
    name: String,
    theme: OverworldTheme,
    uiState: NavigationUiState,
    mapState: NavigationMapState,
    cameraOptions: NavigationCameraOptions,
    trafficTiles: String?,
    extras: RouteExtras,
    details: MapDetails,
    previewRoute: List<GeographicCoordinate>?,
    /** A cap on frames a second (the cluster's); none for the main car screen. */
    maximumFps: Int? = null,
) {
  val context = LocalContext.current
  val variant by AppModule.viewModel.carMapVariant.collectAsState()
  val flat = !details.buildings3d
  val places = details.placeIcons
  val (builtFor, baseStyle) = rememberBuiltStyle(StyleKey(theme, car = true, trafficTiles, variant, flat, places, details.placeNames)) { k ->
    BaseStyle.Json(StyleCache.json(context, k.theme, k.car, k.trafficTiles, k.variant, k.flat, k.places, k.names))
  }
  val mapOptions = remember(maximumFps) { MapOptions(renderOptions = RenderOptions(maximumFps = maximumFps), ornamentOptions = OrnamentOptions.AllDisabled) }
  val smoothed = rememberSmoothedUiState(uiState)
  val shown = rememberDisplayedPosition(smoothed)
  FollowedMapView(name, baseStyle, mapState, smoothed, shown, northUp = false, mapOptions = mapOptions, cameraOptions = cameraOptions) {
    // Fresh layers for each style, as on the phone (crash switching to Red Dead mid-trip).
    key(baseStyle) {
      OverworldLayers(smoothed, shown, builtFor.theme, car = true, extras, details, previewRoute, null, style = baseStyle, headingUp = mapState.headingUp, glide = mapState.glide, camera = mapState.cameraState)
    }
  }
  RecenterGlideEffect(mapState)
}

/**
 * Ferrostar's map view with its camera on [shown], the glide the arrow follows (see
 * rememberCameraUiState). The gliding position is read here and nowhere above, so each frame of a
 * drive composes this and the map view again, not the screen around them.
 */
@Composable
private fun FollowedMapView(
    /** This screen in the drive log. */
    name: String,
    baseStyle: BaseStyle,
    mapState: NavigationMapState,
    uiState: NavigationUiState,
    shown: DisplayedPosition?,
    northUp: Boolean,
    mapOptions: MapOptions,
    cameraOptions: NavigationCameraOptions,
    onMapLongClick: (GeographicCoordinate, DpOffset) -> NavigationMapClickResult = { _, _ -> NavigationMapClickResult.Pass },
    onMapClick: (GeographicCoordinate, DpOffset) -> NavigationMapClickResult = { _, _ -> NavigationMapClickResult.Pass },
    content: @Composable @MaplibreComposable () -> Unit,
) {
  // Debug: the camera every frame (OwCam in logcat), to line a wiggle up with what moved it.
  androidx.compose.runtime.LaunchedEffect(mapState) {
    androidx.compose.runtime.snapshotFlow { mapState.cameraState.position }.collect { p ->
      if (FrameStats.perFrame) {
        android.util.Log.d(
            "OwCam",
            "m=${System.identityHashCode(mapState) % 1000} t=${android.os.SystemClock.uptimeMillis()} b=${"%.2f".format(p.bearing)} z=${"%.3f".format(p.zoom)} " +
                "lat=${"%.6f".format(p.target.latitude)} lng=${"%.6f".format(p.target.longitude)} mode=${mapState.cameraMode}",
        )
      }
    }
  }
  // Built again when it opened without its roads (see RoadsGuard).
  val guard = remember(mapState) { RoadsGuard(name) }
  key(guard.build) {
  FrameStatsProbe(name)
  RoadsWatch(guard, baseStyle, mapState.cameraState)
  NavigationMapView(
      baseStyle = if (guard.broken && guard.build == 0) withoutRoads(baseStyle) else baseStyle,
      navigationMapState = mapState,
      uiState = rememberCameraUiState(uiState, shown, northUp),
      mapOptions = mapOptions,
      navigationCameraOptions = cameraOptions,
      // The route is drawn by OverworldLayers, which trims it at the arrow; so is the arrow.
      routeOverlayBuilder = null,
      showDefaultPuck = false,
      onMapLongClick = onMapLongClick,
      onMapClick = onMapClick,
  ) { _ ->
    content()
  }
  }
  PreciseCameraBearing(mapState.cameraState, shown, enabled = !northUp)
}

/** Test copies only: [style] with its roads asked for at an address that has none (see [RoadsGuard.breakNext]). */
private fun withoutRoads(style: BaseStyle): BaseStyle =
    (style as? BaseStyle.Json)?.let { BaseStyle.Json(it.json.replace(Regex("""tiles\.openfreemap\.org\\?/planet"""), "tiles.openfreemap.org/none")) } ?: style

/**
 * Everything Overworld draws on the map, phone and car alike: the route (the preview, or on a
 * trip the road still ahead from the arrow), traffic on it, lights, cameras and incidents, the
 * waypoint and the arrow. On a trip this runs every frame.
 */
@Composable
@MaplibreComposable
private fun OverworldLayers(
    state: NavigationUiState,
    /** Where the arrow is drawn; the camera follows the same glide. */
    shown: DisplayedPosition?,
    theme: OverworldTheme,
    car: Boolean,
    extras: RouteExtras,
    details: MapDetails,
    previewRoute: List<GeographicCoordinate>?,
    pin: GeographicCoordinate?,
    /** The map style in use; the arrow and the near route resend their data when it changes. */
    style: Any,
    /** Whether the camera follows heading-up (see ThemedPuck). */
    headingUp: () -> Boolean,
    /** The map's re-centre, which aims at this arrow. */
    glide: RecenterGlide,
    /** The map's camera: Red Dead's contours are traced for the area round it. */
    camera: org.maplibre.compose.camera.CameraState,
) {
  SideEffect { glide.shown = shown }
  val tiles = org.maplibre.compose.sources.getBaseSource("omt") as? org.maplibre.compose.sources.VectorSource
  DisposableEffect(camera, tiles) {
    MapAnswers.watch(camera, tiles?.let(::nativeSource))
    onDispose { MapAnswers.watch(camera, null) }
  }
  // Red Dead's contour lines, from real ground heights (Contours.kt), fainter on the radar.
  if (theme.skin == Skin.RDR) {
    val variant by (if (car) AppModule.viewModel.carMapVariant else AppModule.viewModel.mapVariant).collectAsState()
    ContourLayer(camera, radar = com.thealgothrim.overworld.theme.isRadar(variant), car = car)
  }
  // GTA VI's two building shades, the same over every part of a building (BuildingShades.kt).
  if (theme.skin == Skin.GTA6) GroupedBuildingLayers((style as? org.maplibre.compose.style.BaseStyle.Json)?.json, camera)
  val trip = state.routeGeometry?.takeIf { state.isNavigating() && it.size >= 2 }
  val route = shown?.route
  if (trip != null && route != null) {
    ThemedRouteAhead(route, shown, theme, car, style, extras.bridges, extras.trafficSpans)
  } else if (previewRoute != null && previewRoute.size >= 2) {
    ThemedRouteLine(previewRoute, theme, car, extras.trafficSpans)
  }
  // A light the arrow is at drew over it, and a junction's two or three piled up on the car's
  // screen (Android Auto - 41, review 5 Dec). The game's radar shows nothing under the player, so the
  // lights within a few metres of the arrow are left out until it has passed them.
  val features = visibleFeatures(extras, details)
  val underArrow by
      remember(features, shown) {
        androidx.compose.runtime.derivedStateOf {
          val p = shown?.location?.position?.value ?: return@derivedStateOf emptySet<Int>()
          val at = GeographicCoordinate(p.latitude, p.longitude)
          features.indices.filterTo(HashSet()) {
            features[it].kind == com.thealgothrim.overworld.traffic.RoadFeatureKind.TRAFFIC_LIGHT &&
                com.thealgothrim.overworld.traffic.metres(features[it].at, at) < LIGHT_UNDER_ARROW_METRES
          }
        }
      }
  RoadFeatureLayers(remember(features, underArrow) { if (underArrow.isEmpty()) features else features.filterIndexed { i, _ -> i !in underArrow } }, theme, car)
  // The games put the waypoint where it was set, which can be off the road the route ends on;
  // Red Dead then dashes the last bit across open ground (Gaurav's capture 26), GTA VI in blocks as
  // wide as its route (launch captures 04, 46, 49), and Algothrim the same in crimson.
  val roadEnd = trip?.lastOrNull() ?: previewRoute?.lastOrNull() ?: pin
  val tripPlace by AppModule.viewModel.tripPlace.collectAsState()
  val place = if (trip != null) tripPlace else pin
  val offRoad = roadEnd != null && place != null && com.thealgothrim.overworld.traffic.metres(roadEnd, place) in OFF_ROAD_METRES
  val end = if (offRoad) place else roadEnd
  if (offRoad && theme.skin != Skin.GTA) ThemedLastLeg(roadEnd!!, place!!, theme, car)
  SavedPlacesLayer(theme, car, end)
  end?.let { ThemedDestination(it, theme, car) }
  // Stops added on the way (Nearby during a trip) get the waypoint marker too.
  (state.tripState as? TripState.Navigating)?.remainingWaypoints?.dropLast(1)?.forEachIndexed { i, stop ->
    ThemedDestination(stop.coordinate, theme, car, id = "ow-stop-$i")
  }
  // Under the flyovers like the route, except while on one; off a trip nothing says which, so on top.
  // Only near a flyover: under them is also under every raised building, and walking a lane in
  // Chhatarpur the buildings hid the arrow (24 Nov).
  val bridgesNow = extras.bridges
  val overBridge by
      androidx.compose.runtime.remember(shown, bridgesNow, extras.levels, trip != null) {
        androidx.compose.runtime.derivedStateOf {
          val along = shown?.along
          // Flyovers beside the route count too: the route can run on the road under one.
          val decks = bridgesNow + extras.levels?.parallels.orEmpty().filter { it.level == com.thealgothrim.overworld.routing.Level.BRIDGE }.map { it.from..it.to }
          trip == null || along == null || onFlyover(along, bridgesNow) || !nearFlyover(along, decks)
        }
      }
  shown?.let { ThemedPuck(it, theme, car, style, headingUp, overBridge = { overBridge }) }
}

/**
 * The map's place icon under a finger at [at] (a fingertip's width around it), as a place to pick:
 * its OpenStreetMap name and kind ("Restaurant"). Null where there's none, or it has no name.
 */
private fun placeAt(projection: CameraProjection, at: DpOffset): Place? {
  val r = 22.dp
  val box = DpRect(at.x - r, at.y - r, at.x + r, at.y + r)
  // Your own places first: Home over a shop that happens to share the spot.
  val hits =
      listOf(SAVED_LAYERS, setOf("poi-blips", "poi-blips-near", "poi-blips-close")).flatMap { runCatching { projection.queryRenderedFeatures(box, it) }.getOrNull().orEmpty() }
  for (f in hits) {
    val props = f.properties ?: continue
    fun text(key: String) = (props[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
    if (props.containsKey("detail")) {
      val point = f.geometry as? Point ?: continue
      return Place(text("name") ?: continue, text("detail").orEmpty(), GeographicCoordinate(point.latitude, point.longitude))
    }
    val name = text("name:${com.thealgothrim.overworld.lang.Lang.tag}") ?: text("name:en") ?: text("name_en") ?: text("name") ?: continue
    val point = f.geometry as? Point ?: continue
    val kind = (text("subclass") ?: text("class"))?.replace('_', ' ')?.replaceFirstChar { it.uppercase() } ?: "Place"
    return Place(name, kind, GeographicCoordinate(point.latitude, point.longitude))
  }
  return null
}

/** Whether the camera follows the car heading-up. */
private val NavigationMapState.headingUp: () -> Boolean
  get() = { cameraMode == NavigationCameraMode.FOLLOW_USER_WITH_BEARING }

/** Road features the map should show, per the Layers switches, with the cameras marked by hand. */
@Composable
fun visibleFeatures(extras: RouteExtras, details: MapDetails): List<RoadFeature> {
  val marked by AppModule.cameras.all.collectAsState()
  return remember(extras, details, marked) {
    buildList {
      if (details.signals) {
        addAll(extras.signals)
        marked.filterNot { com.thealgothrim.overworld.traffic.CameraBan.at(it.at) }.forEach { add(RoadFeature(RoadFeatureKind.SPEED_CAMERA, it.at)) }
      }
      if (details.incidents) addAll(extras.markedIncidents)
    }
  }
}

/** How near the arrow a traffic light is hidden (see OverworldLayers). */
private const val LIGHT_UNDER_ARROW_METRES = 40.0

/** The map's own gestures on the phone, all but tilt. */
private val PHONE_GESTURES = GestureOptions(isTiltEnabled = false)
private val PHONE_MAP_OPTIONS = MapOptions(gestureOptions = PHONE_GESTURES, ornamentOptions = OrnamentOptions.AllDisabled)

@Composable
private fun themedListsOn(): Boolean {
  val on by AppModule.themeStore.carThemedLists.collectAsState()
  return on
}

/** At most this many frames a second on the instrument cluster (see OverworldClusterMap). */
private const val CLUSTER_MAX_FPS = 30

/** What a map style is built from; a different one means a rebuilt style. */
data class StyleKey(
    val theme: OverworldTheme,
    val car: Boolean,
    val trafficTiles: String?,
    val variant: String?,
    val flat: Boolean,
    val places: Boolean,
    val names: Boolean,
    /** Towns and streets in the app's language (see StyleCache). */
    val lang: String = com.thealgothrim.overworld.lang.Lang.tag,
)

/**
 * The map style for [key]. The first is built at once, since the map needs one to start; after that
 * a change (a switch in the car's Settings, dusk coming) is built off the main thread while the old
 * style stays up. Built in the middle of drawing, it held up the frame the switch itself lit up in,
 * so the switches felt slow (7 Nov).
 */
@Composable
fun rememberMapStyle(key: StyleKey, build: (StyleKey) -> BaseStyle): BaseStyle = rememberBuiltStyle(key, build).second

/**
 * [rememberMapStyle] with the key the style on screen was built for. Draw the layers for that
 * key's theme, not the newest one: while a new world's style is still being built, its layers
 * (Red Dead's route, contours) went onto the old style, and MapLibre crashed when the new style
 * took them over ("Cannot add source twice", switching to Red Dead mid-trip, 21 Nov).
 */
@Composable
fun rememberBuiltStyle(key: StyleKey, build: (StyleKey) -> BaseStyle): Pair<StyleKey, BaseStyle> {
  // A new world is built at once, here: through the background build, a fast run of world picks
  // left GTA VI's buttons over Red Dead's map, the new world never built (Gaurav, 5 Dec). Only a
  // change within the world (dusk, a Layers switch) is built in the background.
  val built = remember(key.theme.id, key.car) { mutableStateOf(key to build(key)) }
  val latest by rememberUpdatedState(build)
  LaunchedEffect(key) {
    if (built.value.first == key) return@LaunchedEffect
    val style = withContext(Dispatchers.Default) { latest(key) }
    built.value = key to style
  }
  return built.value
}

/**
 * How far off the route's end the place may be and still get its own waypoint (and Red Dead's
 * dashed last leg): closer is the same spot, further is a bad match between place and road.
 */
private val OFF_ROAD_METRES = 15.0..1_500.0

/**
 * The left edge of Android Auto's cards, which end a small gap before the area it keeps clear
 * (its stable area) and are narrower in split screen, beside a media card, than full screen.
 * Measured in the DHU on the Curvv's screen, 21 Nov: full screen 17..513 px, split 647..1043 px,
 * stable area from 530 and 1060 px.
 */
@Composable
private fun aaCardStart(surfaceArea: SurfaceArea?): androidx.compose.ui.unit.Dp {
  val area = surfaceArea?.stableArea ?: return AA_CARD_GAP
  val width = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
  return with(LocalDensity.current) {
    val split = width > 0 && area.left > width * 0.45f
    (area.left.toDp() - AA_CARD_GAP - if (split) AA_CARD_WIDTH_SPLIT else AA_CARD_WIDTH).coerceAtLeast(0.dp)
  }
}

private val AA_CARD_GAP = 14.dp
private val AA_CARD_WIDTH = 397.dp
private val AA_CARD_WIDTH_SPLIT = 317.dp

/** Android Auto's time card and the gap under it, from the map's bottom (measured in the DHU, 21 Nov). */
private val AA_TIME_CARD_BLOCK = 102.dp

/**
 * Frames a second for the car screen's map. Left uncapped, MapLibre draws up to the PHONE's screen
 * rate (120 Hz on the S24 Ultra), but Android Auto streams the car screen at 30 or 60: on the
 * Curvv (30) the map drew about twice the frames the car could show, a whole core busy for
 * nothing (measured 3 Dec on the DHU: its render thread fell from 104% of a core to 52% at 30, at
 * the same 30 fps on screen), heating the phone until frames dropped below 30 (1 Dec: 23 fps,
 * "hot (severe)"). 60 while the phone is cool, for cars that stream 60; 30 from the first sign of
 * warmth, and it stays there until the car screen closes, so it can't flip back and forth.
 */
@Composable
private fun rememberCarFrameCap(): Int {
  val context = LocalContext.current
  var warm by remember { mutableStateOf(false) }
  DisposableEffect(context) {
    val power = context.getSystemService(android.os.PowerManager::class.java)
    val listener =
        android.os.PowerManager.OnThermalStatusChangedListener { status ->
          if (status >= android.os.PowerManager.THERMAL_STATUS_LIGHT && !warm) {
            warm = true
            com.thealgothrim.overworld.DriveLog.note("car: phone warm, car map held to $CAR_WARM_FPS fps")
          }
        }
    // Called at once with the current status.
    power?.addThermalStatusListener(listener)
    onDispose { power?.removeThermalStatusListener(listener) }
  }
  return if (warm) CAR_WARM_FPS else CAR_COOL_FPS
}

private const val CAR_COOL_FPS = 60
private const val CAR_WARM_FPS = 30
