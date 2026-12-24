package com.thealgothrim.overworld.car

import com.thealgothrim.overworld.lang.tr
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.lifecycleScope
import com.stadiamaps.ferrostar.core.isNavigating
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.search.Nearby
import com.thealgothrim.overworld.search.Place
import com.thealgothrim.overworld.traffic.metres
import com.thealgothrim.overworld.ui.formatDistance
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.IconArt
import com.thealgothrim.overworld.ui.skin.drawGameIcon
import com.thealgothrim.overworld.ui.skin.icon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Finding a place on the car screen itself, so the phone can stay in its mount: a search (with
// Android Auto's keyboard while parked) and one-tap nearby places for emergencies. Picking a place
// shows the themed route preview on the map with Start, like a place picked on the phone.

/**
 * Shows [place]'s route preview on the car map and closes the search screens. On a trip the place
 * becomes a stop on the way instead, and the trip goes on to its destination after it.
 */
private fun Screen.preview(place: Place) {
  previewOrStop(carContext, place)
  screenManager.popToRoot()
}

/** A place picked on the car: its route preview, or on a trip a stop on the way. */
internal fun previewOrStop(carContext: CarContext, place: Place) {
  val vm = AppModule.viewModel
  if (vm.navigationUiState.value.isNavigating()) {
    vm.addStop(place) { ok ->
      CarToast.makeText(carContext, if (ok) tr("Stopping at {0} on the way", place.name) else tr("Couldn't find a route there"), CarToast.LENGTH_LONG).show()
    }
  } else {
    vm.choose(place)
    // The car drives as a car, whatever mode the phone last used.
    vm.directions(com.thealgothrim.overworld.routing.TravelMode.CAR)
  }
}

private fun Screen.placeRows(places: List<Place>, empty: String = tr("Nothing found"), icon: GameIcon = GameIcon.PIN): ItemList = placeRows(places, empty, icon) { preview(it) }

/** The places as Android Auto rows, each with the world's [icon] (a pin, a fuel pump...). */
private fun placeRows(places: List<Place>, empty: String, icon: GameIcon = GameIcon.PIN, onPick: (Place) -> Unit): ItemList {
  val here = AppModule.viewModel.currentCoordinate ?: AppModule.viewModel.startPoint
  val list = ItemList.Builder().setNoItemsMessage(empty)
  val image = carIcon(icon)
  places.take(MAX_ROWS).forEach { place ->
    // Along a trip: "On the way · 2.4 km ahead" or "+3 min", not the straight-line distance.
    val away = place.note ?: formatDistance(metres(here, place.coordinate))
    list.addItem(
        Row.Builder()
            .setTitle(place.name)
            .setImage(image)
            .addText(listOf(away, place.detail).filter { it.isNotBlank() }.joinToString("  ·  "))
            .setOnClickListener { onPick(place) }
            .build()
    )
  }
  return list.build()
}

/** Search by name, address, plus code or coordinates. Recent places show before typing. */
class CarSearchScreen(carContext: CarContext, private val resultsOnMap: Boolean = false) : Screen(carContext) {
  private var query = ""
  private var results: List<Place>? = null
  private var job: Job? = null

  init {
    AppModule.search.warm()
  }

  private fun find(text: String, wait: Long) {
    query = text
    job?.cancel()
    if (text.isBlank()) {
      results = null
      invalidate()
      return
    }
    job =
        lifecycleScope.launch {
          delay(wait)
          // Dropped for the next letter typed is not "Nothing found" (it showed until the next answer).
          results =
              runCatching {
                    AppModule.search.search(text, AppModule.viewModel.currentCoordinate) { partial ->
                      results = partial
                      invalidate()
                    }
                  }
                  .onFailure { if (it is CancellationException) throw it }
                  .getOrDefault(emptyList())
          invalidate()
        }
  }

  override fun onGetTemplate(): Template {
    val callback =
        object : SearchTemplate.SearchCallback {
          override fun onSearchTextChanged(searchText: String) = find(searchText, 300)

          // Search pressed: with the themed lists, back to the map, where the results open in the panel.
          override fun onSearchSubmitted(searchText: String) {
            if (resultsOnMap && searchText.isNotBlank()) {
              setResult(searchText.trim())
              finish()
            } else find(searchText, 0)
          }
        }
    // Trips started without a name ("Destination", "Dropped pin") say nothing in a list of places.
    val shown = results ?: if (query.isBlank()) AppModule.saved.state.value.recents.filter { it.name !in UNNAMED_PLACES } else null
    return SearchTemplate.Builder(callback)
        .setHeaderAction(Action.BACK)
        .setSearchHint(tr("Place, address or plus code"))
        .setShowKeyboardByDefault(true)
        .apply {
          if (shown == null) setLoading(true)
          else setItemList(placeRows(shown, empty = if (query.isBlank()) tr("Places you visit show here") else tr("Nothing found"), icon = if (results == null) GameIcon.RECENT else GameIcon.PIN))
        }
        .build()
  }
}

/** Petrol, food, parking, toilets, hospitals and hotels, one tap each. */
class CarNearbyScreen(carContext: CarContext) : Screen(carContext) {
  override fun onGetTemplate(): Template = nearbyGridTemplate(withBack = true) { screenManager.push(CarNearbyListScreen(carContext, it)) }
}

/** The kinds of nearby place, one tap each. Its own screen or a map panel. */
internal fun nearbyGridTemplate(withBack: Boolean, onSearch: (() -> Unit)? = null, onSkip: (() -> Unit)? = null, onKind: (Nearby) -> Unit): GridTemplate {
  val grid = ItemList.Builder()
  // A stop already added: dropping it comes first (plans change).
  onSkip?.let { grid.addItem(GridItem.Builder().setTitle(tr("Skip stop")).setImage(carIcon(GameIcon.CLOSE)).setOnClickListener(it).build()) }
  // On a trip: any place by name as a stop (a friend's address), before the kinds of place.
  onSearch?.let { grid.addItem(GridItem.Builder().setTitle(tr("Search")).setImage(carIcon(GameIcon.SEARCH)).setOnClickListener(it).build()) }
  Nearby.shown().forEach { kind ->
    grid.addItem(GridItem.Builder().setTitle(kind.label).setImage(carIcon(kind.icon)).setOnClickListener { onKind(kind) }.build())
  }
  return GridTemplate.Builder().setTitle(if (onSearch != null) tr("Add a stop") else tr("Nearby")).apply { if (withBack) setHeaderAction(Action.BACK) }.setSingleList(grid.build()).build()
}

/** The closest places of [kind] ([places] null while they load). Its own screen or a map panel. */
internal fun nearbyListTemplate(kind: Nearby, places: List<Place>?, withBack: Boolean, onPick: (Place) -> Unit): ListTemplate =
    ListTemplate.Builder()
        .setTitle(kind.label)
        .apply { if (withBack) setHeaderAction(Action.BACK) }
        .apply { places?.let { setSingleList(placeRows(it, tr("Nothing found"), kind.icon, onPick)) } ?: setLoading(true) }
        .build()

/** The closest places of one kind, nearest first. */
class CarNearbyListScreen(carContext: CarContext, private val kind: Nearby) : Screen(carContext) {
  private var places: List<Place>? = null

  init {
    lifecycleScope.launch {
      places = AppModule.viewModel.findNearby(kind)
      invalidate()
    }
  }

  override fun onGetTemplate(): Template = nearbyListTemplate(kind, places, withBack = true) { preview(it) }
}

/**
 * A game icon (the same as the phone's: the theme's generated art where the build has it, else the
 * drawing) as a white Android Auto icon.
 */
fun carIcon(icon: GameIcon): CarIcon {
  IconArt.get(AppModule.themeStore.carTheme.value.skin, icon)?.let { return CarIcon.Builder(IconCompat.createWithBitmap(it.asAndroidBitmap())).build() }
  val size = 96
  val image = ImageBitmap(size, size)
  CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(size.toFloat(), size.toFloat())) {
    drawGameIcon(icon, Color.White)
  }
  return CarIcon.Builder(IconCompat.createWithBitmap(image.asAndroidBitmap())).build()
}

internal val UNNAMED_PLACES = setOf("Destination", "Dropped pin")

/** Android Auto shows at most six rows while driving. */
private const val MAX_ROWS = 6
