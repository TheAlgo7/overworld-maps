package com.thealgothrim.overworld.car

import android.graphics.Rect
import android.util.Log
import androidx.car.app.AppManager
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.rallista.car.app.compose.ComposableScreen
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.map.RoadsGuard
import com.thealgothrim.overworld.ui.CarPanels
import com.thealgothrim.overworld.ui.CarTapTargets

/**
 * car-app-compose draws the map but drops taps on it. This passes everything to its surface
 * callback and hands taps (surface pixels) to [onTap], so buttons drawn on the map can be pressed.
 * It re-installs itself each time the screen starts, right after car-app-compose installs its own.
 */
fun ComposableScreen.passTapsTo(onTap: (x: Float, y: Float, shift: Float) -> Unit) {
  val inner =
      ComposableScreen::class.java.getDeclaredField("surfaceCallback").let {
        it.isAccessible = true
        it.get(this) as SurfaceCallback
      }
  val wrapper =
      object : SurfaceCallback {
        var width = 0
        var visible: Rect? = null
        var stable: Rect? = null

        // car-app-compose builds a virtual display on the surface. Android throws for one with no
        // size or density, and a throw here closes the app in the car: skip such a surface (the map
        // stays blank until the head unit sends a usable one) rather than crash.
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
          val c = surfaceContainer
          if (c.surface == null || c.width <= 0 || c.height <= 0 || c.dpi <= 0) {
            Log.w(TAG, "Skipping unusable car surface ${c.width}x${c.height} @${c.dpi}dpi")
            return
          }
          width = c.width
          com.thealgothrim.overworld.report.ProblemReport.carScreen = "${c.width}x${c.height} at ${c.dpi} dpi"
          try {
            inner.onSurfaceAvailable(c)
            // The map opened without its roads: the same as covering it and coming back.
            RoadsGuard.carAgain = Runnable {
              onSurfaceDestroyed(c)
              onSurfaceAvailable(c)
            }
          } catch (e: RuntimeException) {
            Log.w(TAG, "Could not draw on the car surface", e)
          }
        }

        // The same care on the way out: a surface that was skipped or failed above was never set
        // up, and a throw while taking it down would close the app in the car just the same.
        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
          RoadsGuard.carAgain = null
          try {
            inner.onSurfaceDestroyed(surfaceContainer)
          } catch (e: RuntimeException) {
            Log.w(TAG, "Could not release the car surface", e)
          }
        }

        override fun onVisibleAreaChanged(visibleArea: Rect) {
          visible = visibleArea
          noteHostButtons()
          inner.onVisibleAreaChanged(visibleArea)
        }

        override fun onStableAreaChanged(stableArea: Rect) {
          stable = stableArea
          noteHostButtons()
          inner.onStableAreaChanged(stableArea)
        }

        // Android Auto shrinks the visible area to the stable one while its buttons are up (at the
        // touch, before the tap itself arrives) and gives the room back when they go, 10 s later.
        // That shrink is the touch itself, about half a second before Android Auto hands over the
        // tap (it waits out a double-tap): our buttons come up with it, not after.
        fun noteHostButtons() {
          val v = visible ?: return
          val s = stable ?: return
          val up = !(v.contains(s) && v != s)
          if (up && CarTapTargets.hostButtonsUp.value == false) CarTapTargets.touchedAt.longValue = System.currentTimeMillis()
          CarTapTargets.hostButtonsUp.value = up
        }
        // A drag or pinch counts as a touch: the map buttons come up for it too. Noted a few times a
        // second, not on every event: each note restarts the buttons' timers and redraws them.
        fun touched(now: Long) {
          if (now - CarTapTargets.touchedAt.longValue > TOUCH_NOTE_MS) CarTapTargets.touchedAt.longValue = now
        }
        // With Overworld's own Settings, Saved or Nearby panel open, a drag scrolls the panel and the
        // map under it stays put. Android Auto doesn't say where a drag is, only how far, so while
        // a panel is up every drag is the panel's (pinches still zoom the map).
        private val panelUp: Boolean
          get() = CarPanels.open != null && AppModule.themeStore.carThemedLists.value

        override fun onScroll(distanceX: Float, distanceY: Float) {
          touched(System.currentTimeMillis())
          if (panelUp) return CarPanels.scrollBy(distanceY)
          CarMapGestures.active?.scroll(distanceX, distanceY) ?: inner.onScroll(distanceX, distanceY)
        }
        override fun onFling(velocityX: Float, velocityY: Float) {
          if (panelUp) return CarPanels.fling(velocityY)
          CarMapGestures.active?.fling(velocityX, velocityY) ?: inner.onFling(velocityX, velocityY)
        }
        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
          // A pinch: the driver's own zoom, held like the + / - buttons' (see AutoZoomEffect).
          val now = System.currentTimeMillis()
          if (now - CarTapTargets.zoomedAt.longValue > TOUCH_NOTE_MS) CarTapTargets.zoomedAt.longValue = now
          touched(now)
          val x = if (focusX >= 0f) focusX + windowShift(width, visible) else focusX
          CarMapGestures.active?.scale(x, focusY, scaleFactor) ?: inner.onScale(x, focusY, scaleFactor)
        }

        override fun onClick(x: Float, y: Float) = onTap(x, y, windowShift(width, visible))
      }
  lifecycle.addObserver(
      object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
          carContext.getCarService(AppManager::class.java).setSurfaceCallback(wrapper)
        }
      }
  )
}

/**
 * How far right of the surface's edge Android Auto's map window starts. In split screen the app
 * still draws on a full-width surface, with the media card laid over one side, but taps arrive
 * measured from the map's own window: with the map on the right, as in right-hand-drive cars,
 * every tap landed about 630 px left of the button under the finger. The window is the visible
 * area with an even margin on both sides, so a wider gap on the left is the window's offset. Full
 * screen, and a map on the left, give no shift.
 */
internal fun windowShift(width: Int, visible: Rect?): Float {
  if (visible == null || width <= 0) return 0f
  val gap = visible.left - (width - visible.right)
  return if (gap > 0) gap.toFloat() else 0f
}

private const val TAG = "CarSurface"
private const val TOUCH_NOTE_MS = 250L
