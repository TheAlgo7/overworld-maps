package com.thealgothrim.overworld.theme

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Place names switch over every style the app ships. */
class PlaceNamesTest {
  private val styles = File("src/main/assets/styles").listFiles { f -> f.extension == "json" }!!.toList()

  private fun layers(style: String): List<JSONObject> = JSONObject(style).getJSONArray("layers").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

  private fun shown(l: JSONObject) = l.optJSONObject("layout")?.optString("visibility") != "none"

  @Test
  fun everyWorldNamesItsTownsAndAreasCloseIn() {
    assertTrue(styles.size >= 18)
    for (f in styles) {
      val after = layers(StyleCache.withNames(f.readText())).associateBy { it.getString("id") }
      for (id in listOf("label-place-local", "label-place-city")) {
        assertTrue("${f.name} $id", shown(after.getValue(id)))
        assertFalse("${f.name} $id stops at a zoom", after.getValue(id).has("maxzoom"))
      }
    }
  }

  @Test
  fun noCityIsNamedTwice() {
    for (f in styles) {
      val after = layers(StyleCache.withNames(f.readText()))
      val big = after.firstOrNull { it.getString("id") in setOf("label-vi-city", "label-big-city") }
      val close = after.firstOrNull { it.getString("id") == "label-place-city-close" }
      assertEquals(f.name, big == null, close == null)
      if (big == null || close == null) continue
      assertFalse(f.name, "\"city\"" in after.first { it.getString("id") == "label-place-city" }.get("filter").toString())
      assertEquals(f.name, big.getDouble("maxzoom"), close.getDouble("minzoom"), 0.0)
    }
  }

  @Test
  fun nothingElseChanges() {
    val names = setOf("label-place-local", "label-place-city", "label-place-city-close")
    fun rest(s: String) = layers(s).filter { it.getString("id") !in names }.map { it.toString() }
    for (f in styles) assertEquals(f.name, rest(f.readText()), rest(StyleCache.withNames(f.readText())))
  }
}
