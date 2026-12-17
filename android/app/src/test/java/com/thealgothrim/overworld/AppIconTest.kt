package com.thealgothrim.overworld

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppIconTest {
  @Test
  fun worldIconsUnlockWithTheirWorldsKilometres() {
    val km = mapOf("gta5" to 60.0, "rdr2" to 300.0)
    assertTrue(AppIcon.GTA5_1.unlocked(km))
    assertFalse(AppIcon.GTA5_2.unlocked(km))
    assertTrue(AppIcon.RDR2_2.unlocked(km))
    assertFalse(AppIcon.GTA6_1.unlocked(km))
    // Originals and bonus icons are free.
    listOf(AppIcon.GTA6, AppIcon.GTA6_MACCA, AppIcon.GTA5_CHOP, AppIcon.RDR2_GANG, AppIcon.OVERWORLD).forEach { assertTrue(it.unlocked(emptyMap())) }
  }

  @Test
  fun theOverworldSetCountsAllWorldsTogether() {
    val km = mapOf("gta5" to 60.0, "rdr2" to 300.0, "algo" to 150.0)
    assertEquals(510.0, AppIcon.OVERWORLD_2.driven(km), 1e-9)
    assertTrue(AppIcon.OVERWORLD_2.unlocked(km))
    assertFalse(AppIcon.OVERWORLD_3.unlocked(km))
  }

  @Test
  fun everyWorldHasThreeTiersAndAnOriginal() {
    AppIcon.ROWS.forEach { w ->
      val row = AppIcon.entries.filter { it.world == w }
      assertEquals(listOf(1, 2, 3), row.filter { it.tier > 0 }.map { it.tier })
      assertEquals(AppIcon.original(w), row.first())
      assertTrue(row.size <= 5)
    }
  }

  @Test
  fun followingTheWorldShowsItsPickElseItsOriginal() {
    val c = IconChoice(followsWorld = true, manual = AppIcon.GTA5, picks = mapOf("rdr2" to AppIcon.RDR2_3))
    assertEquals(AppIcon.RDR2_3, c.forWorld("rdr2"))
    assertEquals(AppIcon.GTA6, c.forWorld("gta6"))
    assertEquals(AppIcon.OVERWORLD_1, c.copy(followsWorld = false, manual = AppIcon.OVERWORLD_1).forWorld("rdr2"))
  }
}
