package com.thealgothrim.overworld

import android.content.Context
import androidx.core.content.edit
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Secret codes that unlock icons (his ask, 17 Dec 2026): his own, which opens every icon, and any
 * he makes for a giveaway. Typed in Settings > Display > App icon. The repo is public, so the app
 * holds only each code's hash: 60 random bits through PBKDF2 at 200,000 rounds, which can't be
 * walked back or guessed. Codes are made with tools/make_icon_code.py and kept in the private file in
 * Ongoing Apps Assets, never here.
 *
 * A code here can be passed on and used again, so it suits his own phones and small giveaways; for
 * one-use giveaway codes there are Google Play's promo codes (see [IconProducts]). Unlocks from a
 * code are kept on this phone, so after clearing the app's data the code is typed again.
 */
class IconCodes(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences("overworld-icons", Context.MODE_PRIVATE)

  private val _owned = MutableStateFlow(prefs.getStringSet(KEY_OWNED, emptySet())!!.toSet())
  /** What redeemed codes unlock: icon ids, or [EVERY] for all of them. */
  val owned: StateFlow<Set<String>> = _owned.asStateFlow()

  /** Checks [input] against the codes; on a match keeps what it unlocks and returns it. Slow on purpose (about 0.2 s). */
  suspend fun redeem(input: String): Set<String>? {
    val code = normalize(input)
    if (code.length != LENGTH) return null
    val hash = withContext(Dispatchers.Default) { digest(code) }
    val reward = CODES.firstOrNull { it.hash == hash }?.unlocks ?: return null
    val now = _owned.value + reward
    _owned.value = now
    prefs.edit { putStringSet(KEY_OWNED, now) }
    return reward
  }

  /** A code's unlocked icons by id. */
  data class Code(val hash: String, private val reward: String) {
    val unlocks: Set<String> = reward.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
  }

  companion object {
    /** Unlocks every icon, including ones added after the code was made. */
    const val EVERY = "*"

    const val LENGTH = 12

    /** Icon ids [owned] unlocks. */
    fun icons(owned: Set<String>): Set<String> =
        if (EVERY in owned) AppIcon.entries.filter { it.tier > 0 }.map { it.id }.toSet() else owned

    /** Upper case, no spaces or dashes, and the letters people mix up read as digits (Crockford). */
    fun normalize(code: String): String =
        code.uppercase().filter { it.isLetterOrDigit() }.replace('O', '0').replace('I', '1').replace('L', '1')

    /**
     * Whether [input] is for us to check, not a Play promo code (those are longer): one of ours, or
     * near enough that a typo should get "didn't work" here, not a trip to the Play Store.
     */
    fun looksLikeOurs(input: String): Boolean = normalize(input).length <= 16

    fun digest(normalized: String): String {
      val spec = PBEKeySpec(normalized.toCharArray(), SALT.toByteArray(), ROUNDS, 256)
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.joinToString("") { "%02x".format(it) }
    }

    private const val SALT = "overworld-icon-codes-v1"
    private const val ROUNDS = 200_000
    private const val KEY_OWNED = "code_unlocks"

    /** Made with tools/make_icon_code.py. The codes themselves are in the private codes file. */
    val CODES =
        listOf(
            Code("446e08d5c470e80c3c9fbf6b764c60b5c81b89f90f2d555aad423be7b7cab9d4", "*"), // his own: every icon
        )
  }
}
