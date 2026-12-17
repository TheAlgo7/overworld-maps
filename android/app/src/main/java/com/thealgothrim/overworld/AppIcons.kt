package com.thealgothrim.overworld

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The launcher icons. Each world has its original icon (his refined set, 12 Nov 2026), three that
 * unlock as you drive in it (his set of 17 Dec 2026), and GTA V, Red Dead and GTA VI a bonus one,
 * free like Macca always was. The Overworld set belongs to no world: Real Roads, the app's own icon,
 * and three that unlock with kilometres in all worlds together. Each is an activity-alias of
 * MainActivity in the manifest with the launcher category; exactly one is enabled, and that is the
 * icon the phone shows. The art and its build: tools/make_icon.py.
 */
enum class AppIcon(
    val id: String,
    val alias: String,
    val label: String,
    /** The world it belongs to, or null for the Overworld set. */
    val world: String?,
    /** 0: free from the start. 1 to 3: unlocked by driving, at [unlockKm]. */
    val tier: Int,
    val preview: Int,
) {
  OVERWORLD("overworld", "IconOverworld", "Real Roads", null, 0, R.drawable.app_icon_overworld),
  OVERWORLD_1("overworld_1", "IconOverworld1", "Cartographer", null, 1, R.drawable.app_icon_overworld_1),
  OVERWORLD_2("overworld_2", "IconOverworld2", "Portal", null, 2, R.drawable.app_icon_overworld_2),
  OVERWORLD_3("overworld_3", "IconOverworld3", "Four Worlds", null, 3, R.drawable.app_icon_overworld_3),
  GTA5("gta5", "IconGta5", "Original", "gta5", 0, R.drawable.app_icon_gta5),
  GTA5_1("gta5_1", "IconGta5T1", "Key Art", "gta5", 1, R.drawable.app_icon_gta5_1),
  GTA5_2("gta5_2", "IconGta5T2", "Mint", "gta5", 2, R.drawable.app_icon_gta5_2),
  GTA5_3("gta5_3", "IconGta5T3", "Poster", "gta5", 3, R.drawable.app_icon_gta5_3),
  GTA5_CHOP("gta5_chop", "IconGta5Chop", "Chop", "gta5", 0, R.drawable.app_icon_gta5_chop),
  RDR2("rdr2", "IconRdr2", "Original", "rdr2", 0, R.drawable.app_icon_rdr2),
  RDR2_1("rdr2_1", "IconRdr2T1", "Trailhead", "rdr2", 1, R.drawable.app_icon_rdr2_1),
  RDR2_2("rdr2_2", "IconRdr2T2", "Deadeye", "rdr2", 2, R.drawable.app_icon_rdr2_2),
  RDR2_3("rdr2_3", "IconRdr2T3", "Last Ride", "rdr2", 3, R.drawable.app_icon_rdr2_3),
  RDR2_GANG("rdr2_gang", "IconRdr2Gang", "The Gang", "rdr2", 0, R.drawable.app_icon_rdr2_gang),
  GTA6("gta6", "IconGta6", "Original", "gta6", 0, R.drawable.app_icon_gta6),
  GTA6_1("gta6_1", "IconGta6T1", "Key Art", "gta6", 1, R.drawable.app_icon_gta6_1),
  GTA6_2("gta6_2", "IconGta6T2", "Ocean Drive", "gta6", 2, R.drawable.app_icon_gta6_2),
  GTA6_3("gta6_3", "IconGta6T3", "Offshore", "gta6", 3, R.drawable.app_icon_gta6_3),
  GTA6_MACCA("gta6_macca", "IconGta6Macca", "Macca", "gta6", 0, R.drawable.app_icon_gta6_macca),
  ALGO("algo", "IconAlgo", "Original", "algo", 0, R.drawable.app_icon_algo),
  ALGO_1("algo_1", "IconAlgoT1", "Crimson Stage", "algo", 1, R.drawable.app_icon_algo_1),
  ALGO_2("algo_2", "IconAlgoT2", "Editorial", "algo", 2, R.drawable.app_icon_algo_2),
  ALGO_3("algo_3", "IconAlgoT3", "Signature", "algo", 3, R.drawable.app_icon_algo_3);

  /** Kilometres that unlock it, or null when it is free. */
  val unlockKm: Double?
    get() = if (tier == 0) null else (if (world == null) WorldOdometer.ALL_TIERS else WorldOdometer.WORLD_TIERS)[tier - 1]

  /** The kilometres that count for it: its world's, or all worlds' for the Overworld set. */
  fun driven(km: Map<String, Double>): Double = if (world == null) km.values.sum() else km[world] ?: 0.0

  /** Free, driven far enough, or [owned]: bought, or opened with a code (icon ids, see [IconShop], [IconCodes]). */
  fun unlocked(km: Map<String, Double>, owned: Set<String> = emptySet()): Boolean = id in owned || unlockKm.let { it == null || driven(km) >= it }

  companion object {
    fun byId(id: String?): AppIcon? = entries.firstOrNull { it.id == id }

    /** Settings' rows, in the worlds' order: the Overworld set first. */
    val ROWS: List<String?> = listOf(null, "gta5", "rdr2", "gta6", "algo")

    /** A world's original icon (the Overworld set's is Real Roads). */
    fun original(world: String?): AppIcon =
        when (world) {
          null -> OVERWORLD
          "rdr2" -> RDR2
          "gta6" -> GTA6
          "algo" -> ALGO
          else -> GTA5
        }

    /**
     * Enabled in the manifest: GTA V's, the world a new install opens on, so a first install
     * doesn't change icon the first time it's left.
     */
    val MANIFEST_DEFAULT = GTA5
  }
}

/** What Settings > Display > App icon holds. */
data class IconChoice(
    /** On: the icon is the phone's world's (his ask, 13 Nov). Off: [manual] stays. */
    val followsWorld: Boolean,
    /** The icon picked by hand, kept while [followsWorld] is off. */
    val manual: AppIcon,
    /** Each world's icon when it follows the world, by world id; a world not in it shows its original. */
    val picks: Map<String, AppIcon>,
) {
  /** The icon for the phone's [world] now. */
  fun forWorld(world: String): AppIcon =
      if (!followsWorld) manual else picks[world]?.takeIf { it.world == world } ?: AppIcon.original(world)
}

/**
 * Picks the launcher icon and switches it. Switching enables one alias and disables the rest; it
 * waits until the app is out of view and no trip is on (see [apply]), because Android closes the
 * screen a disabled alias opened, and some home screens drop that alias's shortcut.
 */
class AppIcons(context: Context, private val km: () -> Map<String, Double>, private val owned: () -> Set<String> = { emptySet() }) {
  private val app = context.applicationContext
  private val prefs = app.getSharedPreferences("overworld", Context.MODE_PRIVATE)

  private val _choice =
      MutableStateFlow(
          IconChoice(
              followsWorld = prefs.getBoolean(KEY_FOLLOW, true),
              manual = AppIcon.byId(prefs.getString(KEY_MANUAL, null)) ?: AppIcon.MANIFEST_DEFAULT,
              picks =
                  AppIcon.ROWS.filterNotNull().mapNotNull { w ->
                    // Before 0.7.2 only GTA VI had two icons, kept under KEY_VI.
                    val id = prefs.getString(KEY_PICK + w, null) ?: if (w == "gta6") prefs.getString(KEY_VI, null) else null
                    AppIcon.byId(id)?.takeIf { it.world == w }?.let { w to it }
                  }.toMap(),
          )
      )
  val choice: StateFlow<IconChoice> = _choice.asStateFlow()

  /**
   * A tile tapped in Settings while the phone shows [world]. A world's icons all count as that
   * world's, so picking one of the phone's world keeps the icon following the world (and the world
   * remembers it); any other is a pick by hand. Locked icons can't be picked.
   */
  fun pick(icon: AppIcon, world: String) {
    if (!icon.unlocked(km(), owned())) return
    val c = _choice.value
    val picks = icon.world?.let { c.picks + (it to icon) } ?: c.picks
    save(if (c.followsWorld && icon.world == world) c.copy(picks = picks) else c.copy(followsWorld = false, manual = icon, picks = picks))
  }

  /** The follow switch. Off keeps the icon the world has now. */
  fun setFollowsWorld(on: Boolean, world: String) {
    val c = _choice.value
    save(if (on) c.copy(followsWorld = true) else c.copy(followsWorld = false, manual = c.forWorld(world)))
  }

  private fun save(c: IconChoice) {
    _choice.value = c
    prefs.edit {
      putBoolean(KEY_FOLLOW, c.followsWorld)
      putString(KEY_MANUAL, c.manual.id)
      c.picks.forEach { (w, icon) -> putString(KEY_PICK + w, icon.id) }
    }
  }

  /** The icon the launcher shows now. */
  fun inUse(): AppIcon = AppIcon.entries.firstOrNull { enabled(it) } ?: AppIcon.MANIFEST_DEFAULT

  /**
   * Makes the launcher show the icon for [world]. Only when it differs, so this is a few cheap
   * look-ups on every call. Called as the phone's screen leaves view, with no trip running: Android
   * removes the task a disabled alias started, and mid-drive that would close the map.
   */
  fun apply(world: String) {
    val picked = _choice.value.forWorld(world)
    // Kilometres lost with the app's data, or a refunded purchase.
    val want = if (picked.unlocked(km(), owned())) picked else AppIcon.original(picked.world)
    if (enabled(want) && AppIcon.entries.none { it != want && enabled(it) }) return
    val pm = app.packageManager
    // The new one first, so there is never a moment with no launcher icon at all.
    runCatching { pm.setComponentEnabledSetting(component(want), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP) }
    AppIcon.entries.filter { it != want }.forEach { other ->
      runCatching { pm.setComponentEnabledSetting(component(other), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP) }
    }
  }

  private fun enabled(icon: AppIcon): Boolean =
      when (app.packageManager.getComponentEnabledSetting(component(icon))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == AppIcon.MANIFEST_DEFAULT
        else -> false
      }

  // The aliases are named in the code's package; the debug build's application id adds ".debug".
  private fun component(icon: AppIcon) = ComponentName(app.packageName, "com.thealgothrim.overworld.${icon.alias}")

  private companion object {
    const val KEY_FOLLOW = "icon_follows_world"
    const val KEY_MANUAL = "app_icon"
    const val KEY_VI = "app_icon_vi"
    const val KEY_PICK = "app_icon_world_"
  }
}
