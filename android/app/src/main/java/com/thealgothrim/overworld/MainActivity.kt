package com.thealgothrim.overworld

import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope
import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.stadiamaps.ferrostar.core.isNavigating
import com.thealgothrim.overworld.car.navigationDestination
import com.thealgothrim.overworld.ui.PhoneScreen
import com.thealgothrim.overworld.ui.skin.LocalIconSkin
import uniffi.ferrostar.createFerrostarLogger

class MainActivity : ComponentActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    com.thealgothrim.overworld.ui.WorldSwitch.attach(this)
    AppModule.init(this)
    AppModule.ferrostarCore.spokenInstructionObserver = AppModule.spokenInstructions
    createFerrostarLogger()
    // 0.6: notification channels, Timeline auto-delete and last month's recap, offline areas.
    com.thealgothrim.overworld.notify.Notices.channels(this)
    if (savedInstanceState == null) {
      // A fresh install starts with the tour, which asks for the permissions itself.
      com.thealgothrim.overworld.ui.Intro.atStart()
      AppModule.timeline.startUp()
      AppModule.offline.refresh()
    }

    setContent {
      val theme by AppModule.themeStore.theme.collectAsState()
      // By the map in view, not the world: GTA VI's night map is dark under a light world, and its
      // black status bar icons all but vanished on the navy (review, 5 Dec).
      val variant by AppModule.viewModel.mapVariant.collectAsState()
      // A menu or the car remote over the top of the screen has the last say (see StatusBars).
      val darkBehind = com.thealgothrim.overworld.ui.StatusBars.darkBehind ?: theme.isDark(variant)
      LaunchedEffect(darkBehind) {
        val bars =
            if (darkBehind) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
      }

      // Samsung's app freezer paused the app mid-drive with the phone locked on a lap: GPS and the
      // trip stopped until the phone was unlocked. Battery "Unrestricted" keeps it out of the
      // freezer, so ask once, after the location prompt (Settings > Phone locked asks again).
      val battery = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
      val permissions =
          rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            AppModule.viewModel.setLocationPermission(
                result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                    result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            )
            val prefs = getSharedPreferences("overworld", MODE_PRIVATE)
            if (!LockedPhone.batteryUnrestricted(this) && !prefs.getBoolean("askedBattery", false)) {
              prefs.edit().putBoolean("askedBattery", true).apply()
              @SuppressLint("BatteryLife")
              val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
              battery.launch(ask)
            }
          }
      // The tour's last page asks, beside the reasons (IntroScreen). Skipped, or closed with something
      // still not allowed, the usual ask follows as the tour goes.
      val touring by com.thealgothrim.overworld.ui.Intro.open.collectAsState()
      LaunchedEffect(touring) {
        if (touring) return@LaunchedEffect
        val wanted =
            buildList {
              add(Manifest.permission.ACCESS_FINE_LOCATION)
              add(Manifest.permission.ACCESS_COARSE_LOCATION)
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
            }
        // Already allowed, Android answers at once with no dialog, and the result still reaches the map.
        permissions.launch(wanted.toTypedArray())
      }

      CompositionLocalProvider(LocalIconSkin provides theme.skin) {
        androidx.compose.foundation.layout.Box {
          PhoneScreen()
          // Over the map and the car remote alike, in the phone's world (it changes on page 2).
          val intro by com.thealgothrim.overworld.ui.Intro.open.collectAsState()
          // The tour fades in over the map at the first start, and away into it when done.
          androidx.compose.animation.AnimatedVisibility(
              intro,
              enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(com.thealgothrim.overworld.ui.Motion.LONG, easing = com.thealgothrim.overworld.ui.Motion.Enter)),
              exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(com.thealgothrim.overworld.ui.Motion.MEDIUM, easing = com.thealgothrim.overworld.ui.Motion.Exit)) +
                  androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(com.thealgothrim.overworld.ui.Motion.MEDIUM, easing = com.thealgothrim.overworld.ui.Motion.Exit), targetScale = 1.04f),
              label = "tour",
          ) { com.thealgothrim.overworld.ui.IntroScreen(theme) }
          com.thealgothrim.overworld.ui.WorldSwitchOverlay()
        }
      }
    }
    // Not again after the screen is rebuilt (dark mode switched, say): the place is already shown.
    if (savedInstanceState == null) openPlace(intent)
  }

  /** Notes where each touch starts, so a world switch opens from the tapped picture. */
  override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
    if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) com.thealgothrim.overworld.ui.WorldSwitch.touched(ev.x, ev.y)
    return super.dispatchTouchEvent(ev)
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    openPlace(intent)
  }

  /** A place shared in (Google Maps' Share > Overworld) or a geo: link opened with Overworld. */
  private fun openPlace(intent: Intent?) {
    val vm = AppModule.viewModel
    when (intent?.action) {
      Intent.ACTION_SEND -> {
        val text =
            listOfNotNull(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT))
                .flatMap { it.lines() }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString("\n")
        if (text.isNotBlank()) vm.openShared(text)
      }
      Intent.ACTION_VIEW -> vm.openDestination(intent.navigationDestination() ?: return)
    }
  }

  override fun onStart() {
    super.onStart()
    // Voice prompts are shared with the car and live as long as the app (see AppModule), so they
    // are started here but never shut down with this screen.
    AppModule.startVoice()
    AppModule.viewModel.mapInView(true)
    // A newer version out? (Settings shows a dot.) At most every few hours.
    lifecycleScope.launch { AppModule.updates.check() }
    // Icons bought, refunded, or redeemed with a Play promo code in the Play Store since last time.
    AppModule.iconShop.refresh()
    // Offline areas older than a month refresh by themselves (Settings > Offline).
    lifecycleScope.launch {
      kotlinx.coroutines.delay(5_000)
      AppModule.offline.autoUpdate()
    }
  }

  override fun onStop() {
    super.onStop()
    AppModule.viewModel.mapInView(false)
    // What the Timeline has so far is kept in case Android ends the app in the background.
    AppModule.timeline.flush()
    // A new world or icon pick shows on the launcher once the app is left: switching closes the
    // screen the old icon opened, so never in view, and never mid-trip (the map would close).
    if (!isChangingConfigurations && !AppModule.viewModel.navigationUiState.value.isNavigating())
        AppModule.appIcons.apply(AppModule.themeStore.theme.value.id)
  }
}
