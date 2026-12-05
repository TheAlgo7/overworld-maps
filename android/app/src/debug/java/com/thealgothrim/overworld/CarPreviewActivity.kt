package com.thealgothrim.overworld

import android.graphics.Rect
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.stadiamaps.ferrostar.core.boundingBox
import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationCameraMode
import com.stadiamaps.ferrostar.maplibreui.runtime.navigationCameraOptions
import com.stadiamaps.ferrostar.ui.maplibre.car.app.runtime.SurfaceAreaTracker
import com.thealgothrim.overworld.car.safeStablePadding
import com.thealgothrim.overworld.map.AutoZoomEffect
import com.thealgothrim.overworld.map.driveCamera
import com.thealgothrim.overworld.map.glideRecenter
import com.thealgothrim.overworld.map.OverworldCarMap
import com.thealgothrim.overworld.map.OverworldClusterMap
import com.thealgothrim.overworld.map.rememberOverworldMapState

/**
 * Debug builds only: the Android Auto screen's map and game HUD in an ordinary activity, to check
 * a theme on the emulator without the phone and a head unit. Android Auto's own buttons and strips
 * aren't drawn. Set the emulator to the Curvv's screen first (1920x720 at 200 dpi):
 *
 *   adb shell wm size 1920x720 && adb shell wm density 200
 *   adb shell am start -n com.thealgothrim.overworld.debug/com.thealgothrim.overworld.CarPreviewActivity
 *
 * and back with `adb shell wm size reset && adb shell wm density reset`.
 *
 * `--ez cluster true` shows the instrument cluster's map instead (OverworldClusterMap), best at the
 * Desktop Head Unit's cluster size, 800x480 at 160 dpi.
 */
class CarPreviewActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    AppModule.init(this)
    // Like a car session opening its map: the start-up plays (CarMotion).
    if (savedInstanceState == null) com.thealgothrim.overworld.ui.CarMotion.startUpDue = true
    WindowCompat.setDecorFitsSystemWindows(window, false)
    WindowInsetsControllerCompat(window, window.decorView).apply {
      hide(WindowInsetsCompat.Type.systemBars())
      systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
    val cluster = intent.getBooleanExtra("cluster", false)
    setContent {
      val theme by AppModule.themeStore.carTheme.collectAsState()
      val viewModel = AppModule.viewModel
      val uiState by viewModel.navigationUiState.collectAsState()
      // The whole window stands in for the area Android Auto leaves free, as on the car screen.
      val surface = LocalWindowInfo.current.containerSize
      val area = Rect(0, 0, surface.width, surface.height)
      // The same camera as CarNavigationScreen: the game's tilt, the arrow low and right of centre.
      val driveCamera = theme.skin.driveCamera
      val zoom = 16.4 + driveCamera.zoomOffset
      // The cluster's arrow is centred across and 78% down (CarClusterScreen).
      val follow = safeStablePadding(area, top = if (cluster) 0.55f else 0.45f, start = if (cluster) 0f else 0.25f)
      val cameraOptions =
          navigationCameraOptions()
              .copy(
                  browsingPadding = if (cluster) follow else safeStablePadding(area),
                  navigationPadding = follow,
                  navigationZoom = zoom,
                  navigationTilt = driveCamera.tilt,
              )
      val state = rememberOverworldMapState(cameraOptions, initialCameraMode = NavigationCameraMode.FOLLOW_USER_WITH_BEARING)
      AutoZoomEffect(state, viewModel.navigationUiState.collectAsState(), base = zoom)
      val tracker = remember { SurfaceAreaTracker {} }
      val navigating = uiState.isNavigating()
      LaunchedEffect(navigating) {
        if (navigating) {
          state.cameraState.position = state.cameraState.position.copy(zoom = cameraOptions.navigationZoom)
          state.recenter(isNavigating = true)
        } else {
          state.cameraMode = NavigationCameraMode.FOLLOW_USER_WITH_BEARING
        }
      }
      // DEBUG_UI --es carcam overview|recenter: the car's overview button and the glide back.
      val carCam by com.thealgothrim.overworld.ui.DebugUi.carCamera.collectAsState()
      val overviewPadding = safeStablePadding(area)
      LaunchedEffect(carCam) {
        when (carCam) {
          "overview" -> viewModel.navigationUiState.value.routeGeometry?.boundingBox()?.let { state.showRouteOverview(boundingBox = it, paddingValues = overviewPadding) }
          "recenter" -> state.glideRecenter(isNavigating = navigating)
        }
        com.thealgothrim.overworld.ui.DebugUi.carCamera.value = null
      }
      if (cluster) OverworldClusterMap(theme, viewModel, state, cameraOptions, safeStablePadding(area))
      else OverworldCarMap(theme, viewModel, state, cameraOptions, tracker, panelActions)
    }
  }

  /** Enough for the themed panels to show here (DEBUG_PANEL); picks and searches do nothing. */
  private val panelActions =
      object : com.thealgothrim.overworld.ui.CarPanelActions {
        private fun open(p: com.thealgothrim.overworld.ui.CarPanel?) {
          com.thealgothrim.overworld.ui.CarPanels.open = p
        }

        override fun showNearby() = open(com.thealgothrim.overworld.ui.CarPanel.NearbyKinds)

        override fun showSaved() = open(com.thealgothrim.overworld.ui.CarPanel.Saved)

        override fun showSettings() = open(com.thealgothrim.overworld.ui.CarPanel.Settings)

        override fun search() = Unit

        override fun endTrip() = AppModule.viewModel.stopNavigation()

        override fun close() = open(null)

        override fun back() = open(com.thealgothrim.overworld.ui.CarPanel.NearbyKinds)

        override fun nearby(kind: com.thealgothrim.overworld.search.Nearby) = Unit

        override fun pickNearby(place: com.thealgothrim.overworld.search.Place) = Unit

        override fun pickSaved(place: com.thealgothrim.overworld.search.Place) = Unit
      }

  override fun onStart() {
    super.onStart()
    AppModule.viewModel.mapInView(true)
  }

  override fun onStop() {
    AppModule.viewModel.mapInView(false)
    super.onStop()
  }
}
