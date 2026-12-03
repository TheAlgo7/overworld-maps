package com.thealgothrim.overworld.map

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationCameraMode
import com.stadiamaps.ferrostar.maplibreui.runtime.NavigationMapState
import com.thealgothrim.overworld.theme.Skin
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2
import kotlinx.coroutines.delay

/**
 * How each game's map camera sits while driving, matched to the games: GTA VI's minimap is a steep
 * 3D view close in (Rockstar's Extended Look, 60° is MapLibre's limit); GTA V and Red Dead lean
 * back nearly as far, about as steep as Google Maps' driving view on Android Auto (Gaurav, 21 Nov:
 * 45° read as sitting far above; Red Dead's flat game minimap read as lifeless in the car).
 */
data class DriveCamera(val tilt: Double, val zoomOffset: Double)

val Skin.driveCamera: DriveCamera
  get() =
      when (this) {
        Skin.GTA -> DriveCamera(tilt = 55.0, zoomOffset = 0.0)
        Skin.RDR -> DriveCamera(tilt = 55.0, zoomOffset = 0.0)
        Skin.GTA6 -> DriveCamera(tilt = 60.0, zoomOffset = 0.4)
        // Algothrim stands its towers up too, so it takes GTA VI's steep view in close.
        Skin.ALGO -> DriveCamera(tilt = 60.0, zoomOffset = 0.4)
      }

/**
 * How far the following camera may pull back. The main car screen and the phone stay close in like
 * the games' minimaps; the instrument cluster's small map, seen past the steering wheel, pulls back
 * further at speed and frames turns from further out, so it reads at a glance.
 */
data class ZoomReach(val speed: Double, val frameOut: Double)

val SCREEN_REACH = ZoomReach(speed = 1.2, frameOut = MAX_FRAME_OUT)
val CLUSTER_REACH = ZoomReach(speed = 1.7, frameOut = 1.3)

/**
 * The zoom Google Maps would pick: closer in slow city traffic and before a turn, pulled back on a
 * fast straight road so more of it ahead shows. [base] is the zoom at about 40 km/h.
 */
fun autoZoom(base: Double, speedMs: Double?, toTurnMetres: Double?, reach: ZoomReach = SCREEN_REACH): Double {
  val kmh = (speedMs ?: 0.0) * 3.6
  // 20 km/h and under: base + 0.4. 110 km/h and over: base - 0.8 (the screen's reach). The games'
  // minimaps stay close in; pulled back further, the tilted 3D map turned into a sea of rooftops.
  var zoom = base + 0.4 - ((kmh - 20.0).coerceIn(0.0, 90.0) / 90.0) * reach.speed
  if (toTurnMetres != null) {
    // A long way to the next turn on a fast road: a little further out still.
    if (toTurnMetres > 2_000 && kmh > 50) zoom -= 0.3
    // The turn coming up from 1.5 km: out far enough to show it, as Google Maps frames the next
    // turn. Overworld used to notice it only 400 m out (Android navigation study, section 1).
    // Only at speed: in town, with a turn every few hundred metres, it pulled out after every
    // turn and back in before the next, a level and a half each way (Sameer, 3 Dec: "randomly it
    // starts zooming in and out").
    if (kmh >= FRAME_FROM_KMH && toTurnMetres in 400.0..1_500.0) {
      val framed = (base + log2(FRAME_METRES / toTurnMetres)).coerceAtLeast(base - reach.frameOut)
      zoom = minOf(zoom, framed)
    }
    // From 400 m out, come in to base + 0.8 by the last 80 m.
    val near = 1.0 - ((toTurnMetres - 80.0) / 320.0).coerceIn(0.0, 1.0)
    zoom += (base + 0.8 - zoom).coerceAtLeast(0.0) * near
  }
  return zoom
}

/** [speedMs] eased over about [SPEED_EASE_MS], so stop-and-go traffic doesn't pump the zoom. */
internal fun easeSpeed(previous: Double?, speedMs: Double?, dtMs: Long): Double? {
  if (speedMs == null) return previous
  if (previous == null) return speedMs
  return previous + (speedMs - previous) * (1 - exp(-dtMs / SPEED_EASE_MS))
}

/** The zoom to ease towards: [held] until [wanted] has moved [ZOOM_DEADBAND] away from it. */
internal fun steadyZoom(held: Double?, wanted: Double): Double = if (held == null || abs(wanted - held) >= ZOOM_DEADBAND) wanted else held

/**
 * Eases the following camera's zoom towards [autoZoom] while it follows heading-up. Ferrostar keeps
 * whatever zoom the camera has, so without this it never changed on its own. A zoom the driver set
 * (pinch or the + / - buttons) is left alone for [MANUAL_HOLD_MS], reported through [held]; a new
 * value in [release] (re-centre) hands the zoom straight back.
 */
@Composable
fun AutoZoomEffect(
    state: NavigationMapState,
    uiState: State<NavigationUiState>,
    base: Double,
    held: MutableState<Boolean>? = null,
    release: State<Long>? = null,
    zoomedAt: State<Long>? = null,
    reach: ZoomReach = SCREEN_REACH,
) {
  LaunchedEffect(state, base) {
    var written: Double? = null
    var heldUntil = 0L
    var lastFrame = 0L
    var arrived = false
    var wasNavigating = uiState.value.isNavigating()
    var released = release?.value
    var zoomed = zoomedAt?.value
    var speed: Double? = null
    var speedAt = 0L
    var steady: Double? = null
    fun report(on: Boolean) {
      if (held != null && held.value != on) held.value = on
    }
    while (true) {
      if (release != null && release.value != released) {
        released = release.value
        heldUntil = 0L
        written = null
      }
      // Where the driver's zooms are reported (the car: + / - and pinches), only those count: the
      // app's own zoom changes, at the start and end of a trip, aren't the driver's. The buttons'
      // zoom is animated, a little each frame, and would pass for this loop's own easing anyway.
      if (zoomedAt != null && zoomedAt.value != zoomed) {
        zoomed = zoomedAt.value
        heldUntil = System.currentTimeMillis() + MANUAL_HOLD_MS
      }
      // Where the zoom should be now, kept for the re-centre glide so it lands there (see below).
      val ui = uiState.value
      // A trip starting (or ending) is a new view, set at the default zoom: land on this one in a
      // step, as on opening. Eased, Start in the car crept in by 0.8 levels for 3 s (27 Nov, DHU).
      if (ui.isNavigating() != wasNavigating) {
        wasNavigating = ui.isNavigating()
        arrived = false
        steady = null
      }
      val clock = System.currentTimeMillis()
      speed = easeSpeed(speed, ui.location?.speed?.value, if (speedAt == 0L) 0L else clock - speedAt)
      speedAt = clock
      val target = steadyZoom(steady, autoZoom(base, speed, ui.progress?.distanceToNextManeuver?.takeIf { ui.isNavigating() }, reach))
      steady = target
      state.glide.autoZoom = target
      // The glide lands on this zoom itself. Easing in after it landed (on the camera's default
      // zoom, about one level out) took 2 to 4 s of zoom steps, each one re-laying the map's
      // labels and buildings: on the phone the car map fell from 118 to 65 fps every time, and in
      // Android Auto the car icon stuttered as it "settled" (24 Nov drive).
      if (state.glide.request != null) {
        written = null
        lastFrame = 0L
        withFrameMillis {}
        continue
      }
      val following = state.cameraMode == NavigationCameraMode.FOLLOW_USER_WITH_BEARING
      if (!following) {
        written = null
        lastFrame = 0L
        report(false)
        delay(300)
        continue
      }
      withFrameMillis {}
      val now = System.currentTimeMillis()
      val position = state.cameraState.position
      val w = written
      // Moved by someone else: the driver pinched, so hold off for a while.
      if (zoomedAt == null && w != null && abs(position.zoom - w) > 0.15) heldUntil = now + MANUAL_HOLD_MS
      report(now < heldUntil)
      if (now < heldUntil) {
        written = position.zoom
        lastFrame = now
        delay(250)
        continue
      }
      val dt = if (lastFrame == 0L) 16L else (now - lastFrame).coerceIn(1L, 250L)
      lastFrame = now
      val gap = target - position.zoom
      // The first frame of following goes straight to the zoom: eased at 0.6 levels a second, the
      // map opened in the car on the whole district and crept in for about four seconds.
      if (!arrived) {
        arrived = true
        state.cameraState.position = position.copy(zoom = target)
        written = target
        continue
      }
      if (abs(gap) < 0.01) {
        written = position.zoom
        delay(250)
        lastFrame = 0L
        continue
      }
      // Ease over about 2.5 s, never faster than 0.4 zoom levels a second: slow enough to read as
      // the camera settling, not the map jumping.
      val step = (gap * (1 - exp(-dt / 2500.0))).coerceIn(-0.4 * dt / 1000.0, 0.4 * dt / 1000.0)
      val next = position.zoom + step
      state.cameraState.position = position.copy(zoom = next)
      if (FrameStats.perFrame) android.util.Log.d("OwZoom", "t=${android.os.SystemClock.uptimeMillis()} zoom=${"%.3f".format(next)} target=${"%.2f".format(target)}")
      written = next
    }
  }
}

private const val MANUAL_HOLD_MS = 15_000L

/** Slower than this, a turn a kilometre ahead isn't worth pulling the camera out for. */
private const val FRAME_FROM_KMH = 40.0
private const val SPEED_EASE_MS = 5_000.0
/** Changes in the wanted zoom smaller than this are left alone. */
private const val ZOOM_DEADBAND = 0.25

/** A turn this far ahead fits at the base zoom; further away, the camera pulls back to keep it in view. */
private const val FRAME_METRES = 600.0
/** No further out than this to frame a turn: GTA VI pulled further back turned into a sea of rooftops. */
private const val MAX_FRAME_OUT = 0.8

/**
 * The game's tilt, looking more steeply down over the last [FLATTEN_METRES] before a turn so the
 * junction reads clearly, like Google Maps (about 60° cruising, 20° there). Back to the game's own
 * tilt once the turn is behind.
 */
fun turnTilt(camera: DriveCamera, toTurnMetres: Double?): Double =
    if (toTurnMetres != null && toTurnMetres < FLATTEN_METRES) camera.tilt * NEAR_TURN_TILT else camera.tilt

/** [turnTilt] for the following camera, eased over 2 s; changes once per turn, so the screen only redraws then. */
@Composable
fun rememberDriveTilt(camera: DriveCamera, uiState: State<NavigationUiState>): Double {
  val toTurn by remember(uiState) {
    derivedStateOf {
      val ui = uiState.value
      ui.progress?.distanceToNextManeuver?.takeIf { ui.isNavigating() && it < FLATTEN_METRES }
    }
  }
  val near = toTurn != null
  val tilt by animateFloatAsState(turnTilt(camera, if (near) 0.0 else null).toFloat(), tween(durationMillis = 2_000), label = "tilt")
  return tilt.toDouble()
}

private const val FLATTEN_METRES = 550.0
private const val NEAR_TURN_TILT = 0.75
