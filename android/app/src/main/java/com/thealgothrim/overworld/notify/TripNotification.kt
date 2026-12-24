package com.thealgothrim.overworld.notify

import android.app.Notification
import android.content.Context
import android.widget.RemoteViews
import androidx.annotation.ColorInt
import androidx.annotation.LayoutRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import com.stadiamaps.ferrostar.core.service.ForegroundNotificationBuilder
import com.stadiamaps.ferrostar.ui.shared.icons.ManeuverIcon
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.R
import com.thealgothrim.overworld.lang.tr
import com.thealgothrim.overworld.ui.arrivalClock
import com.thealgothrim.overworld.ui.formatDistance
import com.thealgothrim.overworld.ui.formatDuration
import com.thealgothrim.overworld.ui.skin.spec
import uniffi.ferrostar.TripState

/**
 * The notification that stays while a trip runs, in the phone world's accent and the app's own
 * language and units. Ferrostar's was dark green in every world, and its words followed the phone's
 * language, not the app's. It is rebuilt on every step of the trip, so a new world shows at once.
 */
class TripNotification(context: Context) : ForegroundNotificationBuilder(context) {

  override fun build(tripState: TripState?): Notification {
    val spec = AppModule.themeStore.theme.value.spec
    val ground = spec.accent.toArgb()
    val ink = spec.onAccent.toArgb()
    val builder =
        NotificationCompat.Builder(context, channelId ?: error("the notification channel isn't set yet"))
            .setSmallIcon(R.drawable.ic_navigation)
            .setColorized(true)
            .setColor(ground)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openPendingIntent)
    when (tripState) {
      is TripState.Navigating -> {
        builder.setCustomContentView(card(R.layout.trip_notification, tripState, ground, ink))
        builder.setCustomBigContentView(
            card(R.layout.trip_notification_big, tripState, ground, ink).apply {
              setInt(R.id.trip_big, "setBackgroundColor", ground)
              setTextViewText(R.id.trip_end, tr("End trip"))
              setTextColor(R.id.trip_end, ink)
              setOnClickPendingIntent(R.id.trip_end, stopPendingIntent)
            }
        )
      }
      is TripState.Complete -> builder.setContentTitle(tr("Arrived")).setContentText(tr("You have arrived at your destination."))
      else -> builder.setContentTitle(tr("Finding route"))
    }
    return builder.build()
  }

  private fun card(@LayoutRes layout: Int, trip: TripState.Navigating, @ColorInt ground: Int, @ColorInt ink: Int): RemoteViews {
    val progress = trip.progress
    val turn = trip.visualInstruction?.primaryContent
    return RemoteViews(context.packageName, layout).apply {
      setInt(R.id.trip_card, "setBackgroundColor", ground)
      setTextViewText(
          R.id.trip_left,
          listOf(arrivalClock(progress.durationRemaining), formatDuration(progress.durationRemaining), formatDistance(progress.distanceRemaining)).joinToString("  ·  "),
      )
      setTextColor(R.id.trip_left, ink)
      setTextViewText(R.id.trip_instruction, turn?.text.orEmpty())
      setTextColor(R.id.trip_instruction, ink)
      val type = turn?.maneuverType
      val icon = if (type == null) null else turn.maneuverModifier?.let { ManeuverIcon(context, type, it).resourceId }
      setImageViewResource(R.id.trip_turn, icon ?: R.drawable.ic_navigation)
      setInt(R.id.trip_turn, "setColorFilter", ink)
    }
  }
}
