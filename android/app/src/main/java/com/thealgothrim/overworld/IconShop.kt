package com.thealgothrim.overworld

import android.app.Activity
import android.content.Context
import androidx.core.content.edit
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The icons that unlock by driving can be had now instead (his ask, 17 Dec 2026): a one-time
 * Google Play purchase per icon, priced by tier, or one for all of them. Play Billing because an
 * icon is something digital in the app; the website's Support page stays a plain contribution that
 * unlocks nothing (see prefs/SupportAsk).
 *
 * Products (set up in Play Console, non-consumable): `icon_<id>` for each tier 1 to 3 icon, tier 1
 * at ₹29, tier 2 ₹49, tier 3 ₹99, and [ALL] at ₹299. Play promo codes for any of them are the
 * giveaway codes: redeemed in the Play Store (or through Settings' code box, which hands them on),
 * they arrive here as purchases the next time the app is opened.
 */
object IconProducts {
  const val ALL = "icons_all"

  /** The product that unlocks [icon] now, or null for a free icon. */
  fun of(icon: AppIcon): String? = if (icon.tier == 0) null else "icon_${icon.id}"

  val ids: List<String> = AppIcon.entries.mapNotNull { of(it) } + ALL

  /** The icon ids owned products unlock. */
  fun icons(products: Set<String>): Set<String> =
      if (ALL in products) AppIcon.entries.filter { it.tier > 0 }.map { it.id }.toSet()
      else AppIcon.entries.filter { of(it) in products }.map { it.id }.toSet()
}

/**
 * Play Billing for [IconProducts]: prices to show, purchases to make, and what is owned. Owned
 * products are cached on the phone, so they stay unlocked with no connection; each check with Play
 * (app start and every return to it) replaces the cache, so a refund takes the icon back.
 * Purchases are acknowledged here, as Play refunds any left unacknowledged for three days.
 */
class IconShop(context: Context) : PurchasesUpdatedListener {
  private val prefs = context.applicationContext.getSharedPreferences("overworld-icons", Context.MODE_PRIVATE)

  private val _owned = MutableStateFlow(prefs.getStringSet(KEY_OWNED, emptySet())!!.toSet())
  /** Product ids bought (or redeemed with a promo code). */
  val owned: StateFlow<Set<String>> = _owned.asStateFlow()

  private val _prices = MutableStateFlow<Map<String, String>>(emptyMap())
  /** Play's price for each product, in the buyer's currency. Empty until Play answers, and on a build not from Play. */
  val prices: StateFlow<Map<String, String>> = _prices.asStateFlow()

  /** The Play copy, which alone can sell: a GitHub or adb install is told to get it from Play. */
  val fromPlay: Boolean = context.installedFromPlay()

  private val details = mutableMapOf<String, ProductDetails>()

  private val client =
      BillingClient.newBuilder(context.applicationContext)
          .setListener(this)
          .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
          .enableAutoServiceReconnection()
          .build()

  /** Checks with Play: prices once, owned products every time. Called as the app comes into view. */
  fun refresh() {
    if (client.isReady) {
      if (details.isEmpty()) loadProducts()
      loadPurchases()
      return
    }
    client.startConnection(
        object : BillingClientStateListener {
          override fun onBillingSetupFinished(result: BillingResult) {
            if (result.responseCode != BillingClient.BillingResponseCode.OK) return
            loadProducts()
            loadPurchases()
          }

          override fun onBillingServiceDisconnected() {}
        }
    )
  }

  /** A debug build's sample prices, to see the unlock panel off Play (DebugDriveReceiver --ez prices true). */
  fun showSamplePrices() {
    _prices.value = IconProducts.ids.associateWith { id ->
      if (id == IconProducts.ALL) "₹299" else when (AppIcon.entries.first { IconProducts.of(it) == id }.tier) { 1 -> "₹29"; 2 -> "₹49"; else -> "₹99" }
    }
  }

  /** Opens Play's purchase sheet for [product]. False when Play can't sell it here (no price came back). */
  fun buy(activity: Activity, product: String): Boolean {
    val d = details[product] ?: return false
    val offer = d.oneTimePurchaseOfferDetails ?: return false
    val params =
        BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(
                listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).apply { offer.offerToken?.let { setOfferToken(it) } }.build())
            )
            .build()
    return client.launchBillingFlow(activity, params).responseCode == BillingClient.BillingResponseCode.OK
  }

  override fun onPurchasesUpdated(result: BillingResult, purchases: MutableList<Purchase>?) {
    if (result.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) take(purchases, everything = false)
  }

  private fun loadProducts() {
    val params =
        QueryProductDetailsParams.newBuilder()
            .setProductList(
                IconProducts.ids.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(BillingClient.ProductType.INAPP).build() }
            )
            .build()
    client.queryProductDetailsAsync(params) { result, found ->
      if (result.responseCode != BillingClient.BillingResponseCode.OK) return@queryProductDetailsAsync
      found.productDetailsList.forEach { details[it.productId] = it }
      _prices.value = details.mapNotNull { (id, d) -> d.oneTimePurchaseOfferDetails?.formattedPrice?.let { id to it } }.toMap()
    }
  }

  private fun loadPurchases() {
    client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { result, purchases ->
      if (result.responseCode == BillingClient.BillingResponseCode.OK) take(purchases, everything = true)
    }
  }

  /** [everything]: Play's full list, which replaces the cache; else new purchases, added to it. */
  private fun take(purchases: List<Purchase>, everything: Boolean) {
    val bought = purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED }
    bought.filter { !it.isAcknowledged }.forEach { p ->
      client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) {}
    }
    @Suppress("DEPRECATION") val ids = bought.flatMap { it.products }.toSet()
    val now = if (everything) ids else _owned.value + ids
    if (now == _owned.value) return
    _owned.value = now
    prefs.edit { putStringSet(KEY_OWNED, now) }
  }

  private companion object {
    const val KEY_OWNED = "owned_products"
  }
}
