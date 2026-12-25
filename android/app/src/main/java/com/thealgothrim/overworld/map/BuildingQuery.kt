package com.thealgothrim.overworld.map

import android.util.Log
import java.util.WeakHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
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
 *
 * MapLibre's answer is very big (every corner of every building is several objects: about 100 MB in
 * central Barcelona, of the 256 MB a phone gives the app), so [ask] turns it into something small on
 * that same thread, and no answer is held here once it's handed over.
 */
internal class BuildingQuery<T : Any>(private val ask: () -> T?) {
  /** Done once the last question is answered. Only that, never the answer: kept, it filled the memory until the next question. */
  private var last: Job? = null

  /** The answer, or null when the map didn't answer in time or the query failed. Called on the main thread. */
  suspend fun features(patience: Long = PATIENCE_MS): T? {
    val before = last
    if (before != null && !before.isCompleted) withTimeoutOrNull(patience) { before.join() } ?: return null
    val answer = put()
    return withTimeoutOrNull(patience) { answer.await() }
  }

  /** Whether the map answers within [limit] ms. Holds the caller that long at most, a few ms as a rule. */
  fun answers(limit: Long = 400): Boolean {
    if (last?.isCompleted == false) return false
    val done = CountDownLatch(1)
    put()
    last?.invokeOnCompletion { done.countDown() }
    return done.await(limit, TimeUnit.MILLISECONDS)
  }

  private fun put(): CompletableDeferred<T?> {
    val answer = CompletableDeferred<T?>()
    val answered = Job()
    last = answered
    val asking = CountDownLatch(1)
    Thread(
            {
              asking.countDown()
              // Throwable, so a query too big for the memory left is given up, not a crash.
              answer.complete(runCatching(ask).onFailure { Log.w("OwBuildings", "query failed", it) }.getOrNull())
              answered.complete()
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

  internal companion object {
    private const val PATIENCE_MS = 4_000L

    /**
     * MapLibre's own native query. Its public wrapper only adds a check that debug builds ask from
     * the main thread, so it's called by name (kept in proguard-rules.pro).
     */
    private val native by lazy {
      VectorSource::class.java.getDeclaredMethod("querySourceFeatures", Array<String>::class.java, Array<Any>::class.java).apply { isAccessible = true }
    }

    /** The buildings [source]'s map has loaded, as [BuildingShades.Footprint]s. */
    fun buildings(source: VectorSource) = BuildingQuery { query(source, "building")?.let(BuildingShades::footprints) }

    /** Whether [source]'s map has any road loaded. */
    fun roads(source: VectorSource) = BuildingQuery { query(source, "transportation")?.isNotEmpty() }

    /** Asks for a layer no tile has: nothing to collect, so the answer is immediate. */
    fun probe(source: VectorSource) = BuildingQuery { query(source, "overworld-none") }

    private fun query(source: VectorSource, layer: String): List<Feature>? =
        (native.invoke(source, arrayOf(layer), null) as? Array<*>)?.filterIsInstance<Feature>()
  }
}

/**
 * Whether a map still answers questions, asked before the ones that can only be put on the main
 * thread (the place under a finger, the map's index): with its render thread gone, a tap on the map
 * froze the app the same way (see [BuildingQuery]). Main thread only.
 */
internal object MapAnswers {
  private val probes = WeakHashMap<CameraState, BuildingQuery<*>>()
  private val sources = WeakHashMap<CameraState, VectorSource>()

  /** [source] is on [camera]'s map now; null when it has left it. */
  fun watch(camera: CameraState, source: VectorSource?) {
    if (source == null) {
      probes.remove(camera)
      sources.remove(camera)
    } else {
      probes[camera] = BuildingQuery.probe(source)
      sources[camera] = source
    }
  }

  /** The road source on [camera]'s map, null when the map has none. */
  fun source(camera: CameraState): VectorSource? = sources[camera]

  fun check(camera: CameraState): Boolean = probes[camera]?.answers() ?: true
}
