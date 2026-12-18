package com.thealgothrim.overworld.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.compose.ui.graphics.toArgb
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.theme.THEMES
import com.thealgothrim.overworld.ui.skin.spec
import java.lang.ref.WeakReference
import org.maplibre.android.maps.MapView

/**
 * Changing worlds on the phone, as a zoom: the picked world's picture grows out of its card until it
 * fills the screen, the old screen dimming behind it, then the live map takes over. iOS 18's fluid
 * zoom transition, a thumbnail growing into what it shows, was his reference (18 Dec). Picked with no
 * card on screen (the Algothrim gift), it grows from the finger. The car screen switches as before.
 *
 * It is drawn on its own thread into a SurfaceView over the window. Switching worlds rebuilds the
 * whole screen in one main-thread turn (every text in a new font, the map's layers), which froze a
 * Compose wipe for most of a second before it could start and made it stutter after: "it still feels
 * jittery laggy delayed not instant" (Gaurav, 18 Dec). Here the zoom moves from the tap whatever the
 * main thread is doing.
 */
object WorldSwitch {
  private var window: WeakReference<Window>? = null
  @Volatile private var touchX = Float.NaN
  @Volatile private var touchY = Float.NaN
  private val cards = HashMap<String, Pair<RectF, Float>>()
  private var running: Zoom? = null

  fun attach(activity: Activity) {
    window = WeakReference(activity.window)
  }

  /** Where the last finger went down, in window pixels. */
  fun touched(x: Float, y: Float) {
    touchX = x
    touchY = y
  }

  /** Where world [id]'s picture is on screen (window pixels) and its corner radius. */
  fun card(id: String, bounds: androidx.compose.ui.geometry.Rect, corner: Float) {
    cards[id] = RectF(bounds.left, bounds.top, bounds.right, bounds.bottom) to corner
  }

  /** The phone's world, switched with the zoom; at once when there's no screen to picture. */
  fun select(id: String) {
    val store = AppModule.themeStore
    val w = window?.get()
    val decor = w?.peekDecorView() as? ViewGroup
    val next = THEMES.firstOrNull { it.id == id }
    if (w == null || decor == null || next == null || decor.width <= 0 || decor.height <= 0 || store.theme.value.id == id || running != null) {
      store.select(id)
      return
    }
    // The old world as it stands, map included (Compose can't record the map), so the surface
    // starts as an exact copy of the screen and nothing jumps when it goes on top.
    val shot = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
    val x = touchX.takeUnless { it.isNaN() } ?: (decor.width / 2f)
    val y = touchY.takeUnless { it.isNaN() } ?: (decor.height / 2f)
    // The card only if the finger was on it: a closed sheet leaves its last place behind.
    val (from, corner) =
        cards[id]?.takeIf { (r, _) -> r.width() > 1f && r.contains(x, y) }?.let { (r, c) -> RectF(r) to c }
            ?: (RectF(x - 1f, y - 1f, x + 1f, y + 1f) to 0f)
    val zoom =
        Zoom(decor, shot, from, corner, AppModule.viewModel.landNow(next).toArgb(), next.spec.accent.toArgb()) {
          running = null
        }
    running = zoom
    val asked =
        runCatching {
              PixelCopy.request(
                  w,
                  shot,
                  { result -> if (result == PixelCopy.SUCCESS) zoom.cover { store.select(id) } else zoom.cancel { store.select(id) } },
                  Handler(Looper.getMainLooper()),
              )
            }
            .isSuccess
    if (!asked) zoom.cancel { store.select(id) }
  }

  private fun findMapView(view: View): MapView? {
    if (view is MapView) return view
    if (view is ViewGroup) for (i in 0 until view.childCount) findMapView(view.getChildAt(i))?.let { return it }
    return null
  }

  /** The picture growing from its card to the whole screen. */
  internal const val ZOOM_MS = 480L
  /** The zoom handing over to the live map; starts once the map has a style, not before [HANDOVER_AT]. */
  internal const val FADE_MS = 200L
  /** How far through the zoom the live map may start to show: the picture has to have grown first. */
  internal const val HANDOVER_AT = 0.7f
  /**
   * The longest the zoom waits for the new style after the new screen first draws: tiles and style
   * can lag on a slow network, and response beats a finished map.
   */
  internal const val STYLE_WAIT_MS = 400L
  /**
   * Past this the zoom ends whatever happens, so a stuck switch never holds the screen. Only for a
   * stuck one: handing over before the new screen has drawn shows the old world again (3 s did, on a
   * loaded emulator).
   */
  private const val GIVE_UP_MS = 8000L

  /**
   * One switch. Main thread: [cover] puts the surface over the window and, once it holds the old
   * screen, switches the world under it and marks when the new screen has drawn with its map styled.
   * The drawing thread runs the zoom from then until it has handed over, then the surface goes.
   */
  private class Zoom(
      private val decor: ViewGroup,
      private val shot: Bitmap,
      private val from: RectF,
      private val fromCorner: Float,
      private val land: Int,
      private val accent: Int,
      private val done: () -> Unit,
  ) : SurfaceHolder.Callback, Choreographer.FrameCallback {
    private val main = Handler(Looper.getMainLooper())
    private val view = SurfaceView(decor.context)
    private val thread = HandlerThread("world-switch")
    private lateinit var drawer: Handler
    private var switchWorld: (() -> Unit)? = null
    private val screen = RectF(0f, 0f, decor.width.toFloat(), decor.height.toFloat())
    private val stroke = 3f * decor.resources.displayMetrics.density
    /** The picture as the card showed it, cut from the old screen. */
    private val art = Rect(from.left.toInt(), from.top.toInt(), from.right.toInt(), from.bottom.toInt())
    private val hasArt = from.width() > 4f

    @Volatile private var readyAt = 0L
    @Volatile private var stopped = false
    // The drawing thread's own.
    private var startAt = 0L
    private val box = RectF()
    private val artBox = RectF()
    private val clip = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /** Shows the surface over the window; once it holds the old screen, switches the world under it. */
    fun cover(switch: () -> Unit) {
      switchWorld = switch
      view.setZOrderOnTop(true)
      view.holder.setFormat(PixelFormat.TRANSLUCENT)
      view.holder.addCallback(this)
      // Taps wait for the new world: one landing mid-zoom hit buttons the eye couldn't see yet.
      view.setOnTouchListener { _, _ -> true }
      decor.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
      // If the surface never comes (window going away), the world still changes.
      main.postDelayed({ switchWorld?.let { cancel(it) } }, 500)
    }

    fun cancel(switch: () -> Unit) {
      switchWorld = null
      switch()
      finish()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
      if (thread.isAlive || stopped) return
      // The screen's top rate while the zoom plays: left alone, his S24 ran it at 60 of its 120 Hz
      // (18 Dec). It drops back once the surface goes.
      if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
        val top = decor.display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: 120f
        runCatching { holder.surface.setFrameRate(top, android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
      }
      thread.start()
      drawer = Handler(thread.looper)
      drawer.post {
        if (!draw(0f, 1f)) return@post
        main.post { switchAndWatch() }
        startAt = SystemClock.uptimeMillis()
        Choreographer.getInstance().postFrameCallback(this)
      }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
      // Drawing into a surface after this returns crashes, so the thread is stopped and waited for.
      stopped = true
      if (thread.isAlive) {
        thread.quitSafely()
        thread.join(200)
      }
    }

    /** Main thread, with the old screen on the surface: switch, then mark when the new one is in. */
    private fun switchAndWatch() {
      val switch = switchWorld ?: return
      switchWorld = null
      // Listening before the switch: the style can finish inside the same long turn.
      var styled = false
      val map = findMapView(decor)
      val listener = MapView.OnDidFinishLoadingStyleListener { styled = true }
      map?.addOnDidFinishLoadingStyleListener(listener)
      switch()
      // The switch's frame is the long one; the frame after it means the new screen is drawn.
      Choreographer.getInstance().postFrameCallback {
        Choreographer.getInstance().postFrameCallback {
          val drawnAt = SystemClock.uptimeMillis()
          fun check() {
            if (styled || map == null || SystemClock.uptimeMillis() - drawnAt >= STYLE_WAIT_MS) {
              map?.removeOnDidFinishLoadingStyleListener(listener)
              readyAt = SystemClock.uptimeMillis()
            } else main.postDelayed(::check, 16)
          }
          check()
        }
      }
    }

    override fun doFrame(frameTimeNanos: Long) {
      if (stopped) return
      val now = SystemClock.uptimeMillis()
      val t = ((now - startAt).toFloat() / ZOOM_MS).coerceIn(0f, 1f)
      if (readyAt == 0L && now - startAt > GIVE_UP_MS) readyAt = now
      val handover = if (readyAt == 0L) 0L else maxOf(readyAt, startAt + (HANDOVER_AT * ZOOM_MS).toLong())
      val shown = if (handover == 0L || now < handover) 1f else (1f - (now - handover).toFloat() / FADE_MS).coerceIn(0f, 1f)
      if (shown <= 0f) {
        draw(1f, 0f)
        main.post { finish() }
        return
      }
      if (!draw(Motion.Emphasized.transform(t), shown)) return
      Choreographer.getInstance().postFrameCallback(this)
    }

    /** One frame: the card grown [p] of the way to the whole screen, the lot at [shown] opacity. */
    private fun draw(p: Float, shown: Float): Boolean {
      if (stopped) return false
      val holder = view.holder
      val c: Canvas = runCatching { holder.surface.lockHardwareCanvas() }.getOrNull() ?: return false
      try {
        c.drawColor(0, PorterDuff.Mode.CLEAR)
        if (shown > 0f) {
          val layer = if (shown < 1f) c.saveLayerAlpha(null, (shown * 255).toInt()) else -1
          frame(c, p)
          if (layer >= 0) c.restoreToCount(layer)
        }
      } finally {
        holder.surface.unlockCanvasAndPost(c)
      }
      return true
    }

    private fun frame(c: Canvas, p: Float) {
      // The old screen, stepping back as the new world comes forward.
      paint.alpha = 255
      if (p < 1f) {
        c.drawBitmap(shot, 0f, 0f, paint)
        c.drawColor(((0.45f * p) * 255).toInt() shl 24)
      }
      box.set(lerp(from.left, screen.left, p), lerp(from.top, screen.top, p), lerp(from.right, screen.right, p), lerp(from.bottom, screen.bottom, p))
      val corner = lerp(fromCorner, 0f, p)
      clip.rewind()
      clip.addRoundRect(box, corner, corner, Path.Direction.CW)
      c.save()
      c.clipPath(clip)
      // The new world's ground under its picture: what the map shows before its tiles, so the
      // live map takes over from it without a jump.
      c.drawColor(land)
      if (hasArt) {
        // The card's picture kept to its shape, cropped to the box, fading as it grows past
        // sharp (a card is a ninth of the screen's height; stretched further it turns to mush).
        val a = 1f - smooth(0.35f, 0.85f, p)
        if (a > 0f) {
          val scale = maxOf(box.width() / art.width(), box.height() / art.height())
          val w = art.width() * scale
          val h = art.height() * scale
          artBox.set(box.centerX() - w / 2f, box.centerY() - h / 2f, box.centerX() + w / 2f, box.centerY() + h / 2f)
          paint.alpha = (a * 255).toInt()
          c.drawBitmap(shot, art, artBox, paint)
          paint.alpha = 255
        }
      }
      c.restore()
      // The picked world's colour round the growing picture, gone by the time it fills the screen.
      if (p > 0f && p < 1f) {
        edge.color = accent
        edge.alpha = ((1f - p) * 255).toInt()
        edge.strokeWidth = stroke
        c.drawPath(clip, edge)
      }
    }

    /** Main thread: the surface goes, the picture is freed, the next switch may start. */
    fun finish() {
      if (view.parent != null) decor.removeView(view)
      stopped = true
      if (thread.isAlive) thread.quitSafely()
      main.removeCallbacksAndMessages(null)
      main.post { shot.recycle() }
      done()
    }
  }
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

private fun smooth(e0: Float, e1: Float, x: Float): Float {
  val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
  return t * t * (3f - 2f * t)
}
