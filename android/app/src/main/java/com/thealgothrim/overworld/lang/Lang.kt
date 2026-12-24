package com.thealgothrim.overworld.lang

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** Settings > Display > Language. [tag] null follows the phone. Each language is named in itself. */
enum class AppLanguage(private val own: String, val tag: String?) {
  AUTO("Auto", null),
  ENGLISH("English", "en"),
  GERMAN("Deutsch", "de"),
  ITALIAN("Italiano", "it");

  val label: String
    get() = if (this == AUTO) tr(own) else own
}

/**
 * The app's language. The English sentence is the key ([tr]), and assets/lang/<tag>.json holds the
 * others, so English reads straight from the code and a sentence without a translation shows in
 * English rather than breaking. LangTest checks that every key in the code has both.
 *
 * [tag] is Compose state: a screen that calls [tr] redraws by itself when the language changes.
 */
object Lang {
  val TAGS = listOf("de", "it")

  /** "en", "de" or "it". */
  var tag: String by mutableStateOf("en")
    private set

  private val _tags = MutableStateFlow("en")
  /** [tag] for the car screens, which are redrawn by hand. */
  val tags: StateFlow<String> = _tags.asStateFlow()

  private var load: (String) -> String? = { null }
  private val tables = ConcurrentHashMap<String, Map<String, String>>()

  /** For numbers and dates. In English the phone's own habits stay, as they always did. */
  val locale: Locale
    get() =
        when (tag) {
          "de" -> Locale.getDefault().takeIf { it.language == "de" } ?: Locale.GERMANY
          "it" -> Locale.getDefault().takeIf { it.language == "it" } ?: Locale.ITALY
          else -> Locale.getDefault().takeIf { it.language !in TAGS } ?: Locale.ENGLISH
        }

  /** "de-DE" or "it-IT", for the voice, Valhalla and TomTom. */
  val region: String
    get() = when (tag) { "de" -> "de-DE"; "it" -> "it-IT"; else -> "en-US" }

  /** Photon answers in English, German and French only; "default" is each place's own local name. */
  val photon: String
    get() = if (tag == "it") "default" else tag

  /** For the names of months and days: English stays English on any phone. */
  val wordsLocale: Locale
    get() = if (tag == "en") Locale.ENGLISH else locale

  /** "9:10 am" in English, "09:10" in German and Italian. */
  fun clock(at: TemporalAccessor): String =
      if (tag == "en") DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).format(at).lowercase() else DateTimeFormatter.ofPattern("HH:mm", locale).format(at)

  /** "7 Nov", "7. Nov." in German. */
  fun day(at: TemporalAccessor): String = DateTimeFormatter.ofPattern(if (tag == "de") "d. MMM" else "d MMM", wordsLocale).format(at)

  /** "Sat 7 Nov", "Sa., 7. Nov." in German. */
  fun weekday(at: TemporalAccessor): String =
      DateTimeFormatter.ofPattern(if (tag == "de") "EEE, d. MMM" else "EEE d MMM", wordsLocale).format(at).replaceFirstChar { it.uppercase() }

  fun init(context: Context, choice: AppLanguage) {
    val app = context.applicationContext
    init(choice) { t -> runCatching { app.assets.open("lang/$t.json").bufferedReader().use { it.readText() } }.getOrNull() }
  }

  fun init(choice: AppLanguage, load: (String) -> String?) {
    this.load = load
    tables.clear()
    use(choice)
  }

  /** Turns the app to [choice]; AUTO takes the phone's language when Overworld speaks it, else English. */
  fun use(choice: AppLanguage) {
    tag = choice.tag ?: Locale.getDefault().language.takeIf { it in TAGS } ?: "en"
    _tags.value = tag
  }

  internal fun find(en: String): String =
      if (tag == "en") en else tables.getOrPut(tag) { read(load(tag)) }[en] ?: en

  internal fun read(json: String?): Map<String, String> {
    val o = JSONObject(json ?: return emptyMap())
    return o.keys().asSequence().associateWith { o.getString(it) }
  }
}

private val SLOT = Regex("""\{(\d)\}""")

/** [en] in the app's language, with {0}, {1}... filled from [args]. */
fun tr(en: String, vararg args: Any?): String {
  val text = Lang.find(en)
  return if (args.isEmpty()) text else SLOT.replace(text) { m -> args.getOrNull(m.groupValues[1].toInt())?.toString() ?: "" }
}

/** [one] when [n] is 1, else [many]; {0} is [n]. */
fun trn(n: Int, one: String, many: String, vararg more: Any?): String = tr(if (n == 1) one else many, n, *more)

/**
 * Names Overworld gives a place itself. They're kept in English in saved data (and compared there),
 * and turned into the app's language only where they're shown.
 */
private val OWN_NAMES =
    setOf("Home", "Work", "Destination", "Dropped pin", "Pinned point", "Shared place", "Your parked car", "Unnamed place", "A trip away",
        "Favourites", "Want to go", "Travel plans", "Starred places")

/** A place's or list's name as shown: Overworld's own names translated, everyone else's untouched. */
fun shownName(name: String): String = if (name in OWN_NAMES) tr(name) else name
