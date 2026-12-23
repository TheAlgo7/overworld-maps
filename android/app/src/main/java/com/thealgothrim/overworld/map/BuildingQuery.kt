package com.thealgothrim.overworld.map

import android.util.Log
import java.util.WeakHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.compose.camera.CameraState
import org.maplibre.geojson.Feature

/**
 * Asks a map [source] for its features without ever holding the main thread.
 *
 * MapLibre answers a query on the map's render thread and blocks the caller, with no time limit,
 * until it does. That thread ends when the map leaves its window (or its graphics fail to start),
 * and a question put to it then is never answered: asked from the main thread, the whole app froze
 * (the biggest "not responding" group on Play, 0.7.0). So each question waits on a thread of its
 * own. One that is never answered costs that one idle thread, and nothing more is asked of the
 * source until it is.
 */
internal class BuildingQuery(private val ask: () -> List<Feature>?) {
  constructor(source: VectorSource, layer: String) : this({ query(source, layer) })

  private var last: CompletableDeferred<List<Feature>?>? = null

  /** The features, or null when the map didn't answer in time or the query failed. Called on the main thread. */
  suspend fun features(patience: Long = PATIENCE_MS): List<Feature>? {
    val before = last
    if (before != null && !before.isCompleted) withTimeoutOrNull(patience) { before.join() } ?: return null
    val answer = put()
    return withTimeoutOrNull(patience) { answer.await() }
  }

  /** Whether the map answers within [limit] ms. Holds the caller that long at most, a few ms as a rule. */
  fun answers(limit: Long = 400): Boolean {
    if (last?.isCompleted == false) return false
    val done = CountDownLatch(1)
    put().invokeOnCompletion { done.countDown() }
    return done.await(limit, TimeUnit.MILLISECONDS)
  }

  private fun put(): CompletableDeferred<List<Feature>?> {
    val answer = CompletableDeferred<List<Feature>?>()
    last = answer
    val asking = CountDownLatch(1)
    Thread(
            {
              asking.countDown()
              // Throwable, so a query too big for the memory left is given up, not a crash.
              answer.complete(runCatching(ask).onFailure { Log.w("OwBuildings", "query failed", it) }.getOrNull())
            },
            "OwBuildingQuery",
        )
        .apply { isDaemon = true }
        .start()
    // The map can only be taken down on the main thread, so the question is on its way before this
    // lets go of it (well under a millisecond).
    asking.await(20, TimeUnit.MILLISECONDS)
    return answer
  }

  private companion object {
    const val PATIENCE_MS = 4_000L

    /**
     * MapLibre's own native query. Its public wrapper only adds a check that debug builds ask from
     * the main thread, so it's called by name (kept in proguard-rules.pro).
     */
    private val native by lazy {
      VectorSource::class.java.getDeclaredMethod("querySourceFeatures", Array<String>::class.java, Array<Any>::class.java).apply { isAccessible = true }
    }

    fun query(source: VectorSource, layer: String): List<Feature>? =
        (native.invoke(source, arrayOf(layer), null) as? Array<*>)?.filterIsInstance<Feature>()
  }
}

/**
 * Whether a map still answers questions, asked before the ones that can only be put on the main
 * thread (the place under a finger, the map's index): with its render thread gone, a tap on the map
 * froze the app the same way (see [BuildingQuery]). Main thread only.
 */
internal object MapAnswers {
  private val probes = WeakHashMap<CameraState, BuildingQuery>()

  /** [source] is on [camera]'s map now; null when it has left it. */
  fun watch(camera: CameraState, source: VectorSource?) {
    // A layer no tile has: nothing to collect, so the answer is immediate.
    if (source == null) probes.remove(camera) else probes[camera] = BuildingQuery(source, "overworld-none")
  }

  fun check(camera: CameraState): Boolean = probes[camera]?.answers() ?: true
}
