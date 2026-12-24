package com.thealgothrim.overworld.theme

import com.thealgothrim.overworld.lang.Lang
import com.thealgothrim.overworld.lang.tr
import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.edit
import com.thealgothrim.overworld.R
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The HUD's type: GTA's condensed face, Red Dead's serif, or Algothrim's Montserrat ([SANS]). */
enum class HudFont { CONDENSED, SERIF, SANS }

/** The palette GTA V and Red Dead use while driving: their radar, not the pause map. */
const val RADAR = "radar"

/** A radar palette: GTA V's and Red Dead's "radar", or one of GTA VI's ("radar", "radar-night"). */
fun isRadar(variant: String?): Boolean = variant == RADAR || variant?.startsWith("$RADAR-") == true

/**
 * Which interface the app wears: GTA V's menus and HUD, Red Dead's, GTA VI's, or Algothrim's
 * ([ALGO]: Gaurav's own world, thealgothrim.com's black and crimson, 30 Nov 2026).
 */
enum class Skin { GTA, RDR, GTA6, ALGO }

/**
 * A palette of a theme's map with its own style files: GTA VI's night, or the radar GTA V
 * and Red Dead show while driving ("radar").
 */
data class MapVariant(val page: Color, val land: Color, val dark: Boolean)

/** One map identity. The values come from prototype/themes.js via tools/export-android.mjs. */
data class OverworldTheme(
    val id: String,
    val name: String,
    val skin: Skin,
    val blurb: String,
    val dark: Boolean,
    val font: HudFont,
    val uppercase: Boolean,
    val land: Color,
    val routeLine: Color,
    val routeCasing: Color,
    val routeGlow: Color?,
    /** Metres over which the route fades in ahead of the arrow (GTA VI); 0 starts it solid. */
    val routeFade: Double,
    /**
     * GTA VI's route has a brighter edge each side, [routeCasing] in colour and this share of the
     * route's width; 0 draws the casing as a classic outline around the line.
     */
    val routeEdge: Float,
    /** Red Dead's route: a chalky red band with grain, no outline (ThemedLayers' chalk pattern). */
    val routeChalk: Boolean = false,
    /** Waypoint marker shape: "diamond", "quatrefoil" (GTA V), "crossring" (RDR2) or "dot" (GTA VI). */
    val blipShape: String,
    val blipFill: Color,
    val blipCenter: Color,
    val blipStroke: Color,
    val hudBg: Color,
    val hudFg: Color,
    val hudSub: Color,
    val hudAccent: Color,
    val hudGood: Color,
    val hudBorder: Color,
    val carCard: Color,
    val page: Color,
    val paperOverlay: Boolean,
    /** Other palettes by name: time of day ("night"; the base is the day) and "radar". */
    val variants: Map<String, MapVariant>,
    /** The map raises its buildings (GTA VI); the Layers sheet can lay them flat. */
    val buildings3d: Boolean,
    /** The sea is shaded by depth from Open Waters' Seascape, which the map credit names. */
    val seaDepth: Boolean = false,
    /** The car shows the game's minimap ([RADAR] palettes) all the time, not the pause map (GTA VI). */
    val carRadar: Boolean = false,
) {
  /**
   * The phone style, or the calmer car cut (wider roads, no texture or glow, fewer labels), in the
   * palette for [variant] when the theme has one.
   */
  fun styleAsset(car: Boolean, variant: String? = null): String {
    val v = variant?.takeIf { it in variants }
    return "styles/$id${v?.let { "-$it" }.orEmpty()}${if (car) "-car" else ""}.json"
  }

  /** The map has day and night palettes (GTA VI), so Settings offers Time of day. */
  val timeOfDay: Boolean
    get() = variants.keys.any { !isRadar(it) }

  /** The map turns into the game's radar on a trip: see OverworldViewModel.mapVariant. */
  val hasRadar: Boolean
    get() = RADAR in variants

  /**
   * The radar for a phone trip when the time of day says [timeVariant] ("night", null for day):
   * GTA VI keeps a minimap for each ("radar", "radar-night"); GTA V and Red Dead have one.
   */
  fun radarFor(timeVariant: String?): String =
      timeVariant?.let { "$RADAR-$it" }?.takeIf { it in variants } ?: RADAR

  /** Whether the map is dark in [variant] (light text over it, not dark). */
  fun isDark(variant: String?) = variant?.let { variants[it]?.dark } ?: dark

  /** What shows behind the map while it loads, in [variant]. */
  fun pageFor(variant: String?) = variant?.let { variants[it]?.page } ?: page

  fun display(text: String) = if (uppercase) text.uppercase() else text
}

val HudFont.family: FontFamily
  get() =
      when (this) {
        HudFont.CONDENSED -> GameFonts.condensed
        HudFont.SERIF -> GameFonts.lino
        HudFont.SANS -> com.thealgothrim.overworld.ui.algo.Algo.sansSemiBold
      }

val HudFont.weight: FontWeight
  get() = if (this == HudFont.SERIF) FontWeight.Normal else FontWeight.SemiBold

val HudFont.style: FontStyle
  get() = FontStyle.Normal

/** Plain UI text around the map. */
val UiFont =
    FontFamily(
        Font(R.font.barlow_regular, FontWeight.Normal),
        Font(R.font.barlow_medium, FontWeight.Medium),
        Font(R.font.barlow_semibold, FontWeight.SemiBold),
    )

/**
 * Map details the Layers sheet switches. [buildings3d]: raised buildings in themes that have them
 * (GTA VI); off draws them flat, which is lighter work for the phone.
 */
data class MapDetails(
    val traffic: Boolean,
    val signals: Boolean,
    val incidents: Boolean,
    val buildings3d: Boolean = true,
    /** The game's shop and place icons. */
    val placeIcons: Boolean = true,
    /** The minimap's north marker on the map's edge (Red Dead: the rim's four letters). */
    val north: Boolean = true,
    /** Towns, cities and areas by name. Off, as the games draw their maps; Red Dead's big map always has them. */
    val placeNames: Boolean = false,
) {
  /** These details with whatever changed from [was] to [now] changed the same way, and nothing else. */
  fun changedLike(was: MapDetails, now: MapDetails): MapDetails =
      MapDetails(
          traffic = if (was.traffic != now.traffic) now.traffic else traffic,
          signals = if (was.signals != now.signals) now.signals else signals,
          incidents = if (was.incidents != now.incidents) now.incidents else incidents,
          buildings3d = if (was.buildings3d != now.buildings3d) now.buildings3d else buildings3d,
          placeIcons = if (was.placeIcons != now.placeIcons) now.placeIcons else placeIcons,
          north = if (was.north != now.north) now.north else north,
          placeNames = if (was.placeNames != now.placeNames) now.placeNames else placeNames,
      )
}

/** The time-of-day setting for themes with day and night palettes. A saved "DUSK" (before 3 Dec) reads as Auto. */
enum class MapTime(private val en: String) {
  AUTO("Auto"),
  DAY("Day"),
  NIGHT("Night");

  val label: String
    get() = tr(en)

  /** The palette to use, given what the sun says ([bySun]): null is the day palette. */
  fun variant(bySun: String?): String? =
      when (this) {
        AUTO -> bySun
        DAY -> null
        NIGHT -> "night"
      }

  /**
   * The car screen's palette. There Auto follows the car's headlights, the day and night Android
   * Auto reports from the light switch or light sensor (the same switch that recolours its own
   * cards): the night map the moment the car says night, as Android for Cars rule MR-1 asks of
   * every map. With the lights off it's the day map. [carDark] is null until a car has reported;
   * Auto follows the sun till then.
   */
  fun carVariant(carDark: Boolean?, bySun: String?): String? =
      if (this == AUTO && carDark != null) {
        if (carDark) "night" else null
      } else variant(bySun)

  fun next() = entries[(ordinal + 1) % entries.size]
}

/**
 * The selected theme and map settings. The phone and the Android Auto screen each keep their own
 * (GTA V on the phone, GTA VI in the car, say), but while [linked] (the default since 0.7.2) a
 * change on either one is made on both: on the 11 Dec drive the car kept a world and layers he had
 * changed on the phone, and that read as the settings not working.
 */
class ThemeStore(context: Context) {
  private val prefs = context.getSharedPreferences("overworld", Context.MODE_PRIVATE)
  private val _linked = MutableStateFlow(prefs.getBoolean(KEY_LINKED, true))
  /**
   * The route's colour per world: the main one, or the others each game draws (measured 23 Nov):
   * GTA V's yellow mission route with its yellow destination disc, Red Dead's yellow objective and
   * blue routes with its ring-and-cross marker in that colour, GTA VI's cyan for a destination you
   * set yourself. Applies to the phone and the car.
   */
  private fun routeChoice(id: String): Int = prefs.getInt("$KEY_ROUTE_COLOUR$id", 0)

  private fun styled(t: OverworldTheme): OverworldTheme = withRoute(t, routeChoice(t.id))

  private fun withRoute(t: OverworldTheme, choice: Int): OverworldTheme {
    val alt = ROUTE_COLOURS[t.id]?.getOrNull(choice)?.takeIf { it.line != null } ?: return t
    return t.copy(
        // The edge: the colour's own, else the line's where the world's edge is its line (GTA V),
        // else the world's (Red Dead's none).
        routeLine = alt.line!!,
        routeCasing = alt.casing ?: if (t.routeCasing == t.routeLine) alt.line else t.routeCasing,
        blipShape = alt.shape ?: t.blipShape, blipFill = alt.line, blipCenter = alt.center ?: alt.line,
        blipStroke = alt.stroke ?: t.blipStroke,
    )
  }

  /** One route colour as Settings shows it: its name, the line and its edge, over the world's ground. */
  data class RouteLook(val name: String, val line: Color, val casing: Color, val ground: Color)

  /** The route colours [theme] offers as swatches, first the main one. */
  fun routeLooks(theme: OverworldTheme): List<RouteLook> {
    val base = byId(theme.id)
    return ROUTE_COLOURS[theme.id].orEmpty().mapIndexed { i, c -> withRoute(base, i).let { RouteLook(tr(c.name), it.routeLine, it.routeCasing, base.page) } }
  }

  /** The route colours [theme] offers, first the main one; empty when it has only one. */
  fun routeColours(theme: OverworldTheme): List<String> = ROUTE_COLOURS[theme.id]?.map { tr(it.name) }.orEmpty()

  private val _routeColour = MutableStateFlow(0)
  /** Bumps when a route colour changes, so Settings reads [routeColourOf] again. */
  val routeColourChanged: StateFlow<Int> = _routeColour.asStateFlow()

  fun routeColourOf(theme: OverworldTheme): Int = routeChoice(theme.id)

  fun setRouteColour(theme: OverworldTheme, choice: Int) {
    prefs.edit { putInt("$KEY_ROUTE_COLOUR${theme.id}", choice) }
    _routeColour.value++
    _theme.value = styled(byId(_theme.value.id))
    _carTheme.value = styled(byId(_carTheme.value.id))
  }

  private val _theme = MutableStateFlow(styled(byId(prefs.getString(KEY, null))))
  val theme: StateFlow<OverworldTheme> = _theme.asStateFlow()

  fun select(id: String) {
    _theme.value = styled(byId(id))
    prefs.edit { putString(KEY, id) }
    if (_linked.value && _carTheme.value.id != id) selectCar(id)
  }

  fun cycle() {
    val i = THEMES.indexOfFirst { it.id == _theme.value.id }
    select(THEMES[(i + 1) % THEMES.size].id)
  }

  // A theme picked on the phone carries over to the car as before. A first install starts the car on
  // GTA VI, the theme with both a day and a night map, so the car screen follows the car's day and
  // night from the start (Android for Cars rule MR-1); GTA V's map is always dark, Red Dead's always paper.
  private val _carTheme = MutableStateFlow(styled(byId(prefs.getString(KEY_CAR_THEME, null) ?: prefs.getString(KEY, null) ?: CAR_FIRST_THEME)))
  /** The car screen's theme (and its instrument cluster's). */
  val carTheme: StateFlow<OverworldTheme> = _carTheme.asStateFlow()

  fun selectCar(id: String) {
    _carTheme.value = styled(byId(id))
    prefs.edit { putString(KEY_CAR_THEME, id) }
    if (_linked.value && _theme.value.id != id) select(id)
  }

  fun cycleCar() {
    val i = THEMES.indexOfFirst { it.id == _carTheme.value.id }
    selectCar(THEMES[(i + 1) % THEMES.size].id)
  }

  /**
   * Whether this build may draw the old game HUD and Overworld's own lists on the car screen. Play
   * builds can't: Android Auto's rule NF-2 keeps the turn, lanes and arrival time in its own cards,
   * and the map for the map and the drive's own information (the speed, the limit, cameras and
   * hazards ahead). Play flagged 0.5.10's HUD on 18 Nov 2026. Test builds keep both, off unless
   * switched on, for footage of the old look.
   */
  val carGameHudAllowed: Boolean = com.thealgothrim.overworld.BuildConfig.CAR_GAME_HUD

  private val _carGameHud = MutableStateFlow(carGameHudAllowed && prefs.getBoolean(KEY_CAR_HUD, false))
  /**
   * Car screen style while navigating. true (test builds only): the old game HUD drawn on the map,
   * Android Auto's turn and ETA cards not sent. false: Android Auto's cards in the world's colour
   * with its own turn arrows, and the speed, limit sign and alerts drawn on the map in the game's art.
   */
  val carGameHud: StateFlow<Boolean> = _carGameHud.asStateFlow()

  fun setCarGameHud(on: Boolean) {
    if (!carGameHudAllowed) return
    _carGameHud.value = on
    prefs.edit { putBoolean(KEY_CAR_HUD, on) }
  }

  private val _carCamButton = MutableStateFlow(prefs.getBoolean(KEY_CAR_CAM, false))
  /** + Cam on the car screen, for marking a speed camera as it's passed. Off unless turned on; even on, it shows only after a touch. */
  val carCamButton: StateFlow<Boolean> = _carCamButton.asStateFlow()

  fun setCarCamButton(on: Boolean) {
    _carCamButton.value = on
    prefs.edit { putBoolean(KEY_CAR_CAM, on) }
  }

  private val _carThemedLists = MutableStateFlow(carGameHudAllowed && prefs.getBoolean(KEY_CAR_LISTS, false))
  /**
   * The car's Settings, Saved and Nearby drawn by Overworld in the theme, over the map (test builds
   * only, see [carGameHudAllowed]). Off: Android Auto's own lists beside the map, with the world's
   * icons on their rows.
   */
  val carThemedLists: StateFlow<Boolean> = _carThemedLists.asStateFlow()

  fun setCarThemedLists(on: Boolean) {
    if (!carGameHudAllowed) return
    _carThemedLists.value = on
    prefs.edit { putBoolean(KEY_CAR_LISTS, on) }
  }

  private val _useGoogle = MutableStateFlow(prefs.getBoolean(KEY_GOOGLE, true))
  /** Routes, traffic times and search from Google Maps (see routing/GoogleMaps.kt); off uses only the open services. */
  val useGoogle: StateFlow<Boolean> = _useGoogle.asStateFlow()

  fun setUseGoogle(on: Boolean) {
    _useGoogle.value = on
    prefs.edit { putBoolean(KEY_GOOGLE, on) }
  }

  private val _mapTime =
      MutableStateFlow(runCatching { MapTime.valueOf(prefs.getString(KEY_MAP_TIME, null) ?: "") }.getOrDefault(MapTime.AUTO))
  /** Which time-of-day palette themes like GTA VI use: by the sun, or held at one. */
  val mapTime: StateFlow<MapTime> = _mapTime.asStateFlow()

  fun setMapTime(time: MapTime) {
    _mapTime.value = time
    prefs.edit { putString(KEY_MAP_TIME, time.name) }
    if (_linked.value && _carMapTime.value != time) setCarMapTime(time)
  }

  private val _carMapTime =
      MutableStateFlow(runCatching { MapTime.valueOf(prefs.getString(KEY_CAR_MAP_TIME, null) ?: "") }.getOrDefault(_mapTime.value))
  /** The car screen's time of day. */
  val carMapTime: StateFlow<MapTime> = _carMapTime.asStateFlow()

  fun setCarMapTime(time: MapTime) {
    _carMapTime.value = time
    prefs.edit { putString(KEY_CAR_MAP_TIME, time.name) }
    if (_linked.value && _mapTime.value != time) setMapTime(time)
  }

  private val _details = MutableStateFlow(
      MapDetails(
          traffic = prefs.getBoolean("detail_traffic", false),
          signals = prefs.getBoolean("detail_signals", true),
          incidents = prefs.getBoolean("detail_incidents", true),
          buildings3d = prefs.getBoolean("detail_buildings3d", true),
          placeIcons = prefs.getBoolean("detail_place_icons", true),
          north = prefs.getBoolean("detail_north", true),
          placeNames = prefs.getBoolean("detail_place_names", false),
      )
  )
  /** Map details, like Google Maps' layers: live traffic, traffic lights and incidents. */
  val details: StateFlow<MapDetails> = _details.asStateFlow()

  fun setDetails(d: MapDetails) {
    val was = _details.value
    _details.value = d
    if (_linked.value) _carDetails.value.changedLike(was, d).takeIf { it != _carDetails.value }?.let { saveCarDetails(it) }
    prefs.edit {
      putBoolean("detail_traffic", d.traffic)
      putBoolean("detail_signals", d.signals)
      putBoolean("detail_incidents", d.incidents)
      putBoolean("detail_buildings3d", d.buildings3d)
      putBoolean("detail_place_icons", d.placeIcons)
      putBoolean("detail_north", d.north)
      putBoolean("detail_place_names", d.placeNames)
    }
  }

  private val _carDetails = MutableStateFlow(
      _details.value.let { phone ->
        MapDetails(
            traffic = prefs.getBoolean("car_detail_traffic", phone.traffic),
            signals = prefs.getBoolean("car_detail_signals", phone.signals),
            incidents = prefs.getBoolean("car_detail_incidents", phone.incidents),
            buildings3d = prefs.getBoolean("car_detail_buildings3d", phone.buildings3d),
            // Off until the driver turns them on: the car map starts as plain as Google's (Play
            // review 19 Nov; Gaurav 21 Nov). A new key, so every car starts off: the old one
            // ("detail_car_place_icons") was saved as on whenever any other car detail changed.
            placeIcons = prefs.getBoolean("car_detail_place_icons", false),
            north = prefs.getBoolean("car_detail_north", true),
            placeNames = prefs.getBoolean("car_detail_place_names", false),
        )
      }
  )
  /** The car screen's map details, switched from its own Settings. */
  val carDetails: StateFlow<MapDetails> = _carDetails.asStateFlow()

  fun setCarDetails(d: MapDetails) {
    val was = _carDetails.value
    saveCarDetails(d)
    if (_linked.value) _details.value.changedLike(was, d).takeIf { it != _details.value }?.let { setDetails(it) }
  }

  private fun saveCarDetails(d: MapDetails) {
    _carDetails.value = d
    prefs.edit {
      putBoolean("car_detail_traffic", d.traffic)
      putBoolean("car_detail_signals", d.signals)
      putBoolean("car_detail_incidents", d.incidents)
      putBoolean("car_detail_buildings3d", d.buildings3d)
      putBoolean("car_detail_place_icons", d.placeIcons)
      putBoolean("car_detail_north", d.north)
      putBoolean("car_detail_place_names", d.placeNames)
    }
  }

  /**
   * Whether the phone and the car keep one set of map settings. Only changes cross over: the car's
   * place icons stay off until turned on (Play review, 19 Nov) even when the phone shows them.
   */
  val linked: StateFlow<Boolean> = _linked.asStateFlow()

  fun setLinked(on: Boolean) {
    _linked.value = on
    prefs.edit { putBoolean(KEY_LINKED, on) }
    if (on) alignCar()
  }

  /** The car takes the phone's world and time of day (layers stay as they are until changed). */
  private fun alignCar() {
    if (_carTheme.value.id != _theme.value.id) {
      _carTheme.value = styled(byId(_theme.value.id))
      prefs.edit { putString(KEY_CAR_THEME, _theme.value.id) }
    }
    if (_carMapTime.value != _mapTime.value) {
      _carMapTime.value = _mapTime.value
      prefs.edit { putString(KEY_CAR_MAP_TIME, _mapTime.value.name) }
    }
  }

  init {
    // Linked from 0.7.2: once, the car starts from the phone's world.
    if (_linked.value && !prefs.getBoolean(KEY_LINK_ALIGNED, false)) {
      alignCar()
      prefs.edit { putBoolean(KEY_LINK_ALIGNED, true) }
    }
  }

  companion object {
    private const val KEY = "theme"
    private const val KEY_LINKED = "phone_car_linked"
    private const val KEY_LINK_ALIGNED = "phone_car_link_aligned"
    private const val KEY_CAR_HUD = "car_game_hud"
    private const val KEY_CAR_CAM = "car_cam_button"
    private const val KEY_CAR_LISTS = "car_themed_lists"
    private const val KEY_GOOGLE = "use_google"
    private const val KEY_MAP_TIME = "map_time"
    private const val KEY_CAR_THEME = "car_theme"
    private const val KEY_ROUTE_COLOUR = "route_colour_"

    /** One route colour: null [line] keeps the theme's own. Blip parts default to the line. */
    private data class RouteColour(
        val name: String,
        val line: Color? = null,
        val casing: Color? = null,
        val shape: String? = null,
        val center: Color? = null,
        val stroke: Color? = null,
    )

    private val ROUTE_COLOURS =
        mapOf(
            // GTA V's mission route and destination: yellow, a yellow disc in a thin dark ring.
            "gta5" to listOf(RouteColour("Purple"), RouteColour("Yellow", Color(0xFFF0C84F), shape = "dot", stroke = Color(0xFF462E08))),
            // Red Dead's objective yellow (COLOR_YELLOW, #FFF291 on screen) and its HUD blue, with
            // the same ring-and-cross marker as the red waypoint.
            "rdr2" to listOf(RouteColour("Red"), RouteColour("Yellow", Color(0xFFFEF390)), RouteColour("Blue", Color(0xFF57AADC))),
            // GTA VI: cyan for a destination you set yourself (core #5ACCBE, edge #7AE7E6).
            "gta6" to listOf(RouteColour("Pink"), RouteColour("Cyan", Color(0xFF5ACCBE), Color(0xFF7AE7E6))),
            // Algothrim: crimson, or white with crimson edges (the site's white headings on crimson light).
            "algo" to listOf(RouteColour("Crimson"), RouteColour("White", Color(0xFFF2F2F2), Color(0xFFC9183C), center = Color(0xFFC9183C), stroke = Color(0xFFC9183C))),
        )
    private const val KEY_CAR_MAP_TIME = "car_map_time"
    /** The car's theme on a first install (see _carTheme). */
    private const val CAR_FIRST_THEME = "gta6"

    /** Ids before the 2026-09-28 rename. */
    private val LEGACY = mapOf("metro" to "gta5", "frontier" to "rdr2", "vice" to "gta6")

    /** Every route line colour a world offers: its own first, then the Settings choices. */
    fun routeLines(id: String): List<Color> =
        listOf(byId(id).routeLine) + ROUTE_COLOURS[id].orEmpty().mapNotNull { it.line }

    fun byId(id: String?): OverworldTheme {
      val key = LEGACY[id] ?: id
      return THEMES.firstOrNull { it.id == key } ?: THEMES.first()
    }
  }
}

/**
 * Style JSON is bundled in assets and read once per variant. Personal builds may carry a local
 * sprite with the RDR2 POI blips (src/local, gitignored); when it is there the styles use it.
 */
object StyleCache {
  private val cache = ConcurrentHashMap<String, String>()

  /** Names on the map in [lang] where OpenStreetMap has them ("Köln", "Roma"), then as in English. */
  internal fun localNames(json: String, lang: String): String =
      if (lang == "en") json else json.replace("""["get","name_en"]""", """["get","name:$lang"],["get","name_en"]""")

  /**
   * [trafficTiles]: set when the live-traffic layer is on (see TrafficService.flowTilesUrl): Google's
   * traffic above the roads and below the route, amber where roads are slower than usual, red where
   * they are jammed, in tones that suit the theme. [variant]: the time-of-day palette (see MapTime), if the theme has it.
   * [flat]: draw the theme's raised buildings flat (the Layers sheet's 3D buildings switch).
   * [places]: false hides the game's place icons (the Place icons switch).
   * [names]: true shows towns and areas by name (the Place names switch).
   */
  fun json(
      context: Context,
      theme: OverworldTheme,
      car: Boolean,
      trafficTiles: String? = null,
      variant: String? = null,
      flat: Boolean = false,
      places: Boolean = true,
      names: Boolean = false,
  ): String {
    val file = theme.styleAsset(car, variant)
    val lang = Lang.tag
    val asset = if (lang == "en") file else "$file@$lang"
    val base =
        cache.getOrPut(asset) {
          val json = localNames(context.assets.open(file).bufferedReader().use { it.readText() }, lang)
          val localSprite = runCatching { context.assets.list("sprites-local")?.isNotEmpty() == true }.getOrDefault(false)
          if (localSprite) json.replace("asset://sprites/overworld", "asset://sprites-local/overworld") else json
        }
    val flatten = flat && theme.buildings3d
    var key = asset
    var laid = base
    if (flatten) {
      key += "+flat"
      laid = cache.getOrPut(key) { flatBuildings(laid) }
    }
    // GTA VI's two building shades: the app draws its buildings itself, every part of a building in
    // one shade (map/BuildingShades.kt), so the style's own are hidden. Hidden, not removed: the
    // app's layers go in above them.
    if (!flatten && com.thealgothrim.overworld.map.BuildingShades.colours(laid) != null) {
      val from = laid
      key += "+grouped"
      laid = cache.getOrPut(key) { hidden(from, setOf("building", "building-3d")) }
    }
    if (!places) {
      val from = laid
      key += "+noplaces"
      laid = cache.getOrPut(key) { withoutLayer(from, "poi-blips") }
    }
    if (names) {
      val from = laid
      key += "+names"
      laid = cache.getOrPut(key) { withNames(from) }
    }
    if (trafficTiles == null) return laid
    return cache.getOrPut("$key+traffic") { withTraffic(laid, theme, car, trafficTiles) }
  }

  private fun withoutLayer(style: String, id: String): String {
    val root = JSONObject(style)
    val layers = root.getJSONArray("layers")
    val out = JSONArray()
    // The layer and its zoom-in steps ("poi-blips", "poi-blips-near", "poi-blips-close").
    for (i in 0 until layers.length()) layers.getJSONObject(i).takeIf { l -> l.optString("id").let { it != id && !it.startsWith("$id-") } }?.let { out.put(it) }
    root.put("layers", out)
    return root.toString()
  }

  /**
   * The style with its towns and areas named, in the world's own lettering: the layers are in every
   * style, hidden where the game's map has no names. They are drawn close in too (the styles stop at
   * zoom 14, and a drive is closer than that), a little smaller there than from afar. Where the world
   * already names its big cities from afar (GTA VI, Algothrim), a city waits until that name goes,
   * so no city is named twice.
   */
  internal fun withNames(style: String): String {
    val root = JSONObject(style)
    val layers = root.getJSONArray("layers")
    var bigUntil: Double? = null
    for (i in 0 until layers.length()) layers.getJSONObject(i).let { if (it.optString("id") in BIG_CITY_LAYERS) bigUntil = it.optDouble("maxzoom", 13.0) }
    val out = JSONArray()
    for (i in 0 until layers.length()) {
      val layer = layers.getJSONObject(i)
      val id = layer.optString("id")
      out.put(layer)
      if (id != "label-place-city" && id != "label-place-local") continue
      val layout = layer.getJSONObject("layout")
      layout.remove("visibility")
      if (id == "label-place-local") continue
      layer.remove("maxzoom")
      layout.optJSONArray("text-size")?.takeIf { it.optString(0) == "interpolate" }?.let { size ->
        val far = size.getDouble(size.length() - 1)
        size.put(15).put(far * CLOSE_CITY_SCALE)
      }
      // Letters set far apart read as a map's title from afar, not at a glance from the wheel.
      if (layout.optDouble("text-letter-spacing", 0.0) > CLOSE_LETTER_SPACING) layout.put("text-letter-spacing", CLOSE_LETTER_SPACING)
      layer.put("filter", JSONArray("[\"match\", [\"get\", \"class\"], [\"city\", \"town\", \"village\", \"hamlet\"], true, false]"))
      bigUntil?.let { until ->
        val close = JSONObject(layer.toString()).put("id", "label-place-city-close").put("minzoom", until)
        close.put("filter", JSONArray("[\"==\", [\"get\", \"class\"], \"city\"]"))
        layer.put("filter", JSONArray("[\"match\", [\"get\", \"class\"], [\"town\", \"village\", \"hamlet\"], true, false]"))
        out.put(close)
      }
    }
    root.put("layers", out)
    return root.toString()
  }

  private val BIG_CITY_LAYERS = setOf("label-vi-city", "label-big-city")
  private const val CLOSE_CITY_SCALE = 0.9
  private const val CLOSE_LETTER_SPACING = 0.12

  private fun hidden(style: String, ids: Set<String>): String {
    val root = JSONObject(style)
    val layers = root.getJSONArray("layers")
    for (i in 0 until layers.length()) {
      val layer = layers.getJSONObject(i)
      if (layer.optString("id") in ids) layer.put("layout", (layer.optJSONObject("layout") ?: JSONObject()).put("visibility", "none"))
    }
    return root.toString()
  }

  /** The style without its raised buildings: the flat footprints stay at every zoom instead. */
  private fun flatBuildings(style: String): String {
    val root = JSONObject(style)
    val layers = root.getJSONArray("layers")
    val out = JSONArray()
    for (i in 0 until layers.length()) {
      val layer = layers.getJSONObject(i)
      when (layer.optString("id")) {
        "building-3d", "building-3d-roof" -> continue
        "building" -> layer.remove("maxzoom")
      }
      out.put(layer)
    }
    root.put("layers", out)
    return root.toString()
  }

  private fun withTraffic(style: String, theme: OverworldTheme, car: Boolean, tiles: String): String {
    val root = JSONObject(style)
    // Google's live traffic, repainted in the world's colours with moving roads left out (see
    // GoogleTraffic). Google itself shows highways from city zoom and streets closer in.
    root.getJSONObject("sources").put(
        "traffic",
        JSONObject()
            .put("type", "raster")
            .put("tiles", JSONArray(com.thealgothrim.overworld.traffic.GoogleTraffic.tiles(theme.skin)))
            .put("tileSize", 256)
            .put("minzoom", 0)
            .put("maxzoom", 20),
    )
    val added =
        listOf(
            JSONObject()
                .put("id", "traffic-flow")
                .put("type", "raster")
                .put("source", "traffic")
                .put("minzoom", 10.0)
                .put("paint", JSONObject().put("raster-opacity", if (car) 0.95 else 0.9).put("raster-fade-duration", 0)),
        )
    val layers = root.getJSONArray("layers")
    var insertAt = layers.length()
    for (i in 0 until layers.length()) if (layers.getJSONObject(i).optString("id") == "label-water") insertAt = i
    val out = JSONArray()
    for (i in 0 until layers.length()) {
      if (i == insertAt) added.forEach { out.put(it) }
      out.put(layers.get(i))
    }
    if (insertAt == layers.length()) added.forEach { out.put(it) }
    root.put("layers", out)
    return root.toString()
  }
}

