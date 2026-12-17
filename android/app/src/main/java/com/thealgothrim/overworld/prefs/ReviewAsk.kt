package com.thealgothrim.overworld.prefs

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Rate Overworld on Google Play: the Play Store's own review sheet, which slides up over the app
 * and goes away again, asked for at a quiet moment once someone has really used the app.
 *
 * Play's rules shape it (developer.android.com, In-App Review): no question before it ("Do you like
 * Overworld?" is not allowed), no button of ours that opens it (Play shows it only now and then, so
 * the button would often do nothing), and Play alone decides whether it shows. So the app only
 * picks the moment, the way [SupportAsk] does: the plain phone map, no trip, no car, a few seconds
 * after it opens, and never in a session that already showed another card. Settings > About has a
 * plain link to the store page for anyone who wants it, and [cardDue] a later reminder of our own.
 */
object ReviewAsk {
  /** Finished real trips before the first ask, and between later ones. */
  const val TRIPS = 5
  const val MORE_TRIPS = 10

  /** Days since the app was first opened before the first ask, and between asks. */
  const val DAYS = 3
  const val AGAIN_DAYS = 120

  /** Asks in all: Play limits how often it shows anyway. */
  const val MAX = 3

  /** Whether to ask now, at the app's start. */
  fun due(
      finishedTrips: Int,
      firstOpened: Long,
      asks: Int,
      lastAsk: Long,
      carConnected: Boolean,
      onTrip: Boolean,
      now: Long = System.currentTimeMillis(),
  ): Boolean {
    if (carConnected || onTrip || asks >= MAX) return false
    if (finishedTrips < TRIPS + asks * MORE_TRIPS) return false
    if (now - firstOpened < DAYS * DAY_MS) return false
    return asks == 0 || now - lastAsk >= AGAIN_DAYS * DAY_MS
  }

  /**
   * Our own reminder (his ask, 17 Dec 2026: "reminder to rate our app"), a card over the plain map
   * with a Rate button to the store page, for people Play's sheet hasn't reached: Play shows its
   * sheet only now and then, and never says whether it did. It comes only after Play's sheet was
   * asked for, later in someone's use ([CARD_TRIPS] more trips each time, [CARD_DAYS] days after the
   * last ask), at most [CARDS] times, and never again once Rate is tapped here or in Settings. It
   * asks no question first and offers nothing for a rating (Play's rules on both).
   */
  const val CARD_TRIPS = 15
  const val CARD_DAYS = 10
  const val CARDS = 2

  fun cardDue(
      finishedTrips: Int,
      reviewAsks: Int,
      cards: Int,
      rated: Boolean,
      lastAsk: Long,
      carConnected: Boolean,
      onTrip: Boolean,
      now: Long = System.currentTimeMillis(),
  ): Boolean {
    if (rated || carConnected || onTrip || reviewAsks == 0 || cards >= CARDS) return false
    if (finishedTrips < TRIPS + (cards + 1) * CARD_TRIPS) return false
    return now - lastAsk >= CARD_DAYS * DAY_MS
  }

  /** Asks Play for its review sheet over [activity]. Play may show nothing; that's fine. */
  fun launch(activity: Activity) {
    val manager = ReviewManagerFactory.create(activity)
    manager.requestReviewFlow().addOnSuccessListener { info ->
      if (!activity.isFinishing) manager.launchReviewFlow(activity, info)
    }
  }

  /** Overworld's page on the Play Store (the app, or the browser without it). */
  fun openStorePage(context: Context) {
    val app = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PACKAGE")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$PACKAGE")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(app) }.onFailure { runCatching { context.startActivity(web) } }
  }

  /** The Play build's id: debug builds add ".debug", which has no store page. */
  private const val PACKAGE = "com.thealgothrim.overworld"
  private const val DAY_MS = 24L * 60 * 60 * 1000
}
