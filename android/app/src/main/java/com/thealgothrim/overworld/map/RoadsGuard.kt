package com.thealgothrim.overworld.map

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.DriveLog
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import okhttp3.Interceptor
import okhttp3.Response
import org.maplibre.android.maps.MapView
import org.maplibre.android.tile.TileOperation
import org.maplibre.compose.camera.CameraState

/**
 * Makes sure a map that opened has its roads. On the 24 Dec drive the car map came back from another
 * app without any, GPS and the trip both fine, and only ending the trip and picking the place again
 * brought them back. Android Auto throws the map away each time it's covered, so it opens some 35
 * times in a drive, and nothing noticed or logged the one that failed.
 *
 * MapLibre says when each tile is ready to draw. None from OpenFreeMap (the source every road is
 * in) a while after opening, and none found in the map either: the map is built again, the way
 * covering and reopening it does, at most [WAITS_MS] times. Without internet it's left to wait,
 * since MapLibre asks again itself. Either way the drive log says what happened.
 */
internal class RoadsGuard(val name: String) {
  /** Goes up when the phone's map has to be built again. */
  var build by mutableIntStateOf(0)
  /** A road tile is ready on the map now. Set from MapLibre's threads. */
  @Volatile var ready = false
  @Volatile var failure: String? = null
  private val count = counts.getOrPut(name) { Count() }
  /** Rebuilds since this screen was opened: each opening gets its full number of tries. */
  val tries: Int
    get() = count.tries
  /** Test copies: this map opens with a road source that doesn't exist. */
  val broken = breakNext && (!count.rebuilding || count.tries == 0)

  /** The map came on screen; true when that's a rebuild of our own. */
  fun opened(): Boolean {
    val ours = count.rebuilding
    count.rebuilding = false
    if (!ours) count.tries = 0
    ready = false
    return ours
  }

  /**
   * Whether this screen's map can be built again. The phone swaps in a new map. Android Auto's map
   * can't be swapped inside its screen (the new one never got its style and stayed grey, DHU, 25
   * Dec): it takes its surface again, as when it's covered and reopened. The cluster only waits.
   */
  val canRebuild: Boolean
    get() = name == "phone" || (name == "car" && carAgain != null)

  fun rebuild() {
    count.tries++
    count.rebuilding = true
    if (name == "phone") build++ else carAgain?.let { android.os.Handler(android.os.Looper.getMainLooper()).post(it) }
  }

  /** Outlives the map: in the car a rebuild starts the whole screen over. Touched only on the main thread. */
  private class Count {
    var tries = 0
    var rebuilding = false
  }

  companion object {
    private val counts = HashMap<String, Count>()
    /** The car screen takes its surface again (see car/TapThroughSurface.kt); null with no surface. */
    @Volatile var carAgain: Runnable? = null
    /** Test copies only (DEBUG_UI --ez noroads true): every map that opens has no roads at first, until it's set false. */
    @Volatile var breakNext = false
  }
}

/** Watches this build of the map for its roads (see [RoadsGuard]). Inside the key of its build. */
@Composable
internal fun RoadsWatch(guard: RoadsGuard, style: Any, camera: CameraState) {
  val view = LocalView.current
  val owner = LocalLifecycleOwner.current
  DisposableEffect(view, guard) {
    guard.ready = false
    guard.failure = null
    val tiles =
        MapView.OnTileActionListener { op, _, _, _, _, _, source ->
          if (source == ROADS_SOURCE && op == TileOperation.EndParse) guard.ready = true
        }
    val failed = MapView.OnDidFailLoadingMapListener { guard.failure = it }
    var map: MapView? = null
    var tries = 0
    val finder =
        object : Runnable {
          override fun run() {
            map = findMapView(view.rootView)
            map?.apply {
              addOnTileActionListener(tiles)
              addOnDidFailLoadingMapListener(failed)
            } ?: run { if (++tries < 80) view.postDelayed(this, 100) }
          }
        }
    view.post(finder)
    onDispose {
      view.removeCallbacks(finder)
      map?.removeOnTileActionListener(tiles)
      map?.removeOnDidFailLoadingMapListener(failed)
    }
  }
  // The style too: a new one loads its tiles again.
  LaunchedEffect(guard, style, owner) {
    var said = false
    // Only while the map is on screen: a covered phone map loads nothing.
    owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
      val opened = SystemClock.elapsedRealtime()
      // What a map had before it was covered says nothing about now.
      val rebuilt = guard.opened()
      if (!rebuilt) DriveLog.note("map: ${guard.name} opened")
      fun seconds() = (SystemClock.elapsedRealtime() - opened) / 1000
      while (true) {
        val wait = roadsWait(guard.tries)
        val until = SystemClock.elapsedRealtime() + wait
        while (!guard.ready && SystemClock.elapsedRealtime() < until) delay(200)
        // The listener can come a moment after the first tiles: the map itself has the last word.
        val source = MapAnswers.source(camera)
        val roads = if (guard.ready) true else source?.let { BuildingQuery.roads(it).features() } == true
        if (roads) {
          if (said || rebuilt) DriveLog.note("map: ${guard.name} has its roads now, ${seconds()} s after ${if (rebuilt) "being built again" else "opening"}")
          return@repeatOnLifecycle
        }
        val online = online()
        val again = guard.canRebuild && roadsAgain(guard.tries, online)
        if (!said) {
          said = true
          DriveLog.note(
              "map: ${guard.name} has no roads ${seconds()} s after opening (${if (source == null) "no road source on the map" else "road source there, no tiles"}" +
                  "${guard.failure?.let { ", map error: $it" }.orEmpty()}; ${TileServer.summary()}; internet ${if (online) "on" else "off"})" +
                  if (again) ", building the map again" else ", waiting"
          )
        }
        if (again) {
          guard.rebuild()
          return@repeatOnLifecycle
        }
      }
    }
  }
}

/** How long a map gets for its roads before it's built again; longer each time, for a slow connection. */
internal fun roadsWait(build: Int): Long = WAITS_MS[build.coerceIn(0, WAITS_MS.lastIndex)]

/** Whether to build the map again after [build] rebuilds: not without internet, and not for ever. */
internal fun roadsAgain(build: Int, online: Boolean): Boolean = online && build < WAITS_MS.size

private val WAITS_MS = longArrayOf(6_000, 12_000, 20_000)
internal const val ROADS_SOURCE = "omt"

private fun online(): Boolean =
    runCatching {
          val cm = AppModule.context.getSystemService(ConnectivityManager::class.java)
          cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        }
        .getOrDefault(true)

/** What the road tile server has answered the maps since the app started, for the drive log. */
object TileServer : Interceptor {
  private val asked = AtomicInteger()
  private val answered = AtomicInteger()
  private val failed = AtomicInteger()
  @Volatile private var lastFailure: String? = null

  override fun intercept(chain: Interceptor.Chain): Response {
    if (chain.request().url.host != "tiles.openfreemap.org") return chain.proceed(chain.request())
    asked.incrementAndGet()
    try {
      val response = chain.proceed(chain.request())
      // 304: what the phone has is still current.
      if (response.isSuccessful || response.code == 304) answered.incrementAndGet() else fail("HTTP ${response.code}")
      return response
    } catch (e: Throwable) {
      // A tile no longer needed (the map moved on or closed) is called off, not failed.
      if (chain.call().isCanceled()) asked.decrementAndGet() else fail(e.javaClass.simpleName)
      throw e
    }
  }

  private fun fail(why: String) {
    failed.incrementAndGet()
    lastFailure = why
  }

  fun summary(): String {
    val waiting = (asked.get() - answered.get() - failed.get()).coerceAtLeast(0)
    return "tile server asked ${asked.get()}, answered ${answered.get()}, failed ${failed.get()}${lastFailure?.let { " (last $it)" }.orEmpty()}, waiting $waiting"
  }
}
