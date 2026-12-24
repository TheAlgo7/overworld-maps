package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.AppLanguage
import com.thealgothrim.overworld.lang.Lang
import com.thealgothrim.overworld.lang.tr
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.togetherWith
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.launch
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.stadiamaps.ferrostar.core.NavigationUiState
import com.thealgothrim.overworld.AppIcon
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.BuildConfig
import com.thealgothrim.overworld.notify.Notices
import com.thealgothrim.overworld.prefs.EngineType
import com.thealgothrim.overworld.prefs.GuidanceVolume
import com.thealgothrim.overworld.prefs.TimelineKeep
import com.thealgothrim.overworld.prefs.Units
import com.thealgothrim.overworld.prefs.VoiceLevel
import com.thealgothrim.overworld.prefs.WalkPace
import com.thealgothrim.overworld.rememberLockedPhoneSetup
import com.thealgothrim.overworld.search.SavedState
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.theme.Skin
import com.thealgothrim.overworld.theme.THEMES
import com.thealgothrim.overworld.ui.gta.Gta
import com.thealgothrim.overworld.ui.gta.GtaDescription
import com.thealgothrim.overworld.ui.gta.GtaMenuRow
import com.thealgothrim.overworld.ui.rdr.Rdr
import com.thealgothrim.overworld.ui.rdr.RdrDescription
import com.thealgothrim.overworld.ui.rdr.RdrMenuRow
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.SkinPrimaryButton
import com.thealgothrim.overworld.ui.skin.SkinSecondaryButton
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.spec
import com.thealgothrim.overworld.ui.vi.Vi
import com.thealgothrim.overworld.ui.vi.ViDescription
import com.thealgothrim.overworld.ui.vi.ViMenuRow

private data class Setting(
    val label: String,
    val description: String,
    val value: String? = null,
    /** It forgets something: the first tap only picks the row and says so, the second does it. */
    val clears: Boolean = false,
    /** Like [clears] (two taps, the first explains) but nothing is lost, so the row doesn't turn red. */
    val confirm: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * The pause menu's tabs, one per group of Google Maps' settings (his pick, 8 Nov: seven tabs in a
 * row that slides sideways, like GTA V's pause menu).
 */
private enum class SettingsTab(private val en: String) {
  DISPLAY("Display"),
  NAVIGATION("Navigation"),
  VEHICLE("Vehicle"),
  PRIVACY("Privacy"),
  OFFLINE("Offline"),
  ALERTS("Alerts"),
  ABOUT("About");

  val label: String
    get() = tr(en)
}

/** A switch's state in words: the games' menus say On and Off, no tick boxes (his 7 Nov ask). */
private fun onOff(on: Boolean) = if (on) tr("On") else tr("Off")

private const val PRIVACY_URL = "https://overworld.thealgothrim.com/privacy"
private const val SITE_URL = "https://overworld.thealgothrim.com"
private const val NOTICES_URL = "https://github.com/TheAlgo7/overworld-maps/blob/main/THIRD_PARTY_NOTICES.txt"

/**
 * Settings, drawn as the game's pause menu with seven tabs across the top that slide sideways:
 * Display, Navigation, Vehicle, Privacy, Offline, Alerts, About (Google Maps' seven groups). Each
 * tab fits about one screen; choices are pictures or chips lit in the world's accent, switches say
 * On and Off. A tap on a row explains it right under the row; rows that forget something ask for
 * a second tap.
 */
@Composable
fun SettingsScreen(
    theme: OverworldTheme,
    uiState: NavigationUiState,
    testDrive: Boolean,
    saved: SavedState,
    onTestDrive: (Boolean) -> Unit,
    onMute: () -> Unit,
    onClose: () -> Unit,
    /** Offline > Download this area: Settings closes and the map shows the area to download. */
    onDownloadArea: () -> Unit = {},
    /**
     * Android Auto is on: Display changes the car screen's world and map unless switched to the
     * phone's. It used to change only the phone's, so with the car running nothing seemed to happen.
     */
    carOn: Boolean = false,
) {
  val store = AppModule.themeStore
  val prefs = AppModule.prefs
  val spec = theme.spec.onSettings
  val context = LocalContext.current
  var tab by rememberSaveable { mutableStateOf(SettingsTab.DISPLAY) }
  var selected by remember { mutableStateOf<String?>(null) }
  val update by AppModule.updates.available.collectAsState()
  // A debug build's adb command picks the tab (DebugUi).
  LaunchedEffect(Unit) {
    DebugUi.settingsTab.collect { t ->
      if (t != null && t >= 0) {
        tab = SettingsTab.entries[t.coerceIn(0, SettingsTab.entries.lastIndex)]
        DebugUi.settingsTab.value = null
      }
    }
  }

  fun tap(r: Setting) {
    // Forgetting something takes two taps: the first picks the row and says what a second will do.
    if ((r.clears || r.confirm) && selected != r.label) {
      selected = r.label
      return
    }
    selected = r.label
    r.onClick()
  }

  fun open(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }

  PauseMenuFrame(theme, tr("Settings"), onClose, settings = true) {
    // A newer Overworld is out: above the tabs, so it's seen whichever tab is open.
    update?.let { u ->
      Rows(theme.skin, listOf(Setting(tr("Update available"), tr("A newer Overworld is out. Tap to get it."), u.label) { AppModule.updates.open(u) }), selected, ::tap)
      Spacer(Modifier.height(10.dp))
    }
    GameTabs(spec, SettingsTab.entries.map { it.label }, tab.ordinal, {
      tab = SettingsTab.entries[it]
      selected = null
    }, scroll = true, bleed = 16.dp)
    Spacer(Modifier.height(12.dp))
    // The next tab slides in from the side it sits on, like a game menu's pages.
    androidx.compose.animation.AnimatedContent(
        tab,
        transitionSpec = {
          val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
          (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Motion.MEDIUM - 50, TAB_GAP, Motion.Enter)) +
              androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(Motion.MEDIUM, easing = Motion.Enter)) { dir * it / 8 }) togetherWith
              (androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(TAB_GAP, easing = Motion.Exit)) +
                  androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(Motion.SHORT, easing = Motion.Exit)) { -dir * it / 12 }) using
              androidx.compose.animation.SizeTransform(clip = true) { _, _ -> androidx.compose.animation.core.tween(Motion.MEDIUM, easing = Motion.Emphasized) }
        },
        label = "settings tab",
    ) { tab ->
    androidx.compose.foundation.layout.Column {
    when (tab) {
      SettingsTab.DISPLAY -> DisplayTab(theme, spec, selected, ::tap, carOn)
      SettingsTab.NAVIGATION -> NavigationTab(theme, spec, uiState, onMute, selected, ::tap)
      SettingsTab.VEHICLE -> VehicleTab(theme, spec, selected, ::tap)
      SettingsTab.PRIVACY -> PrivacyTab(theme, spec, saved, selected, ::tap)
      SettingsTab.OFFLINE -> OfflineTab(theme, spec, selected, ::tap, onDownloadArea)
      SettingsTab.ALERTS -> AlertsTab(theme, spec, selected, ::tap)
      SettingsTab.ABOUT -> {
        val live = AppModule.traffic.hasLiveTraffic
        Rows(
            theme.skin,
            listOf(
                Setting("Overworld", tr("Version {0}. Free, no ads, no account. Made by The Algothrim.", BuildConfig.VERSION_NAME), BuildConfig.VERSION_NAME) {},
                Setting(
                    tr("Support Overworld"),
                    tr("Overworld is free, with no ads and no subscription, and stays that way. If you'd like to put something toward its running costs, the website has a page for it. ") +
                        tr("Nothing in the app changes either way. Tap again to open it in your browser."),
                    confirm = true,
                ) {
                  AppModule.prefs.answerSupport()
                  open(com.thealgothrim.overworld.prefs.SupportAsk.URL)
                },
                Setting(tr("Rate Overworld"), tr("Tell others what you think on Google Play. Tap again to open its page."), confirm = true) {
                  AppModule.prefs.markRated()
                  com.thealgothrim.overworld.prefs.ReviewAsk.openStorePage(context)
                },
                Setting(tr("Show the tour again"), tr("The first-run tour: the worlds, finding places, trips, Android Auto and the permissions.")) {
                  onClose()
                  Intro.open.value = true
                },
                Setting(
                    tr("Report a problem"),
                    tr("Tap again to email the developer what the app saw: your settings, its drive diary and where you drove in the last few hours, ") +
                        tr("with moments you marked on the car screen. Your email app opens with the files attached; take the track file off if you'd rather not share where you went. Nothing is sent until you press Send."),
                    confirm = true,
                ) { com.thealgothrim.overworld.report.ProblemReport.send(context) },
                Setting(
                    tr("Terms of use"),
                    tr("Overworld is a fan-made map for personal use. Watch the road, follow road signs and the law over the app, and only touch the phone when it's safe. Routes, traffic and speed limits can be wrong or out of date. Game names and looks belong to their owners; Overworld isn't made or endorsed by them."),
                ) {},
                Setting(tr("Privacy policy"), tr("What Overworld keeps on this phone (saved places, history, Timeline) and what it asks map services. Tap again to open it."), confirm = true) { open(PRIVACY_URL) },
                Setting(tr("Open-source licences"), tr("The open map data, fonts and libraries Overworld is built on, and their licences. Tap again to open them."), confirm = true) { open(NOTICES_URL) },
                Setting(
                    tr("Map data and credits"),
                    tr("Map data © OpenStreetMap contributors (ODbL), tiles by OpenFreeMap, routing by Valhalla (FOSSGIS), search by Google Maps and Photon (komoot), traffic lights from Valhalla, speed cameras from OpenStreetMap (weekly files for India and Italy from Geofabrik's extracts, Overpass elsewhere), Red Dead's contour lines and GTA VI's hill shading from Terrain Tiles (Mapzen, on AWS; SRTM, USGS), sea depth from Open Waters: Seascape (CC BY 4.0, not for navigation), navigation by Ferrostar (Stadia Maps).") +
                        if (live) tr(" Live traffic and travel times by Google Maps.") else tr(" Live traffic is off: it comes from Google, with Google routes and search on."),
                ) {},
                Setting(tr("Website"), tr("overworld.thealgothrim.com: guides, the worlds, what's new. Tap again to open it."), confirm = true) { open(SITE_URL) },
                Setting(tr("Test drive"), tr("Simulates the trip along the route instead of using GPS. For trying things out without driving."), onOff(testDrive)) { onTestDrive(!testDrive) },
            ),
            selected,
            ::tap,
        )
      }
    }
    }
    }
    // On every tab, at the foot: the row in About was seven tabs deep, where nobody looks.
    SupportLine(spec)
  }
}

@Composable
private fun DisplayTab(phoneTheme: OverworldTheme, spec: SkinSpec, selected: String?, tap: (Setting) -> Unit, carOn: Boolean = false) {
  val store = AppModule.themeStore
  var forCar by rememberSaveable { mutableStateOf(true) }
  val linked by store.linked.collectAsState()
  val car = carOn && forCar && !linked
  val carTheme by store.carTheme.collectAsState()
  val phoneDetails by store.details.collectAsState()
  val carDetails by store.carDetails.collectAsState()
  val phoneTime by store.mapTime.collectAsState()
  val carTime by store.carMapTime.collectAsState()
  val phoneVariant by AppModule.viewModel.mapVariant.collectAsState()
  val carVariant by AppModule.viewModel.carMapVariant.collectAsState()
  // The car screen keeps its own world and map settings: with Android Auto on, they're the ones
  // that matter, so they're the ones shown (the phone's are a tap away).
  val theme = if (car) carTheme else phoneTheme
  val details = if (car) carDetails else phoneDetails
  val mapTime = if (car) carTime else phoneTime
  val variant = if (car) carVariant else phoneVariant
  val setDetails: (com.thealgothrim.overworld.theme.MapDetails) -> Unit = { if (car) store.setCarDetails(it) else store.setDetails(it) }
  val live = AppModule.traffic.hasLiveTraffic
  if (carOn && linked) SkinHelp(spec, tr("Android Auto is on. Changes here show on the car screen too."))
  if (carOn && !linked) {
    SkinHelp(spec, tr("Android Auto is on. Change the look of:"))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      ChoiceChip(spec, tr("Car screen"), forCar, { forCar = true }, Modifier.weight(1f), GameIcon.CAR)
      ChoiceChip(spec, tr("This phone"), !forCar, { forCar = false }, Modifier.weight(1f), GameIcon.LAYERS)
    }
  }
  // The app's own language, apart from the phone's; the same on the car screen.
  val language by AppModule.prefs.language.collectAsState()
  SkinSectionTitle(spec, tr("Language"))
  Gap(6)
  ChoiceRow(spec, AppLanguage.entries, language, { it.label }, { AppModule.setLanguage(it) })
  if (AppModule.voiceMissing.value) SkinHelp(spec, tr("This phone has no voice for this language yet. Add it in Android's text-to-speech settings, or turns are read in another voice."))
  // Four groups, each under its own heading (his 23 Nov "not cluttered"): the world, what the map
  // shows, the route, the app icon. Distance units went to Navigation, beside the speedometer.
  SkinSectionTitle(spec, tr("World"))
  Gap(6)
  ThemeGrid(spec, theme.id, gap = 10.dp) { if (car) store.selectCar(it) else WorldSwitch.select(it) }
  if (theme.timeOfDay) {
    Gap(6)
    val now = tr((variant ?: "day").replaceFirstChar { it.uppercase() })
    val auto = if (car) tr("with the car's day and night") else tr("by the sun")
    LabeledChoices(spec, if (mapTime == com.thealgothrim.overworld.theme.MapTime.AUTO) tr("Time of day: {0}, {1} now", auto, now) else tr("Time of day"), com.thealgothrim.overworld.theme.MapTime.entries, mapTime, { it.label }) {
      if (car) store.setCarMapTime(it) else store.setMapTime(it)
    }
  }
  // The route's colour as swatches, the world's main one first, then the others its game draws.
  val looks = store.routeLooks(theme)
  if (looks.size > 1) {
    store.routeColourChanged.collectAsState().value
    SkinSectionTitle(spec, tr("Route colour"))
    Gap(6)
    RouteSwatches(spec, looks, store.routeColourOf(theme), compact = true) { store.setRouteColour(theme, it) }
  }
  SkinSectionTitle(spec, tr("On the map"))
  Rows(
      phoneTheme.skin,
      listOfNotNull(
          Setting(tr("Place icons"), tr("The game's shop, food and petrol icons on the map. Tap one there to go to it."), onOff(details.placeIcons)) { setDetails(details.copy(placeIcons = !details.placeIcons)) },
          Setting(tr("Place names"), tr("Towns, cities and areas by name. Red Dead's map always has them."), onOff(details.placeNames)) { setDetails(details.copy(placeNames = !details.placeNames)) },
          if (theme.buildings3d) Setting(tr("3D buildings"), tr("Buildings stand up like on the GTA VI minimap. Off lays them flat, which is lighter work for the phone."), onOff(details.buildings3d)) { setDetails(details.copy(buildings3d = !details.buildings3d)) } else null,
          Setting(tr("Traffic lights"), tr("Signals along your route, from OpenStreetMap."), onOff(details.signals)) { setDetails(details.copy(signals = !details.signals)) },
          Setting(tr("North marker"), tr("The N at the map's edge (Red Dead: its N, E, S and W). Off if it distracts you."), onOff(details.north)) { setDetails(details.copy(north = !details.north)) },
          if (AppModule.traffic.hasIncidents) Setting(tr("Incidents"), tr("Accidents, road works, closures and jams, with alerts ahead."), onOff(details.incidents)) { setDetails(details.copy(incidents = !details.incidents)) } else null,
          if (live) Setting(tr("Traffic on every road"), tr("Your route always shows its own traffic. This colours all roads: amber slow, red jammed."), onOff(details.traffic)) { setDetails(details.copy(traffic = !details.traffic)) } else null,
      ),
      selected,
      tap,
  )
  // The launcher icon, as pictures like the worlds (his ask, 13 Nov): it follows the world unless
  // one is picked by hand. The Overworld set, then one world's, picked above it, so the tab stays
  // short; four worlds to a row also leaves Red Dead's and Algothrim's wide letters room.
  val icons = AppModule.appIcons
  val iconChoice by icons.choice.collectAsState()
  val km by AppModule.odometer.km.collectAsState()
  val bought by AppModule.iconShop.owned.collectAsState()
  val coded by AppModule.iconCodes.owned.collectAsState()
  val prices by AppModule.iconShop.prices.collectAsState()
  val owned = remember(bought, coded) { com.thealgothrim.overworld.IconProducts.icons(bought) + com.thealgothrim.overworld.IconCodes.icons(coded) }
  val iconNow = iconChoice.forWorld(phoneTheme.id)
  var iconWorld by remember(phoneTheme.id) { mutableStateOf(phoneTheme.id) }
  // The locked icon tapped last: its unlock panel opens under its row.
  var unlocking by remember { mutableStateOf<AppIcon?>(null) }
  val worldName = { w: String -> THEMES.firstOrNull { it.id == w }?.name ?: w }
  val pick = { i: AppIcon -> icons.pick(i, phoneTheme.id) }
  val locked = { i: AppIcon -> unlocking = if (unlocking == i) null else i }
  // Bought while its panel was open: the panel closes and the icon is picked.
  LaunchedEffect(owned) {
    unlocking?.takeIf { it.id in owned }?.let {
      unlocking = null
      icons.pick(it, phoneTheme.id)
    }
  }
  SkinSectionTitle(spec, tr("App icon"))
  Gap(6)
  AppIconRow(spec, AppIcon.entries.filter { it.world == null }, iconNow, km, owned, tr("in any world"), unlocking, prices, pick, locked)
  Gap(12)
  ChoiceRow(spec, AppIcon.ROWS.filterNotNull(), iconWorld, worldName, onPick = { iconWorld = it }, sameSize = true)
  Gap(10)
  AppIconRow(spec, AppIcon.entries.filter { it.world == iconWorld }, iconNow, km, owned, tr("in {0}", worldName(iconWorld)), unlocking, prices, pick, locked)
  Gap(4)
  Rows(
      phoneTheme.skin,
      listOf(
          Setting(
              tr("Icon follows the world"),
              tr("On: picking a world switches the app's icon to that world's, the one you picked for it. Off: the icon stays as picked above. ") +
                  tr("The new icon shows once you leave the app, and waits until a trip ends."),
              onOff(iconChoice.followsWorld),
          ) { icons.setFollowsWorld(!iconChoice.followsWorld, phoneTheme.id) },
          Setting(CODE_ROW, tr("A giveaway code, or a Google Play promo code. Type it below.")) {},
      ),
      selected,
      tap,
  )
  Unfold(selected == CODE_ROW) { CodeBox(spec) }
}

private val CODE_ROW get() = tr("Have a code?")

/**
 * One icon set, five to a row, with the kilometres that count for it and the next icon they unlock
 * under it. A locked icon opens its unlock panel under the row; [where] names where to drive.
 */
@Composable
private fun AppIconRow(
    spec: SkinSpec,
    row: List<AppIcon>,
    now: AppIcon,
    km: Map<String, Double>,
    owned: Set<String>,
    where: String,
    unlocking: AppIcon?,
    prices: Map<String, String>,
    onPick: (AppIcon) -> Unit,
    onLocked: (AppIcon) -> Unit,
) {
  // One size for the row's names, the one its longest needs.
  androidx.compose.foundation.layout.BoxWithConstraints {
    val labelSize =
        sharedFitSize(
            row.map { appIconLabel(it, !it.unlocked(km, owned)) },
            androidx.compose.ui.text.TextStyle(fontFamily = appIconLabelFont(spec), letterSpacing = spec.titleSpacing),
            (maxWidth - 8.dp * 4) / 5 - 6.dp,
            appIconLabelMax(spec),
            7.sp,
        )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      row.forEach { i ->
        val open = i.unlocked(km, owned)
        AppIconTile(spec, i, selected = i == now || i == unlocking, locked = !open, labelSize = labelSize, modifier = Modifier.weight(1f)) {
          if (open) onPick(i) else onLocked(i)
        }
      }
      repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
    }
  }
  Unfold(unlocking != null && unlocking in row) {
    unlocking?.let { UnlockPanel(spec, it, km, owned, where, prices) }
  }
  Gap(6)
  val driven = row.first().driven(km)
  val earlier = if (row.first().world == null) (km[com.thealgothrim.overworld.WorldOdometer.EARLIER] ?: 0.0).toInt() else 0
  val done =
      (if (row.first().world == null) tr("{0} km driven in all worlds", grouped(driven.toInt())) else tr("{0} km driven here", grouped(driven.toInt()))) +
          if (earlier > 0) tr(", {0} of them from your Timeline", grouped(earlier)) else ""
  val next = row.filter { !it.unlocked(km, owned) }.minByOrNull { it.tier }
  SkinText(if (next == null) tr("{0}. All unlocked.", done) else tr("{0}. {1} at {2} km.", done, next.label, grouped(next.unlockKm!!.toInt())), spec.body, 13.sp, spec.sub, Modifier.padding(start = 2.dp), maxLines = 2)
}

/**
 * A locked icon: how far is left to drive for it, or unlock it now on Google Play (his ask, 17 Dec:
 * priced by tier, or every icon at once). A build not from Play gets no prices, so only the drive.
 */
@Composable
private fun UnlockPanel(spec: SkinSpec, icon: AppIcon, km: Map<String, Double>, owned: Set<String>, where: String, prices: Map<String, String>) {
  val context = LocalContext.current
  val activity = remember(context) { generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull() }
  val more = ((icon.unlockKm ?: 0.0) - icon.driven(km)).coerceAtLeast(1.0)
  val product = com.thealgothrim.overworld.IconProducts.of(icon)
  val price = product?.let { prices[it] }
  val allPrice = prices[com.thealgothrim.overworld.IconProducts.ALL]?.takeIf { owned.size < AppIcon.entries.count { it.tier > 0 } }
  val buy = { p: String -> if (activity == null || !AppModule.iconShop.buy(activity, p)) android.widget.Toast.makeText(context, tr("Google Play couldn't open. Try again in a moment."), android.widget.Toast.LENGTH_SHORT).show() }
  Column(
      Modifier.padding(top = 10.dp)
          .fillMaxWidth()
          .clip(RoundedCornerShape(if (spec.rounded) 12.dp else 0.dp))
          .background(spec.fg.copy(alpha = 0.07f))
          .padding(horizontal = 14.dp, vertical = 12.dp)
  ) {
    SkinText(icon.label, spec.body, 17.sp, spec.fg)
    SkinText(
        tr("Drive {0} km more {1} and it unlocks for free.", grouped(more.toInt()), where) + if (price != null) tr(" Or have it now.") else "",
        spec.body, 14.sp, spec.sub, Modifier.padding(top = 2.dp), maxLines = 3,
    )
    if (price != null && product != null) {
      // Stacked, full width: side by side, Red Dead's wide letters cut the price off.
      Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SkinPrimaryButton(spec, tr("Unlock for {0}", price), { buy(product) }, Modifier.fillMaxWidth())
        allPrice?.let { SkinSecondaryButton(spec, tr("Every icon for {0}", it), { buy(com.thealgothrim.overworld.IconProducts.ALL) }, Modifier.fillMaxWidth()) }
      }
      SkinText(tr("A one-time purchase through Google Play, yours on any phone you sign in to. It helps keep Overworld free, with no ads."), spec.body, 12.sp, spec.sub, Modifier.padding(top = 8.dp), maxLines = 3)
    } else if (!AppModule.iconShop.fromPlay) {
      // Only off Play: on the Play copy with no prices (sales not open yet, or Play unreachable) the
      // line read as if it were the wrong copy (18 Dec).
      SkinText(tr("Unlocking early works in Overworld from Google Play."), spec.body, 12.sp, spec.sub, Modifier.padding(top = 6.dp), maxLines = 2)
    }
  }
}

/**
 * The code box under "Have a code?": a secret code (12 letters and digits) is checked here; anything
 * else is a Google Play promo code, handed to the Play Store to redeem, and the icon arrives as a
 * purchase when the app is next in view.
 */
@Composable
private fun CodeBox(spec: SkinSpec) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var code by remember { mutableStateOf("") }
  var checking by remember { mutableStateOf(false) }
  fun say(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_LONG).show()
  fun redeem() {
    val typed = code.trim()
    if (typed.isEmpty() || checking) return
    if (!com.thealgothrim.overworld.IconCodes.looksLikeOurs(typed)) {
      val url = "https://play.google.com/redeem?code=" + android.net.Uri.encode(typed)
      runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
          .onSuccess { say(tr("Finish in Google Play. The icon unlocks when you're back.")) }
      return
    }
    checking = true
    scope.launch {
      val got = AppModule.iconCodes.redeem(typed)
      checking = false
      when {
        got == null -> say(tr("That code didn't work. Check it and try again."))
        com.thealgothrim.overworld.IconCodes.EVERY in got -> { code = ""; say(tr("Every icon is unlocked.")) }
        else -> { code = ""; say(tr("Unlocked: ") + got.mapNotNull { AppIcon.byId(it)?.label }.joinToString(", ") + ".") }
      }
    }
  }
  // The cursor alone is kept above the keyboard by default, which left the field's lower edge and
  // the button under the sheet's Back bar; bring the whole row up once the keyboard has settled
  // (keyed on its inset: a fixed delay fired before a slow phone's keyboard finished opening).
  val into = remember { BringIntoViewRequester() }
  var focused by remember { mutableStateOf(false) }
  val ime = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)
  LaunchedEffect(focused, ime) { if (focused && ime > 0) { kotlinx.coroutines.delay(120); into.bringIntoView() } }
  Row(
      Modifier.padding(top = 6.dp, bottom = 4.dp).fillMaxWidth()
          .bringIntoViewRequester(into)
          .onFocusChanged { focused = it.hasFocus },
      horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
  ) {
    SkinField(spec, code, { code = it }, tr("Code"), Modifier.weight(1f))
    // Fixed share so the field doesn't jump when the label flips to "Checking".
    SkinPrimaryButton(spec, if (checking) tr("Checking") else tr("Redeem"), { redeem() }, Modifier.weight(0.62f))
  }
}

@Composable
private fun NavigationTab(theme: OverworldTheme, spec: SkinSpec, uiState: NavigationUiState, onMute: () -> Unit, selected: String?, tap: (Setting) -> Unit) {
  val prefs = AppModule.prefs
  val vm = AppModule.viewModel
  val cameraBeep by vm.cameraBeep.collectAsState()
  val muted = uiState.isMuted ?: AppModule.ttsObserver.isMuted
  val volume by prefs.volume.collectAsState()
  val overLimitSound by prefs.overLimitSound.collectAsState()
  val avoidTolls by prefs.avoidTolls.collectAsState()
  val avoidHighways by prefs.avoidHighways.collectAsState()
  val avoidFerries by prefs.avoidFerries.collectAsState()
  val fuelSaver by prefs.fuelSaver.collectAsState()
  val northUp by prefs.northUp.collectAsState()
  val showLimit by prefs.showLimit.collectAsState()
  val showSpeed by prefs.showSpeed.collectAsState()
  val useGoogle by AppModule.themeStore.useGoogle.collectAsState()
  // Google's three mute states over the app's two switches: the voice, and the camera beep.
  val level = when { !muted -> VoiceLevel.ON; cameraBeep -> VoiceLevel.ALERTS; else -> VoiceLevel.MUTED }
  // Three groups like Display (his 23 Nov "not cluttered"): what it says, which way it goes, what
  // the screen shows.
  SkinSectionTitle(spec, tr("Voice"))
  Gap(6)
  LabeledChoices(spec, tr("Spoken directions"), VoiceLevel.entries, level, { it.label }) { l ->
    val wantVoice = l == VoiceLevel.ON
    if (wantVoice == muted) onMute()
    vm.setAlertSounds(l != VoiceLevel.MUTED)
  }
  LabeledChoices(spec, tr("Guidance volume"), GuidanceVolume.entries, volume, { it.label }) { prefs.setVolume(it) }
  Rows(
      theme.skin,
      listOf(
          Setting(tr("Over-limit sound"), tr("Three low notes when you go over the road's limit on a trip, as your speed turns red."), onOff(overLimitSound)) { vm.setOverLimitSound(!overLimitSound) },
          Setting(tr("Play test sound"), tr("The camera beep, then a turn in the voice, at the volume above.")) { AppModule.testSound() },
      ),
      selected,
      tap,
  )
  SkinSectionTitle(spec, tr("Route"))
  Column(Modifier.fillMaxWidth()) {
    SkinHelp(spec, tr("Kept off unless there's no other way."))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      ChoiceChip(spec, tr("No tolls"), avoidTolls, { prefs.setAvoidTolls(!avoidTolls) }, Modifier.weight(1f))
      ChoiceChip(spec, tr("No highways"), avoidHighways, { prefs.setAvoidHighways(!avoidHighways) }, Modifier.weight(1f))
      ChoiceChip(spec, tr("No ferries"), avoidFerries, { prefs.setAvoidFerries(!avoidFerries) }, Modifier.weight(1f))
    }
  }
  Gap(6)
  Rows(
      theme.skin,
      listOf(
          Setting(tr("Fuel-efficient routes"), tr("Of two routes about as quick (within 5% or two minutes), take the shorter one: less road, less fuel."), onOff(fuelSaver)) { prefs.setFuelSaver(!fuelSaver) },
          Setting(
              tr("Google routes and search"),
              if (useGoogle) tr("Routes, traffic times and place search come from Google Maps, laid onto the game map. Off uses only open map data.")
              else tr("Only open map data: OpenStreetMap routes and search, and no live traffic."),
              onOff(useGoogle),
          ) { AppModule.themeStore.setUseGoogle(!useGoogle) },
      ),
      selected,
      tap,
  )
  SkinSectionTitle(spec, tr("On screen"))
  Gap(6)
  val units by prefs.units.collectAsState()
  LabeledChoices(spec, tr("Distance units"), Units.entries, units, { if (it == Units.AUTO) tr("Auto ({0})", if (it.miles) "mi" else "km") else it.label }) { prefs.setUnits(it) }
  Rows(
      theme.skin,
      listOf(
          Setting(tr("Speed limit sign"), tr("The road's limit beside your speed, in the world's own sign."), onOff(showLimit)) { prefs.setShowLimit(!showLimit) },
          Setting(tr("Speedometer"), tr("Your speed on the map while driving."), onOff(showSpeed)) { prefs.setShowSpeed(!showSpeed) },
          Setting(tr("Keep map north up"), tr("The phone's map stays north up on a trip instead of turning with the road. The car screen always turns with the road."), onOff(northUp)) { prefs.setNorthUp(!northUp) },
      ),
      selected,
      tap,
  )
  CameraSection(theme, spec, selected, tap)
}

private val CAMERA_LIMITS = listOf<Int?>(null, 40, 50, 60, 70, 80, 100)

/**
 * Where the cameras come from, and the cameras passed lately with their limits, so a wrong one is
 * put right here, parked, never on the move (16 Dec: he had to guess cameras' limits and opened
 * Radarbot). A limit set here shows on that camera's alert and sets off the wanted flash.
 */
@Composable
private fun CameraSection(theme: OverworldTheme, spec: SkinSpec, selected: String?, tap: (Setting) -> Unit) {
  val book = AppModule.cameraBook
  val info by book.info.collectAsState()
  val passed by book.passed.collectAsState()
  val userLimits by book.userLimits.collectAsState()
  val marked by AppModule.cameras.all.collectAsState()
  val scope = androidx.compose.runtime.rememberCoroutineScope()
  SkinSectionTitle(spec, tr("Speed cameras"))
  val asOf = info.date?.let { runCatching { java.time.LocalDate.parse(it).let(Lang::day) }.getOrNull() }
  SkinHelp(
      spec,
      if (AppModule.viewModel.camerasOff.collectAsState().value) tr("Speed cameras are off in Germany. Drivers there aren't allowed to use camera warnings.")
      else if (info.count > 0) tr("{0} cameras across India and Italy from OpenStreetMap{1}. A new list comes every week, so new cameras show up as mappers add them. Elsewhere they're looked up as you drive.", grouped(info.count), asOf?.let { tr(", as of {0}", it) }.orEmpty())
      else tr("Cameras come from OpenStreetMap as you drive."),
  )
  Rows(theme.skin, listOf(Setting(tr("Check for new cameras"), tr("Gets this week's list now, if there's a newer one.")) { scope.launch { book.refresh(force = true) } }), selected, tap)
  val zone = java.time.ZoneId.systemDefault()
  val items =
      (passed.map { it.at to java.time.Instant.ofEpochMilli(it.time).atZone(zone).let { t -> "${Lang.day(t)}, ${Lang.clock(t)}" } } +
              marked.map { it.at to tr("Marked by you") })
          .distinctBy { com.thealgothrim.overworld.traffic.CameraBook.key(it.first) }
          .take(12)
  if (items.isEmpty()) return
  Gap(6)
  SkinHelp(spec, tr("Cameras you passed lately. If a limit is wrong, set the one the camera really checks; Map uses OpenStreetMap's."))
  items.forEach { (at, label) ->
    val map = book.at(at)?.let { com.thealgothrim.overworld.traffic.CameraBook.limitOf(it, null) }
    val says = when {
      map?.kmh == null -> tr("map: no limit")
      map.guessed -> tr("map: about {0}", map.kmh)
      else -> tr("map: {0}", map.kmh)
    }
    LabeledChoices(spec, "$label  ·  $says", CAMERA_LIMITS, userLimits[com.thealgothrim.overworld.traffic.CameraBook.key(at)], { it?.toString() ?: tr("Map") }) { book.setLimit(at, it) }
  }
  Rows(theme.skin, listOf(Setting(tr("Clear this list"), tr("Tap again to clear the cameras passed. Limits you set stay."), clears = true) { book.clearPassed() }), selected, tap)
}

@Composable
private fun VehicleTab(theme: OverworldTheme, spec: SkinSpec, selected: String?, tap: (Setting) -> Unit) {
  val prefs = AppModule.prefs
  val store = AppModule.themeStore
  val engine by prefs.engine.collectAsState()
  val pace by prefs.walkPace.collectAsState()
  val carGameHud by store.carGameHud.collectAsState()
  val carCamButton by store.carCamButton.collectAsState()
  val linkedAuto by store.linked.collectAsState()
  val (lockedReady, setUpLocked) = rememberLockedPhoneSetup()
  SkinSectionTitle(spec, tr("Engine type"))
  Gap(6)
  ChoiceRow(spec, EngineType.entries, engine, { if (it == EngineType.ELECTRIC) tr("EV") else it.label }, { prefs.setEngine(it) }) { e ->
    when (e) {
      EngineType.ELECTRIC -> GameIcon.CHARGING
      EngineType.CNG -> GameIcon.CNG
      else -> GameIcon.FUEL
    }
  }
  SkinHelp(spec, if (engine == EngineType.ELECTRIC) tr("Nearby finds charging stations instead of petrol pumps.") else tr("Nearby's fuel button looks for {0}.", if (Lang.tag == "de") engine.label else engine.label.lowercase()))
  SkinSectionTitle(spec, tr("Android Auto"))
  Rows(
      theme.skin,
      listOfNotNull(
          // The old game HUD exists only in test builds; Play builds keep Android Auto's own cards.
          Setting(
              tr("Car screen"),
              if (carGameHud) tr("Android Auto shows the game HUD: turn, time and street drawn in the theme.") else tr("Android Auto shows its own turn and ETA cards, in the theme's colour."),
              if (carGameHud) tr("Game HUD") else tr("Android Auto"),
          ) { store.setCarGameHud(!carGameHud) }.takeIf { store.carGameHudAllowed },
          Setting(
              tr("Same settings in the car"),
              if (linkedAuto) tr("The world, time of day and map layers you change here change on the car screen too, and the other way round.")
              else tr("The car screen keeps its own world, time of day and map layers."),
              onOff(linkedAuto),
          ) { store.setLinked(!linkedAuto) },
          Setting(tr("+ Cam on the car screen"), tr("A button on the car screen for marking a speed camera as you pass it, up top with End and Nearby on a trip."), onOff(carCamButton)) {
            store.setCarCamButton(!carCamButton)
          },
          Setting(
              tr("Phone locked"),
              if (lockedReady) tr("Keeps navigating with the phone locked in your pocket: the battery saver leaves the app alone. Tap to change it in Android's settings.")
              else tr("Tap to keep it navigating with the phone locked: say yes when Android asks to let it run in the background."),
              if (lockedReady) tr("Works") else tr("Set up"),
          ) { setUpLocked() },
      ),
      selected,
      tap,
  )
  SkinSectionTitle(spec, tr("Walking"))
  Gap(6)
  ChoiceRow(spec, WalkPace.entries, pace, { it.label }, { prefs.setWalkPace(it) })
  SkinHelp(spec, tr("How fast walking routes reckon you walk: {0} km/h. Android Auto always plans a car's route.", "%.1f".format(Lang.locale, pace.kmh)))
}

@Composable
private fun PrivacyTab(theme: OverworldTheme, spec: SkinSpec, saved: SavedState, selected: String?, tap: (Setting) -> Unit) {
  val prefs = AppModule.prefs
  val context = LocalContext.current
  val timeline by prefs.timeline.collectAsState()
  val keep by prefs.timelineKeep.collectAsState()
  val keepHistory by prefs.keepHistory.collectAsState()
  val history by AppModule.history.entries.collectAsState()
  val marked by AppModule.cameras.all.collectAsState()
  val located = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION).any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
  Rows(
      theme.skin,
      listOf(
          Setting(
              tr("Location"),
              if (located) tr("Overworld sees where you are while it's open, for the map, trips and Timeline. Tap again to change it in Android's settings.")
              else tr("Overworld can't see where you are. Tap again to allow it in Android's settings."),
              if (located) tr("Allowed") else tr("Off"),
              confirm = true,
          ) { runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
          Setting(
              tr("Timeline"),
              tr("Keeps your drives and the places you stop at while Overworld is open, on this phone only, never uploaded. See it in You > Timeline."),
              onOff(timeline),
          ) {
            if (timeline) AppModule.timeline.flush()
            prefs.setTimeline(!timeline)
          },
      ),
      selected,
      tap,
  )
  LabeledChoices(spec, tr("Keep Timeline for"), TimelineKeep.entries, keep, { it.label }) {
    prefs.setTimelineKeep(it)
    AppModule.timeline.startUp()
  }
  Rows(
      theme.skin,
      listOf(
          Setting(tr("Delete all Timeline"), tr("Tap again to delete every drive and stop Timeline has kept. This can't be undone."), clears = true) { AppModule.timeline.deleteAll() },
          Setting(tr("Keep search history"), tr("Searches, places you look at and directions are kept on this phone for Search and You > History."), onOff(keepHistory)) { prefs.setKeepHistory(!keepHistory) },
          Setting(tr("Clear search history"), if (history.isNotEmpty()) tr("Tap again to clear all {0} searches and places from history.", history.size) else tr("History is empty."), history.size.toString(), clears = history.isNotEmpty()) { AppModule.history.clear() },
          Setting(
              tr("Home"),
              if (saved.home != null) tr("Tap again to forget it. Set a new one from a place's Save button.") else tr("Search for your home, tap Save, then Home."),
              saved.home?.name ?: tr("Not set"),
              clears = saved.home != null,
          ) { AppModule.saved.setHome(null) },
          Setting(
              tr("Work"),
              if (saved.work != null) tr("Tap again to forget it. Set a new one from a place's Save button.") else tr("Search for your work place, tap Save, then Work."),
              saved.work?.name ?: tr("Not set"),
              clears = saved.work != null,
          ) { AppModule.saved.setWork(null) },
          Setting(
              tr("Recent destinations"),
              if (saved.recents.isNotEmpty()) tr("Places you've driven to, for the car's Where to card. Tap again to clear them; saved places stay.") else tr("Places you drive to show up on the car's Where to card."),
              saved.recents.size.toString(),
              clears = saved.recents.isNotEmpty(),
          ) { AppModule.saved.clearRecents() },
          Setting(
              tr("Marked cameras"),
              if (marked.isNotEmpty()) tr("Speed cameras you added with + Cam in the car, or Mark a camera here on the phone. Tap again to remove them all.")
              else tr("None yet. Turn on + Cam on the car screen (Vehicle) and tap it as you pass one; it beeps there from then on."),
              marked.size.toString(),
              clears = marked.isNotEmpty(),
          ) { AppModule.cameras.clear() },
      ),
      selected,
      tap,
  )
}

@Composable
private fun OfflineTab(theme: OverworldTheme, spec: SkinSpec, selected: String?, tap: (Setting) -> Unit, onDownloadArea: () -> Unit) {
  val offline = AppModule.offline
  val prefs = AppModule.prefs
  LaunchedEffect(Unit) { offline.refresh() }
  val areas by offline.areas.collectAsState()
  val wifi by prefs.offlineWifiOnly.collectAsState()
  val auto by prefs.offlineAutoUpdate.collectAsState()
  var renaming by remember { mutableStateOf<Long?>(null) }
  var newName by remember { mutableStateOf("") }
  SkinPrimaryButton(spec, tr("Download this area"), onDownloadArea, Modifier.fillMaxWidth(), GameIcon.DOWNLOAD)
  SkinHelp(spec, tr("The map draws without internet inside downloaded areas, in every world. Routes and search still need a connection."))
  if (areas.isNotEmpty()) SkinSectionTitle(spec, tr("Downloaded"))
  areas.forEach { a ->
    val status =
        when {
          a.error != null && !a.complete -> a.error
          a.downloading -> tr("Downloading {0}%", (a.progress * 100).toInt())
          a.complete -> tr("{0} MB · saved {1}", a.megabytes, agoText(a.savedAt))
          else -> tr("Paused at {0}%", (a.progress * 100).toInt())
        }
    Rows(theme.skin, listOf(Setting(a.name, tr("Tap {0}, Rename or Delete below.", com.thealgothrim.overworld.offline.offlineAction(a.downloading, a.complete)), status) {}), selected, tap)
    if (selected == a.name) {
      Gap(6)
      if (renaming == a.id) {
        SkinField(spec, newName, { newName = it }, tr("Area name"))
        Gap(6)
        SkinPrimaryButton(spec, tr("Rename"), { if (newName.isNotBlank()) offline.rename(a.id, newName.trim()); renaming = null }, Modifier.fillMaxWidth(), GameIcon.EDIT)
      } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          // An unfinished area carries on from where it stopped; only a finished one is fetched again.
          val action = com.thealgothrim.overworld.offline.offlineAction(a.downloading, a.complete)
          ChoiceChip(
              spec, action, false,
              {
                when (action) {
                  tr("Pause") -> offline.pause(a.id)
                  tr("Resume") -> offline.resume(a.id)
                  else -> offline.update(a.id)
                }
              },
              Modifier.weight(1f), GameIcon.DOWNLOAD,
          )
          ChoiceChip(spec, tr("Rename"), false, { renaming = a.id; newName = a.name }, Modifier.weight(1f), GameIcon.EDIT)
          ChoiceChip(spec, tr("Delete"), false, { offline.delete(a.id) }, Modifier.weight(1f), GameIcon.DELETE)
        }
      }
      Gap(6)
    }
  }
  Gap(6)
  Rows(
      theme.skin,
      listOf(
          Setting(tr("Download over Wi-Fi only"), tr("Downloads wait for Wi-Fi so they don't use mobile data."), onOff(wifi)) { prefs.setOfflineWifiOnly(!wifi) },
          Setting(tr("Auto-update offline maps"), tr("Areas older than a month download again by themselves when the app opens (on Wi-Fi when that's set)."), onOff(auto)) { prefs.setOfflineAutoUpdate(!auto) },
      ),
      selected,
      tap,
  )
}

@Composable
private fun AlertsTab(theme: OverworldTheme, spec: SkinSpec, selected: String?, tap: (Setting) -> Unit) {
  val prefs = AppModule.prefs
  val context = LocalContext.current
  var allowed by remember { mutableStateOf(Notices.allowed(context)) }
  val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = Notices.allowed(context) }
  val parking by prefs.notifyParking.collectAsState()
  val recap by prefs.notifyRecap.collectAsState()
  val offline by prefs.notifyOffline.collectAsState()
  val updates by prefs.notifyUpdates.collectAsState()
  val wantedFlash by prefs.wantedFlash.collectAsState()
  if (!allowed) {
    SkinSecondaryButton(
        spec,
        tr("Allow notifications"),
        {
          if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
          else runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        },
        Modifier.fillMaxWidth(),
        GameIcon.BELL,
    )
    SkinHelp(spec, tr("Android isn't showing Overworld's notifications. The trip's own notification needs them too."))
    Gap(6)
  }
  Rows(
      theme.skin,
      listOf(
          Setting(tr("Parking reminders"), tr("When your parked car has a time limit: 10 minutes before it runs out, and when it does."), onOff(parking)) {
            prefs.setNotifyParking(!parking)
            Notices.scheduleParking(context, if (!parking) AppModule.saved.state.value.parking?.until else null)
          },
          Setting(tr("Timeline recap"), tr("Once a month: last month's distance, trips and places, from your Timeline."), onOff(recap)) { prefs.setNotifyRecap(!recap) },
          Setting(tr("Offline map ready"), tr("When an area you downloaded has finished."), onOff(offline)) { prefs.setNotifyOffline(!offline) },
          Setting(tr("Updates"), tr("The dot on Settings when a newer Overworld is out."), onOff(updates)) { prefs.setNotifyUpdates(!updates) },
          Setting(
              tr("Wanted flash"),
              tr("In GTA V and GTA VI: pass a speed camera over the limit and the map flashes red and blue for a moment, like a police chase in the games."),
              onOff(wantedFlash),
          ) { prefs.setWantedFlash(!wantedFlash) },
          Setting(tr("Android's notification settings"), tr("Sounds and how each kind shows, in Android's own settings. Tap again to open them."), confirm = true) {
            runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
          },
      ),
      selected,
      tap,
  )
}

/** The old tab is gone before the new one shows: crossed, their rows printed over each other. */
private const val TAB_GAP = 90

/** A row's explanation: it unfolds under the row and folds away when another row is picked. */
@Composable
private fun Unfold(visible: Boolean, content: @Composable () -> Unit) =
    androidx.compose.animation.AnimatedVisibility(
        visible,
        enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(Motion.MEDIUM, easing = Motion.Emphasized)) +
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Motion.MEDIUM - 50, easing = Motion.Enter)),
        exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(Motion.SHORT + 50, easing = Motion.Exit)) +
            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(Motion.SHORT - 50, easing = Motion.Exit)),
        label = "description",
    ) { content() }

/** A tab's rows in the game's menu style, each explained under it when tapped. */
@Composable
private fun Rows(skin: Skin, rows: List<Setting>, selected: String?, tap: (Setting) -> Unit) {
  rows.forEach { r ->
    val isSelected = selected == r.label
    // A row that will forget something on the next tap turns red.
    val armed = isSelected && r.clears
    when (skin) {
      Skin.GTA -> {
        GtaMenuRow(r.label, isSelected, { tap(r) }, value = r.value, labelColor = if (armed) Gta.Red else null)
        Unfold(isSelected) { GtaDescription(r.description, color = if (armed) Gta.Red else Gta.White) }
      }
      Skin.GTA6 -> {
        ViMenuRow(r.label, isSelected, { tap(r) }, value = r.value, labelColor = if (armed) Vi.Red else null)
        Unfold(isSelected) { ViDescription(r.description, color = if (armed) Vi.Red else Vi.White) }
      }
      Skin.RDR -> {
        RdrMenuRow(r.label, isSelected, { tap(r) }, value = r.value, labelColor = if (armed) Rdr.Red else null)
        Unfold(isSelected) { RdrDescription(r.description, color = if (armed) Rdr.Red else Rdr.GreyLight) }
      }
      Skin.ALGO -> {
        com.thealgothrim.overworld.ui.algo.AlgoMenuRow(r.label, isSelected, { tap(r) }, value = r.value, labelColor = if (armed && !isSelected) com.thealgothrim.overworld.ui.algo.Algo.CrimsonText else null)
        Unfold(isSelected) { com.thealgothrim.overworld.ui.algo.AlgoDescription(r.description, color = if (armed) com.thealgothrim.overworld.ui.algo.Algo.CrimsonText else com.thealgothrim.overworld.ui.algo.Algo.Sub) }
      }
    }
  }
}
