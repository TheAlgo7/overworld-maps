package com.thealgothrim.overworld.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.ui.skin.spec
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.maplibre.android.maps.MapView

/**
 * Changing worlds on the phone: the old world is held as a picture over the screen while the new one
 * draws under it, then a circle opens from where the finger tapped and wipes it away, its edge in the
 * new world's colour, like a game loading into another map. The picture is the whole window (map
 * included, which Compose can't record), taken with PixelCopy. The car screen switches as before.
 */
object WorldSwitch {
  internal class Shot(val image: ImageBitmap, val origin: Offset?)

  internal val shot = MutableStateFlow<Shot?>(null)
  private var window: WeakReference<Window>? = null
  @Volatile private var touch: Offset? = null

  fun attach(activity: Activity) {
    window = WeakReference(activity.window)
  }

  /** Where the last finger went down, in window pixels: the circle opens there. */
  fun touched(x: Float, y: Float) {
    touch = Offset(x, y)
  }

  /** The phone's world, switched with the wipe; at once when there's no screen to picture. */
  fun select(id: String) {
    val store = AppModule.themeStore
    val w = window?.get()
    val decor = w?.peekDecorView()
    if (w == null || decor == null || decor.width <= 0 || decor.height <= 0 || store.theme.value.id == id || shot.value != null) {
      store.select(id)
      return
    }
    val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
    val origin = touch
    val ok =
        runCatching {
              PixelCopy.request(
                  w,
                  bitmap,
                  { result ->
                    // Shown and switched in the same main-thread turn, so the first frame of the new
                    // world is already under the picture.
                    if (result == PixelCopy.SUCCESS) shot.value = Shot(bitmap.asImageBitmap(), origin)
                    store.select(id)
                  },
                  Handler(Looper.getMainLooper()),
              )
            }
            .isSuccess
    if (!ok) store.select(id)
  }

  /** Waits for the map to load the new world's style and draw it whole (or gives up: see the caller). */
  internal suspend fun mapDrawn(root: View) {
    val map = findMapView(root) ?: return delay(SHORT_WAIT_MS)
    suspendCancellableCoroutine { cont ->
      var styled = false
      val frame =
          object : MapView.OnDidFinishRenderingFrameListener {
            override fun onDidFinishRenderingFrame(fully: Boolean, frameEncodingTime: Double, frameRenderingTime: Double) {
              if (!styled || !fully || !cont.isActive) return
              map.removeOnDidFinishRenderingFrameListener(this)
              cont.resume(Unit)
            }
          }
      val style = MapView.OnDidFinishLoadingStyleListener { styled = true }
      map.addOnDidFinishLoadingStyleListener(style)
      map.addOnDidFinishRenderingFrameListener(frame)
      cont.invokeOnCancellation {
        map.post {
          map.removeOnDidFinishLoadingStyleListener(style)
          map.removeOnDidFinishRenderingFrameListener(frame)
        }
      }
    }
  }

  private fun findMapView(view: View): MapView? {
    if (view is MapView) return view
    if (view is ViewGroup) for (i in 0 until view.childCount) findMapView(view.getChildAt(i))?.let { return it }
    return null
  }

  /** With no map on screen (a menu over the tour), a beat for the new world's first frames. */
  private const val SHORT_WAIT_MS = 120L
  /** The longest the old world waits for the new map; a slow phone then sees the map finish drawing. */
  internal const val HOLD_MAX_MS = 700L
  /** The wipe: long for a menu, but it's the app's one big moment and seldom seen. */
  internal const val REVEAL_MS = 650
}

/** Drawn over everything on the phone, only while a world switch plays. Eats taps meanwhile. */
@Composable
fun WorldSwitchOverlay() {
  val shot by WorldSwitch.shot.collectAsState()
  val s = shot ?: return
  val theme by AppModule.themeStore.theme.collectAsState()
  val accent = theme.spec.accent
  val root = LocalView.current.rootView
  val reveal = remember(s) { Animatable(0f) }
  LaunchedEffect(s) {
    withTimeoutOrNull(WorldSwitch.HOLD_MAX_MS) { WorldSwitch.mapDrawn(root) }
    reveal.animateTo(1f, tween(WorldSwitch.REVEAL_MS, easing = Motion.Emphasized))
    WorldSwitch.shot.value = null
  }
  Canvas(
      Modifier.fillMaxSize().pointerInput(s) {
        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
      }
  ) {
    val o = s.origin ?: center
    val far = maxOf(hypot(o.x, o.y), hypot(size.width - o.x, o.y), hypot(o.x, size.height - o.y), hypot(size.width - o.x, size.height - o.y))
    val p = reveal.value
    val r = far * p
    val hole = Path().apply { addOval(Rect(o, r.coerceAtLeast(0.01f))) }
    clipPath(hole, ClipOp.Difference) { drawImage(s.image) }
    // The edge of the new world, thinning out as it reaches the corners.
    if (p > 0f && p < 1f) drawCircle(accent.copy(alpha = (1f - p) * 0.9f), r, o, style = Stroke((4.dp.toPx() * (1f - p * 0.6f))))
  }
}
