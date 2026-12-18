package com.thealgothrim.overworld

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Kilometres driven in each world, for the icons that unlock as you drive (his idea, 16 Dec 2026:
 * three icons per world, tier 1 first; see Work/Ongoing Apps Assets/Overworld Maps/New Icons). Counted from 0.7.2 on,
 * plus the Timeline's drives from before it for the all-worlds icons ([creditEarlier]).
 *
 * A stretch counts for the world on the car screen when Android Auto is up, else the phone's. Only
 * real driving: a fix accurate to 30 m, moving at 10 km/h or more, and no jump a car couldn't make
 * (a GPS teleport after a tunnel). Test drives don't count. Kept on the phone only.
 */
class WorldOdometer(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences("overworld-odometer", Context.MODE_PRIVATE)

  private val _km = MutableStateFlow(prefs.all.mapNotNull { (k, v) -> (v as? Float)?.let { k to it.toDouble() } }.toMap())
  /** Kilometres by world id ("gta5", "rdr2", "gta6", "algo"). */
  val km: StateFlow<Map<String, Double>> = _km.asStateFlow()

  private var unsaved = 0.0

  /** Adds [metres] driven in [world]; saved every half kilometre so a crash loses little. */
  @Synchronized
  fun add(world: String, metres: Double) {
    if (metres <= 0.0) return
    val next = _km.value + (world to ((_km.value[world] ?: 0.0) + metres / 1000.0))
    _km.value = next
    unsaved += metres
    if (unsaved >= 500.0) flush()
  }

  @Synchronized
  fun flush() {
    unsaved = 0.0
    prefs.edit { _km.value.forEach { (w, k) -> putFloat(w, k.toFloat()) } }
  }

  val totalKm: Double
    get() = _km.value.values.sum()

  /**
   * Once: driving from before the odometer, out of the Timeline (on the phone since 0.6.0), so people
   * who drove before 0.7.2 aren't starting from zero (his ask, 18 Dec). It goes under [EARLIER],
   * which only the all-worlds icons read: the Timeline never kept which world was on, and a guess
   * would hand out a world's icons for driving done in another. [timelineMetres] is every drive the
   * Timeline holds; what the odometer has counted since is taken off, so nothing counts twice.
   */
  @Synchronized
  fun creditEarlier(timelineMetres: Double) {
    if (prefs.getBoolean(KEY_EARLIER_DONE, false)) return
    val km = earlierKm(timelineMetres, _km.value.filterKeys { it != EARLIER }.values.sum())
    if (km >= 0.1) _km.value = _km.value + (EARLIER to km)
    prefs.edit {
      if (km >= 0.1) putFloat(EARLIER, km.toFloat())
      putBoolean(KEY_EARLIER_DONE, true)
    }
  }

  companion object {
    /** Not a world: kilometres from the Timeline before the odometer, for the all-worlds icons only. */
    const val EARLIER = "earlier"
    private const val KEY_EARLIER_DONE = "earlier_done"

    /** Kilometres in one world for its tier 1, 2 and 3 icons: a few days, two weeks, a month or two. */
    val WORLD_TIERS = listOf(50.0, 250.0, 1_000.0)

    /** The Overworld set belongs to no world: kilometres in all of them together. */
    val ALL_TIERS = listOf(100.0, 500.0, 2_000.0)

    /** Kilometres to credit from the Timeline's [timelineMetres] when the odometer already has [countedKm]. */
    fun earlierKm(timelineMetres: Double, countedKm: Double): Double = (timelineMetres / 1000.0 - countedKm).coerceAtLeast(0.0)

    /** Tiers (1 to 3) unlocked at [km]. */
    fun tiersUnlocked(km: Double, tiers: List<Double> = WORLD_TIERS): Int = tiers.count { km >= it }

    /** Kilometres still to go to the next tier, or null when all three are unlocked. */
    fun toNext(km: Double, tiers: List<Double> = WORLD_TIERS): Double? = tiers.firstOrNull { km < it }?.let { it - km }

    /** A fix-to-fix stretch that counts as driving, in metres, or 0. */
    fun driven(metres: Double, seconds: Double, speedMs: Double?, accuracy: Double?): Double {
      if (seconds <= 0.0 || seconds > 30.0) return 0.0
      if (accuracy == null || accuracy > 30.0) return 0.0
      val speed = speedMs ?: (metres / seconds)
      if (speed < 10 / 3.6) return 0.0
      // 70 m/s is 250 km/h: anything faster between two fixes is the GPS jumping, not the car.
      if (metres / seconds > 70.0) return 0.0
      return metres
    }
  }
}
