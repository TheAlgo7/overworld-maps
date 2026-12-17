package com.thealgothrim.overworld.traffic

import android.content.Context
import androidx.core.content.edit
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * How many calls this phone makes to TomTom, by kind and by day. Every copy of the app shares one
 * key and its free monthly allowance, so before the app grows the real numbers per driver have to be
 * known: this counts them on the phone (nothing is sent anywhere) and a problem report carries the
 * totals. The map's own client carries this too (AppModule.init), so its traffic tiles count.
 */
object TomTomUsage : Interceptor {
  private const val DAYS_KEPT = 31L
  @Volatile private var store: android.content.SharedPreferences? = null

  fun init(context: Context) {
    val prefs = context.getSharedPreferences("tomtom_usage", Context.MODE_PRIVATE)
    store = prefs
    // Old days go, so the file stays a month long.
    val oldest = today() - DAYS_KEPT
    val stale = prefs.all.keys.filter { (it.substringBefore('|').toLongOrNull() ?: 0L) < oldest }
    if (stale.isNotEmpty()) prefs.edit { stale.forEach(::remove) }
  }

  private fun today() = System.currentTimeMillis() / 86_400_000L

  /** The kind of TomTom call a request is, or null when it isn't TomTom's. */
  fun kind(host: String, path: String): String? =
      when {
        host != "api.tomtom.com" -> null
        path.contains("/incidentDetails") -> "incidents"
        path.startsWith("/routing/") -> "route times"
        path.contains("/searchAlongRoute/") -> "search along route"
        path.contains("/nearbySearch/") -> "nearby"
        path.startsWith("/search/") -> "search"
        path.startsWith("/traffic/map/") -> "traffic tiles"
        path.startsWith("/traffic/") -> "traffic"
        else -> "other"
      }

  /** Which of TomTom's products a kind of call uses: they ran out of credits separately (16 Dec). */
  fun family(kind: String): String =
      when (kind) {
        "search", "nearby", "search along route" -> "search"
        "route times" -> "routing"
        else -> "traffic"
      }

  /** Families TomTom refused for want of credits, until when (in memory: a new start asks again). */
  private val pausedUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()

  /**
   * Whether TomTom said it has no credits left for this family lately. From 10 Dec 2026 the shared
   * key's search, traffic tiles and incidents all answered 403 InsufficientFunds while routing still
   * worked; every search waited on a call that could only fail.
   */
  fun paused(family: String): Boolean = (pausedUntil[family] ?: 0L) > System.currentTimeMillis()

  override fun intercept(chain: Interceptor.Chain): Response {
    val request = chain.request()
    val kind = kind(request.url.host, request.url.encodedPath) ?: return chain.proceed(request)
    val family = family(kind)
    if (paused(family)) {
      // A map tile gets 204: the map draws it empty and doesn't ask again, where a 5xx is retried.
      val code = if (kind == "traffic tiles") 204 else 503
      return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("TomTom $family paused: no credits").body("".toResponseBody(null)).build()
    }
    count(kind)
    val response = chain.proceed(request)
    if (response.code == 403 && runCatching { response.peekBody(1024).string() }.getOrDefault("").contains("InsufficientFunds")) {
      // A screenful of tiles is refused at once: one note for all of them.
      val first = !paused(family)
      pausedUntil[family] = System.currentTimeMillis() + PAUSE_MS
      if (first) com.thealgothrim.overworld.DriveLog.note("TomTom: no credits left for $family, paused for ${PAUSE_MS / 3_600_000} h")
    }
    return response
  }

  private const val PAUSE_MS = 6L * 3_600_000

  @Synchronized
  private fun count(kind: String) {
    val prefs = store ?: return
    val key = "${today()}|$kind"
    prefs.edit { putInt(key, prefs.getInt(key, 0) + 1) }
  }

  /** "today: incidents 12, search 4; last 30 days: incidents 310, ..." for a problem report. */
  fun summary(): String {
    val all = store?.all.orEmpty().mapNotNull { (k, v) -> (v as? Int)?.let { Triple(k.substringBefore('|').toLongOrNull() ?: 0L, k.substringAfter('|'), it) } }
    fun line(rows: List<Triple<Long, String, Int>>) =
        rows.groupBy({ it.second }, { it.third }).mapValues { it.value.sum() }.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value}" }.ifEmpty { "none" }
    return "today: ${line(all.filter { it.first == today() })}; last 30 days: ${line(all)}"
  }
}
