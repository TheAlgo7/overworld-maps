package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.tr
import com.thealgothrim.overworld.ui.skin.Shade
import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.LockedPhone
import com.thealgothrim.overworld.theme.MapTime
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.theme.Skin
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.GameIconView
import com.thealgothrim.overworld.ui.skin.SkinPrimaryButton
import com.thealgothrim.overworld.ui.skin.SkinSecondaryButton
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.spec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Whether the tour is up: on the first run, and again from Settings > About (or a debug build's
 * DEBUG_UI --ez intro true).
 */
object Intro {
  val open = MutableStateFlow(false)

  /** Just the app icons page, as "what's new" for people who took the tour before it had one (0.7.2). */
  val iconsOnly = MutableStateFlow(false)

  /** At the app's start: up on a fresh install; people from before 0.6.8 are marked as done. */
  fun atStart() {
    val prefs = AppModule.prefs
    if (!prefs.introDone && prefs.usedBefore) prefs.finishIntro()
    if (!prefs.introDone) open.value = true
    else if (!prefs.iconsTourSeen) {
      iconsOnly.value = true
      open.value = true
    }
  }

  fun finish() {
    AppModule.prefs.finishIntro()
    AppModule.prefs.seeIconsTour()
    open.value = false
    iconsOnly.value = false
  }
}

private enum class IntroPage { WELCOME, WORLD, FIND, TRIP, CAR, ICONS, PRIVATE, PERMISSIONS }

/**
 * The first-run tour, eight pages over the live map in the world's own menu look: welcome, the
 * world (picked here, so the map behind changes as you tap), finding places, a trip, Android Auto,
 * the app icons, offline and privacy, then the permissions, each asked for beside the reason. No
 * pictures of the app (it is right there behind) except the icons, which live on the home screen.
 * Skip is always one tap; Back steps back a page. [Intro.iconsOnly] shows the icons page alone.
 */
@Composable
fun IntroScreen(theme: OverworldTheme) {
  val spec = theme.spec
  val iconsOnly by Intro.iconsOnly.collectAsState()
  val pages = if (iconsOnly) listOf(IntroPage.ICONS) else IntroPage.entries
  val pager = rememberPagerState { pages.size }
  val scope = rememberCoroutineScope()
  fun go(page: Int) = scope.launch { pager.animateScrollToPage(page) }
  val last = pager.currentPage == pages.size - 1

  BackHandler { if (pager.currentPage > 0) go(pager.currentPage - 1) else Intro.finish() }
  StatusBars.Over(darkBehind = true)

  Box(
      Modifier.fillMaxSize()
          // The map shows through in the middle, where the world page changes it. The top is all but
          // black: the steps and Skip sat on the map's own search bar and read as part of it.
          .background(
              Brush.verticalGradient(
                  0f to Color(0xFA000000), 0.14f to Color(0xF5000000), 0.3f to Shade.Black25, 0.55f to Shade.Black40, 0.86f to Shade.Black92, 1f to Color(0xFA000000)
              )
          )
          .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
          .windowInsetsPadding(WindowInsets.safeDrawing)
  ) {
    Column(Modifier.widthIn(max = 520.dp).fillMaxSize().align(Alignment.TopCenter)) {
      // Skip's height even on the last page, where it goes: the steps stay put as the last one lights.
      Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (pages.size > 1) Steps(spec, pages.size, pager.currentPage, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
        if (!last) {
          Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).clickable { Intro.finish() }.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            SkinText(spec.title(tr("Skip")), spec.title, spec.titleSize(17.sp, 18.sp), spec.fg, spacing = spec.titleSpacing)
          }
        }
      }
      HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.Bottom) { page ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), verticalArrangement = Arrangement.Bottom) {
          Column(Modifier.fillMaxWidth().instrument(spec).padding(horizontal = 18.dp, vertical = 18.dp)) {
            when (pages[page]) {
              IntroPage.WELCOME -> WelcomePage(spec, theme)
              IntroPage.WORLD -> WorldPage(spec, theme)
              IntroPage.FIND -> FindPage(spec)
              IntroPage.TRIP -> TripPage(spec, theme)
              IntroPage.CAR -> CarPage(spec)
              IntroPage.ICONS -> IconsPage(spec, theme, whatsNew = iconsOnly)
              IntroPage.PRIVATE -> PrivatePage(spec)
              IntroPage.PERMISSIONS -> PermissionsPage(spec)
            }
          }
        }
      }
      Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (pager.currentPage > 0) SkinSecondaryButton(spec, tr("Back"), { go(pager.currentPage - 1) })
        val next = when {
          iconsOnly -> tr("Got it")
          pager.currentPage == 0 -> tr("Start the tour")
          last -> tr("Let's drive")
          else -> tr("Next")
        }
        SkinPrimaryButton(spec, next, { if (last) Intro.finish() else go(pager.currentPage + 1) }, Modifier.weight(1f))
      }
    }
  }
}

/** Where you are in the tour: a short bar per page, the current one in the accent. */
@Composable
private fun Steps(spec: SkinSpec, count: Int, page: Int, modifier: Modifier = Modifier) {
  Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
    repeat(count) { i ->
      val width by androidx.compose.animation.core.animateDpAsState(
          if (i == page) 22.dp else 12.dp,
          androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
          label = "step",
      )
      val colour by androidx.compose.animation.animateColorAsState(
          if (i == page) spec.accent else spec.fg.copy(alpha = if (i < page) 0.6f else 0.25f),
          androidx.compose.animation.core.tween(Motion.MEDIUM, easing = Motion.Emphasized),
          label = "step colour",
      )
      Box(
          Modifier.width(width)
              .height(4.dp)
              .clip(RoundedCornerShape(if (spec.rounded) 2.dp else 0.dp))
              .background(colour)
      )
    }
  }
}

@Composable
private fun Heading(spec: SkinSpec, title: String, line: String? = null) {
  SkinText(spec.title(title), spec.title, spec.titleSize(28.sp, 30.sp), spec.fg, Modifier.entrance(rise = 18), maxLines = 2, spacing = spec.titleSpacing)
  line?.let { SkinText(it, spec.body, 15.sp, spec.sub, Modifier.padding(top = 6.dp).entrance(rise = 18), maxLines = 4) }
  Spacer(Modifier.height(14.dp))
}

/** One thing the app does: its icon in the accent, a name, a line on how to use it. */
@Composable
private fun Feature(spec: SkinSpec, order: Int, icon: GameIcon, title: String, text: String) {
  Row(Modifier.fillMaxWidth().entrance(order).padding(vertical = 7.dp)) {
    GameIconView(icon, spec.accent, Modifier.padding(top = 2.dp).size(24.dp))
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      SkinText(title, spec.body, 16.sp, spec.fg, maxLines = 2)
      SkinText(text, spec.body, 14.sp, spec.sub, Modifier.padding(top = 2.dp), maxLines = 4)
    }
  }
}

@Composable
private fun ColumnScope.WelcomePage(spec: SkinSpec, theme: OverworldTheme) {
  val choice by AppModule.appIcons.choice.collectAsState()
  // The app's icon beside the title, not above it: on a small phone with big text the extra row
  // pushed the last line under "Start the tour".
  Row(Modifier.entrance(rise = 18), verticalAlignment = Alignment.CenterVertically) {
    androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(choice.forWorld(theme.id).preview), null,
        Modifier.size(52.dp).clip(RoundedCornerShape(26)),
    )
    Spacer(Modifier.width(14.dp))
    SkinText(spec.title(tr("Welcome to Overworld")), spec.title, spec.titleSize(28.sp, 30.sp), spec.fg, Modifier.weight(1f), maxLines = 2, spacing = spec.titleSpacing)
  }
  SkinText(tr("Real roads, drawn as a game's map. Directions, speed cameras and your saved places, on your phone and in Android Auto."), spec.body, 15.sp, spec.sub, Modifier.padding(top = 6.dp).entrance(rise = 18), maxLines = 4)
  Spacer(Modifier.height(14.dp))
  Feature(spec, order = 1, GameIcon.NAVIGATE, tr("A quick tour"), tr("Eight short pages, about a minute. Skip any time; Settings > About has it again."))
  Feature(spec, order = 2, GameIcon.SHIELD, tr("Eyes on the road"), tr("Set your trip before you drive. Road signs and the law always come before the app."))
}

@Composable
private fun ColumnScope.WorldPage(spec: SkinSpec, theme: OverworldTheme) {
  val store = AppModule.themeStore
  val time by store.mapTime.collectAsState()
  Heading(spec, tr("Pick your world"), tr("Each one redraws every road, building and icon. The map behind changes as you tap."))
  ThemeGrid(spec, theme.id, gap = 10.dp) { WorldSwitch.select(it) }
  if (theme.timeOfDay) {
    Spacer(Modifier.height(8.dp))
    LabeledChoices(spec, tr("Time of day"), MapTime.entries, time, { it.label }) { store.setMapTime(it) }
  }
  SkinHelp(spec, tr("Change it any time in Settings > Display. The car screen can have a world of its own."))
}

@Composable
private fun ColumnScope.FindPage(spec: SkinSpec) {
  Heading(spec, tr("Find your way"))
  Feature(spec, order = 1, GameIcon.SEARCH, tr("Search"), tr("A place, an address, or what's near: petrol, food, parking."))
  Feature(spec, order = 2, GameIcon.PIN, tr("Hold the map"), tr("Drops a waypoint anywhere. Then tap Directions."))
  Feature(spec, order = 3, GameIcon.HOME, tr("Home and Work"), tr("Set them once and they're a tap away, above the map."))
  Feature(spec, order = 4, GameIcon.PARKING, tr("My car"), tr("When a drive ends, Overworld offers to save where you parked."))
  Feature(spec, order = 5, GameIcon.STAR, tr("Saved"), tr("Favourites, Want to go and lists of your own, under You."))
  Feature(spec, order = 6, GameIcon.LAYERS, tr("Map layers"), tr("Place icons, traffic lights, 3D buildings and the north marker, on or off."))
}

@Composable
private fun ColumnScope.TripPage(spec: SkinSpec, theme: OverworldTheme) {
  Heading(spec, tr("On the road"))
  Feature(spec, order = 1, GameIcon.NAVIGATE, tr("Turn by turn"), tr("The next move at the top, the one after it below, and a voice that says them."))
  if (AppModule.traffic.hasLiveTraffic) Feature(spec, order = 2, GameIcon.ROUTE, tr("Live traffic"), tr("Slow stretches of your route turn {0}, and the time to go counts them.", if (theme.skin == Skin.ALGO) tr("amber and orange") else tr("amber and red")))
  Feature(spec, order = 3, GameIcon.CAMERA, tr("Speed cameras"), tr("Shown ahead with two short beeps. Passing one we missed? Mark it from the trip's menu, or with + Cam in the car."))
  Feature(spec, order = 4, GameIcon.SPEEDOMETER, tr("Speed and limit"), tr("Your speed, and the road's limit where it's known."))
  Feature(spec, order = 5, GameIcon.SOUND_OFF, tr("Quiet"), tr("One tap mutes the voice. The turns still show."))
}

@Composable
private fun ColumnScope.CarPage(spec: SkinSpec) {
  Heading(spec, tr("Made for Android Auto"), tr("The car is where Overworld is at its best."))
  Feature(spec, order = 1, GameIcon.CAR, tr("Plug in, or connect wirelessly"), tr("Overworld is in Android Auto's list of apps. Open it from there."))
  Feature(spec, order = 2, GameIcon.LAYERS, tr("A look of its own"), tr("The car screen keeps its own world, time of day and map details."))
  Feature(spec, order = 3, GameIcon.SETTINGS, tr("Your phone becomes the remote"), tr("Search, saved places, the trip and the car's settings, a thumb away on the phone."))
  Feature(spec, order = 4, GameIcon.SHIELD, tr("Phone locked, still guiding"), tr("Trips go on with the phone in your pocket once Android lets Overworld run in the background (last page)."))
}

/**
 * The app icons (his ask, 17 Dec 2026): the phone's world's set as they look in Settings, locked ones
 * dimmed with the distance on them, then how they unlock. Shown alone as "what's new" ([whatsNew]).
 */
@Composable
private fun ColumnScope.IconsPage(spec: SkinSpec, theme: OverworldTheme, whatsNew: Boolean) {
  val km by AppModule.odometer.km.collectAsState()
  val bought by AppModule.iconShop.owned.collectAsState()
  val coded by AppModule.iconCodes.owned.collectAsState()
  val owned = remember(bought, coded) { com.thealgothrim.overworld.IconProducts.icons(bought) + com.thealgothrim.overworld.IconCodes.icons(coded) }
  val world = com.thealgothrim.overworld.WorldOdometer.WORLD_TIERS.map { grouped(it.toInt()) }
  val all = com.thealgothrim.overworld.WorldOdometer.ALL_TIERS.map { grouped(it.toInt()) }
  // No line under the title: in Red Dead's type on a 384 dp phone the page ran under its button.
  Heading(spec, if (whatsNew) tr("New: app icons") else tr("Your icon levels up"))
  val row = com.thealgothrim.overworld.AppIcon.entries.filter { it.world == theme.id }
  // One label size for the row, as in Settings: each fitting its own made "50 km" outsize "Original".
  androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().entrance(1).padding(bottom = 6.dp)) {
    val labelSize =
        sharedFitSize(
            row.map { appIconLabel(it, !it.unlocked(km, owned)) },
            androidx.compose.ui.text.TextStyle(fontFamily = appIconLabelFont(spec), letterSpacing = spec.titleSpacing),
            (maxWidth - 8.dp * 4) / 5 - 6.dp,
            appIconLabelMax(spec),
            7.sp,
        )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      row.forEach { i -> AppIconTile(spec, i, selected = false, modifier = Modifier.weight(1f), locked = !i.unlocked(km, owned), labelSize = labelSize) {} }
      repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
    }
  }
  Feature(spec, order = 2, GameIcon.CAR, tr("Drive to unlock"), tr("Your icon follows your world. Three more unlock at {0}, {1} and {2} km in it.", world[0], world[1], world[2]))
  Feature(spec, order = 3, GameIcon.STAR, tr("The Overworld set"), tr("Three more for all worlds' km together: {0}, {1} and {2}.", all[0], all[1], all[2]))
  Feature(spec, order = 4, GameIcon.SETTINGS, tr("Pick yours"), tr("Settings > Display > App icon. Can't wait? Unlock one there with a one-time purchase."))
}

@Composable
private fun ColumnScope.PrivatePage(spec: SkinSpec) {
  Heading(spec, tr("Offline and private"))
  Feature(spec, order = 1, GameIcon.OFFLINE, tr("Offline maps"), tr("Download your area in Settings > Offline and its map shows with no signal. Directions still need a connection."))
  Feature(spec, order = 2, GameIcon.TIMELINE, tr("Timeline"), tr("Where you've been, kept only on this phone. Turn it off, or set it to delete itself, in Settings > Privacy."))
  Feature(spec, order = 3, GameIcon.PROFILE, tr("No account, no ads"), tr("Nothing to sign in to. Your saved places and history stay on this phone."))
  Feature(spec, order = 4, GameIcon.FLAG, tr("Something wrong?"), tr("Settings > About > Report a problem sends the developer what the app saw, only when you press Send."))
}

@Composable
private fun ColumnScope.PermissionsPage(spec: SkinSpec) {
  val context = LocalContext.current
  fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
  var check by remember { mutableIntStateOf(0) }
  // Back from Android's own screens (the battery one, app settings): look again.
  LifecycleResumeEffect(Unit) {
    check++
    onPauseOrDispose {}
  }
  val location = remember(check) { granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION) }
  val notices = remember(check) { Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || granted(Manifest.permission.POST_NOTIFICATIONS) }
  val battery = remember(check) { LockedPhone.batteryUnrestricted(context) }
  LaunchedEffect(location) { if (location) AppModule.viewModel.setLocationPermission(true) }

  // After a no, Android may not show its dialog again (twice, and it never does): Allow then opens
  // Overworld's page in Android's settings, where it can still be switched on.
  var refused by remember { mutableStateOf(setOf<String>()) }
  fun appSettings() =
      runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
  val askLocation =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        AppModule.viewModel.setLocationPermission(result.values.any { it })
        if (result.values.none { it }) refused = refused + "location"
        check++
      }
  val askNotices =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) refused = refused + "notices"
        check++
      }
  val askBattery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { check++ }

  Heading(spec, tr("Three permissions"), tr("Each one is asked for by Android. Say no to any; Overworld still opens, with less."))
  Permission(spec, order = 1, GameIcon.LOCATE, tr("Location"), tr("To show where you are and guide you. Needed for directions."), location) {
    if ("location" in refused) appSettings()
    else askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
  }
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    Permission(spec, order = 2, GameIcon.BELL, tr("Notifications"), tr("The trip while the app is in the background, your parking time, and offline maps when they're ready."), notices) {
      if ("notices" in refused) appSettings() else askNotices.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
  }
  Permission(spec, order = 3, GameIcon.SHIELD, tr("Run with the phone locked"), tr("Android pauses apps it thinks are idle; this keeps directions going in your pocket."), battery) {
    // MainActivity asks this once too; asked here, it won't ask again.
    context.getSharedPreferences("overworld", android.content.Context.MODE_PRIVATE).edit().putBoolean("askedBattery", true).apply()
    @SuppressLint("BatteryLife")
    val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
    runCatching { askBattery.launch(ask) }
  }
}

/** A permission: what it's for, and Allow, or "Allowed" once Android says it is. */
@Composable
private fun Permission(spec: SkinSpec, order: Int, icon: GameIcon, title: String, why: String, allowed: Boolean, onAllow: () -> Unit) {
  Row(Modifier.fillMaxWidth().entrance(order).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    GameIconView(icon, spec.accent, Modifier.size(24.dp))
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      SkinText(title, spec.body, 16.sp, spec.fg)
      SkinText(why, spec.body, 14.sp, spec.sub, Modifier.padding(top = 2.dp), maxLines = 4)
    }
    Spacer(Modifier.width(10.dp))
    // Allow gives way to "Allowed" the moment Android says yes.
    androidx.compose.animation.AnimatedContent(
        allowed,
        transitionSpec = {
          (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(Motion.MEDIUM, easing = Motion.Enter)) +
              androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(Motion.MEDIUM, easing = Motion.Enter), initialScale = 0.85f)) togetherWith
              androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(Motion.SHORT, easing = Motion.Exit))
        },
        contentAlignment = Alignment.CenterEnd,
        label = "allowed",
    ) { yes ->
      if (yes) SkinText(spec.title(tr("Allowed")), spec.title, spec.titleSize(15.sp, 16.sp), spec.good, spacing = spec.titleSpacing)
      else SkinPrimaryButton(spec, tr("Allow"), onAllow)
    }
  }
}
