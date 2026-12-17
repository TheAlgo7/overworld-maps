package com.thealgothrim.overworld

import com.thealgothrim.overworld.prefs.ReviewAsk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconUnlockExtrasTest {
  @Test
  fun productsAreTheDrivenIconsAndOneForAll() {
    assertNull(IconProducts.of(AppIcon.GTA5))
    assertNull(IconProducts.of(AppIcon.GTA6_MACCA))
    assertEquals("icon_rdr2_3", IconProducts.of(AppIcon.RDR2_3))
    assertEquals(AppIcon.entries.count { it.tier > 0 } + 1, IconProducts.ids.size)
    assertEquals(setOf("gta5_2"), IconProducts.icons(setOf("icon_gta5_2", "something_else")))
    assertEquals(AppIcon.entries.count { it.tier > 0 }, IconProducts.icons(setOf(IconProducts.ALL)).size)
  }

  @Test
  fun ownedUnlocksWithoutDriving() {
    assertFalse(AppIcon.ALGO_3.unlocked(emptyMap()))
    assertTrue(AppIcon.ALGO_3.unlocked(emptyMap(), setOf("algo_3")))
    assertFalse(AppIcon.ALGO_2.unlocked(emptyMap(), setOf("algo_3")))
    assertEquals(IconProducts.icons(setOf(IconProducts.ALL)), IconCodes.icons(setOf(IconCodes.EVERY)))
  }

  @Test
  fun codesReadTheWayPeopleTypeThem() {
    assertEquals("ABCD1234WXYZ", IconCodes.normalize("abcd-1234 wxyz"))
    // Crockford: O reads as 0, I and L as 1.
    assertEquals("0111", IconCodes.normalize("o-i-l-1"))
    assertTrue(IconCodes.looksLikeOurs("abcd-efgh-jkmn"))
    assertFalse(IconCodes.looksLikeOurs("ABCDEFGHJKMNPQRSTVWX"))
  }

  @Test
  fun hashMatchesTheToolThatMakesCodes() {
    // tools/make_icon_code.py --hash TEST-CODE-0000 (a test code, in no list)
    assertEquals("410054133c36dd546780323ed5cd8b607dd56981ee88ac33ebba378c88ffa549", IconCodes.digest(IconCodes.normalize("TEST-CODE-0000")))
    assertTrue(IconCodes.CODES.none { it.hash == IconCodes.digest(IconCodes.normalize("TEST-CODE-0000")) })
  }

  @Test
  fun rateCardComesLaterThanPlaysSheetAndStops() {
    val day = 24L * 60 * 60 * 1000
    val now = 100 * day
    fun due(trips: Int, asks: Int = 1, cards: Int = 0, rated: Boolean = false, last: Long = now - 30 * day) =
        ReviewAsk.cardDue(trips, asks, cards, rated, last, carConnected = false, onTrip = false, now = now)
    assertFalse(due(40, asks = 0))
    assertFalse(due(ReviewAsk.TRIPS + ReviewAsk.CARD_TRIPS - 1))
    assertTrue(due(ReviewAsk.TRIPS + ReviewAsk.CARD_TRIPS))
    assertFalse(due(40, last = now - 2 * day))
    assertFalse(due(100, rated = true))
    assertFalse(due(100, cards = ReviewAsk.CARDS))
  }

  @Test
  fun birthdayGiftOnlyInItsWeek() {
    val gift = com.thealgothrim.overworld.ui.algo.AlgoGift
    fun d(m: Int, day: Int) = java.time.LocalDate.of(2026, m, day)
    assertTrue(gift.due(false, "gta5", false, false, d(11, 30)))
    assertTrue(gift.due(false, "gta5", false, false, d(12, 7)))
    assertFalse(gift.due(false, "gta5", false, false, d(12, 8)))
    assertFalse(gift.due(false, "gta5", false, false, d(12, 18)))
    assertFalse(gift.due(false, "gta5", false, false, d(11, 29)))
  }
}
