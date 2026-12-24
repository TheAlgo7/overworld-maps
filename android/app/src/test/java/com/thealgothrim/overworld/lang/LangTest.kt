package com.thealgothrim.overworld.lang

import com.thealgothrim.overworld.routing.CueKind
import com.thealgothrim.overworld.routing.LineRoute
import com.thealgothrim.overworld.ui.count
import com.thealgothrim.overworld.ui.formatDistance
import com.thealgothrim.overworld.ui.grouped
import com.thealgothrim.overworld.ui.turnWords
import com.thealgothrim.overworld.ui.viWords
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import uniffi.ferrostar.ManeuverModifier
import uniffi.ferrostar.ManeuverType

class LangTest {
  private val phone = Locale.getDefault()
  private val load = { tag: String -> File("src/main/assets/lang/$tag.json").readText() }
  private val tables = Lang.TAGS.associateWith { Lang.read(load(it)) }

  @Before fun english() = Lang.init(AppLanguage.ENGLISH, load)

  @After
  fun back() {
    Locale.setDefault(phone)
    Lang.init(AppLanguage.ENGLISH, load)
  }

  /** Every sentence in the code that goes through tr, trn, count or a label. */
  private fun keysInCode(): Map<String, String> {
    val text = """"((?:[^"\\$]|\\.)*)""""
    val found = mutableMapOf<String, String>()
    File("src/main/java").walkTopDown().filter { it.extension == "kt" && it.name != "Lang.kt" }.forEach { f ->
      val s = f.readText()
      fun add(raw: String) { found.putIfAbsent(raw.replace("\\\"", "\"").replace("\\n", "\n"), f.name) }
      Regex("""\btr\(\s*$text""").findAll(s).forEach { add(it.groupValues[1]) }
      Regex("""\btrn\([^"]*?$text\s*,\s*$text""").findAll(s).forEach { add(it.groupValues[1]); add(it.groupValues[2]) }
      Regex("""(?<!fun )\bcount\([^"\n]*?"(\w+)"\)""").findAll(s).forEach { add("{0} ${it.groupValues[1]}"); add("{0} ${it.groupValues[1]}s") }
      Regex("""enum class \w+\([^{]*?private val en: String.*?\n\}""", RegexOption.DOT_MATCHES_ALL).findAll(s).forEach { e ->
        Regex("""^  [A-Z][A-Z0-9_]*\((?:true, |false, )?$text""", RegexOption.MULTILINE).findAll(e.value).forEach { add(it.groupValues[1]) }
      }
      Regex("""RouteColour\($text""").findAll(s).forEach { add(it.groupValues[1]) }
    }
    return found
  }

  @Test
  fun everySentenceIsInGermanAndItalian() {
    val keys = keysInCode()
    assertTrue("only ${keys.size} sentences found, the scan broke", keys.size > 600)
    for ((tag, t) in tables) {
      val missing = keys.filterKeys { it !in t }
      assertTrue("$tag misses ${missing.size}:\n${missing.entries.joinToString("\n") { "${it.value}: ${it.key}" }}", missing.isEmpty())
    }
  }

  @Test
  fun wordsPutTogetherInCodeAreThere() {
    val words = mutableSetOf<String>()
    CueKind.entries.forEach { words += it.en; words += it.en.replaceFirstChar { c -> c.lowercase() } }
    for (type in ManeuverType.entries) for (mod in ManeuverModifier.entries.map { it.name } + "") {
      words += turnWords(type.name, mod)
      words += viWords(type.name, mod)
    }
    for (d in listOf(0, 45, 90, 135, 180, 225, 270, 315)) words += "Head ${listOf("north", "northeast", "east", "southeast", "south", "southwest", "west", "northwest")[d / 45]}."
    for (m in listOf(-170.0, -130.0, -90.0, -40.0, 40.0, 90.0, 130.0).map(LineRoute::modifier)) {
      words += when {
        m == "uturn" -> "Make a U-turn."
        m.startsWith("slight") -> "Bear ${m.removePrefix("slight ")}."
        m.startsWith("sharp") -> "Turn sharp ${m.removePrefix("sharp ")}."
        else -> "Turn $m."
      }
    }
    words += listOf("Take Flyover", "Avoid Flyover", "Take Underpass", "Avoid Underpass", "Petrol & CNG", "Charging", "Food", "Parking", "Toilets", "Hospitals", "Hotels")
    words += listOf("Home", "Work", "Destination", "Dropped pin", "Pinned point", "Shared place", "Your parked car", "Unnamed place", "A trip away", "Favourites", "Want to go", "Travel plans", "Starred places")
    for ((tag, t) in tables) assertEquals(tag, emptyList<String>(), words.filter { it !in t })
  }

  @Test
  fun placeholdersMatch() {
    val slot = Regex("""\{\d\}""")
    fun slots(s: String) = slot.findAll(s).map { it.value }.toSortedSet().toList()
    for ((tag, t) in tables) for ((en, own) in t) {
      assertEquals("$tag: $en", slots(en), slots(own))
      assertEquals("$tag: spaces round \"$en\"", en.startsWith(" ") to en.endsWith(" "), own.startsWith(" ") to own.endsWith(" "))
    }
  }

  @Test
  fun englishStaysAsItWas() {
    assertEquals("Stop added: Lodhi Garden", tr("Stop added: {0}", "Lodhi Garden"))
    assertEquals("1 trip", count(1, "trip"))
    assertEquals("3 trips", count(3, "trip"))
    assertEquals("10:05 pm", Lang.clock(LocalTime.of(22, 5)))
    assertEquals("7 Nov", Lang.day(LocalDate.of(2026, 11, 7)))
    assertEquals("Sat 7 Nov", Lang.weekday(LocalDate.of(2026, 11, 7)))
    // Something with braces in it isn't taken for a slot.
    assertEquals("Stop added: {1} Bar", tr("Stop added: {0}", "{1} Bar"))
  }

  @Test
  fun germanAndItalianFormats() {
    Locale.setDefault(Locale.UK)
    Lang.use(AppLanguage.GERMAN)
    assertEquals("3 Fahrten", count(3, "trip"))
    assertEquals("22:05", Lang.clock(LocalTime.of(22, 5)))
    assertEquals("2,4 km", formatDistance(2400.0))
    assertEquals("1.250", grouped(1250))
    assertEquals("Zuhause", shownName("Home"))
    assertEquals("Omas Haus", shownName("Omas Haus"))
    Lang.use(AppLanguage.ITALIAN)
    assertEquals("1 viaggio", count(1, "trip"))
    assertEquals("09:10", Lang.clock(LocalTime.of(9, 10)))
  }

  @Test
  fun autoFollowsThePhone() {
    Locale.setDefault(Locale("de", "AT"))
    Lang.use(AppLanguage.AUTO)
    assertEquals("de", Lang.tag)
    assertEquals("AT", Lang.locale.country)
    Locale.setDefault(Locale.FRANCE)
    Lang.use(AppLanguage.AUTO)
    assertEquals("en", Lang.tag)
    Locale.setDefault(Locale.GERMANY)
    Lang.use(AppLanguage.ENGLISH)
    assertEquals("en", Lang.tag)
    assertEquals("2.4 km", formatDistance(2400.0))
  }
}
