package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.tr
import com.thealgothrim.overworld.lang.Lang
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import java.time.LocalTime
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random

/** Whether distances and speeds show in miles (Settings > Display > Distance units). */
val milesNow: Boolean
  get() = runCatching { com.thealgothrim.overworld.AppModule.prefs.units.value.miles }.getOrDefault(false)

/** A distance in the chosen units: metres then km, or feet then miles. */
fun formatDistance(meters: Double): String =
    if (milesNow) {
      val miles = meters / 1609.344
      if (miles < 0.1) "${max(10, (meters * 3.28084 / 10).roundToInt() * 10)} ft"
      else if (miles < 10) "%.1f mi".format(Lang.locale, miles)
      else "${miles.roundToInt()} mi"
    } else if (meters < 950) "${max(10, (meters / 10).roundToInt() * 10)} m"
    else if (meters < 100_000) "%.1f km".format(Lang.locale, meters / 1000)
    else "${(meters / 1000).roundToInt()} km"

/** A speed in km/h, shown in the chosen units (mph with miles). */
fun displaySpeed(kmh: Int): Int = if (milesNow) (kmh / 1.609344).roundToInt() else kmh

/** The speed unit in the chosen units, in the game's case. */
fun speedUnit(upper: Boolean): String = if (milesNow) (if (upper) "MPH" else "mph") else if (upper) "KM/H" else "km/h"

/** A drive's length in words; "None" for a time that isn't one (no route), which rounding would crash on. */
fun formatDuration(seconds: Double): String {
  if (!seconds.isFinite()) return tr("None")
  val min = (seconds / 60).roundToInt().coerceAtLeast(1)
  return if (min < 60) "$min min" else if (min % 60 == 0) "${min / 60} h" else "${min / 60} h ${min % 60} min"
}

/** 1,250 or 1.250, as the app's language groups it. */
fun grouped(n: Int): String = "%,d".format(Lang.locale, n)

/** Arrival time: "10:05 pm" in English, "22:05" in German and Italian. */
fun arrivalClock(seconds: Double): String =
    Lang.clock(LocalTime.now().plusSeconds(seconds.toLong()))

/** Red Dead's paper: faint grain and a warm vignette over the map. [strength] scales both. */
@Composable
fun PaperOverlay(strength: Float = 1f) {
  val grain = remember { paperGrain() }
  Canvas(Modifier.fillMaxSize()) {
    drawRect(ShaderBrush(ImageShader(grain, TileMode.Repeated, TileMode.Repeated)), alpha = 0.22f * strength)
    drawRect(
        Brush.radialGradient(
            0.55f to Color.Transparent,
            1f to Color(0x6B4A3016).copy(alpha = 0.42f * strength),
            center = Offset(size.width / 2f, size.height * 0.45f),
            radius = size.maxDimension * 0.62f,
        )
    )
  }
}

private fun paperGrain(): ImageBitmap {
  val n = 160
  val rnd = Random(7)
  val pixels = IntArray(n * n) {
    val a = (rnd.nextFloat() * rnd.nextFloat() * 150).toInt()
    (a shl 24) or (0x55 shl 16) or (0x3B shl 8) or 0x1A
  }
  return android.graphics.Bitmap.createBitmap(pixels, n, n, android.graphics.Bitmap.Config.ARGB_8888)
      .asImageBitmap()
}
