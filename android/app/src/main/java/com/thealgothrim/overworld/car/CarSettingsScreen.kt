package com.thealgothrim.overworld.car

import com.thealgothrim.overworld.lang.tr
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SectionedItemList
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.lifecycle.lifecycleScope
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.theme.MapTime
import com.thealgothrim.overworld.theme.OverworldTheme
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach

/**
 * The settings that matter in the car, on the car screen: changing them used to mean taking the
 * phone out of its mount. Android Auto draws it as a standard list, so it stays quick to use; the
 * phone's Settings keep the rest (places, Google, the phone-locked setup). The map ones are the
 * car's own: the phone keeps its theme and switches.
 */
class CarSettingsScreen(carContext: CarContext) : Screen(carContext) {
  private val store = AppModule.themeStore
  private val viewModel = AppModule.viewModel

  init {
    // A change from the phone (or from this list) shows here at once.
    merge(store.carTheme, store.carDetails, store.carMapTime, store.carGameHud, store.carCamButton, viewModel.cameraBeep, AppModule.prefs.overLimitSound)
        .onEach { invalidate() }
        .launchIn(lifecycleScope)
  }

  override fun onGetTemplate(): Template = carSettingsTemplate(withBack = true)
}

/** The car's Settings list: its own screen on older Android Auto, a panel over the map on newer. */
internal fun carSettingsTemplate(withBack: Boolean): ListTemplate {
  val store = AppModule.themeStore
  val viewModel = AppModule.viewModel
  val theme = store.carTheme.value
  val details = store.carDetails.value
  val live = AppModule.traffic.flowTilesUrl != null

  val map =
      ItemList.Builder()
          .addItem(
              Row.Builder()
                  .setTitle(tr("Theme"))
                  .addText(tr("{0}{1}. Tap for the next game's map.", theme.name, fixedLook(theme)))
                  .setOnClickListener { store.cycleCar() }
                  .build()
          )
          .apply {
            if (theme.timeOfDay) {
              val time = store.carMapTime.value
              addItem(
                  Row.Builder()
                      .setTitle(tr("Time of day"))
                      .addText(tr("{0}. Tap to step through Auto, Day and Night.", if (time == MapTime.AUTO) tr("Auto, with the car's day and night") else time.label))
                      .setOnClickListener { store.setCarMapTime(time.next()) }
                      .build()
              )
            }
          }
          .addItem(toggle(tr("Place icons"), tr("Shops, food, petrol and more on the map."), details.placeIcons) { store.setCarDetails(details.copy(placeIcons = it)) })
          .addItem(toggle(tr("Place names"), tr("Towns, cities and areas by name."), details.placeNames) { store.setCarDetails(details.copy(placeNames = it)) })
          .addItem(toggle(tr("North marker"), tr("The N at the map's edge. Off if it distracts you."), details.north) { store.setCarDetails(details.copy(north = it)) })
          .apply {
            if (live) addItem(toggle(tr("Traffic on every road"), tr("Your route always shows its own."), details.traffic) { store.setCarDetails(details.copy(traffic = it)) })
            if (theme.buildings3d) addItem(toggle(tr("3D buildings"), null, details.buildings3d) { store.setCarDetails(details.copy(buildings3d = it)) })
          }
          .build()

  val driving =
      ItemList.Builder()
          .apply {
            // The old game HUD exists only in test builds (Play builds keep Android Auto's cards).
            if (store.carGameHudAllowed) {
              addItem(toggle(tr("Game HUD"), tr("Turn, time and street in the game's style. Off uses Android Auto's cards."), store.carGameHud.value) { store.setCarGameHud(it) })
            }
          }
          .addItem(toggle(tr("Camera beep"), tr("Two notes as a speed camera comes within 500 m."), viewModel.cameraBeep.value) { viewModel.setCameraBeep(it) })
          .addItem(toggle(tr("Over-limit sound"), tr("Three low notes when you go over the road's limit on a trip, as your speed turns red."), AppModule.prefs.overLimitSound.value) { viewModel.setOverLimitSound(it) })
          .addItem(toggle(tr("+ Cam button"), tr("On a trip, a button up top marks a speed camera as you pass it."), store.carCamButton.value) { store.setCarCamButton(it) })
          .build()

  return ListTemplate.Builder()
      .setTitle(tr("Settings"))
      .apply { if (withBack) setHeaderAction(Action.BACK) }
      .addSectionedList(SectionedItemList.create(map, tr("Map")))
      .addSectionedList(SectionedItemList.create(driving, tr("Driving")))
      .build()
}

/** A theme with one map whatever the hour says so: GTA V's is always dark, Red Dead's always paper. */
private fun fixedLook(theme: OverworldTheme): String =
    when {
      theme.timeOfDay -> ""
      theme.dark -> tr(", always dark")
      else -> tr(", always light")
    }

private fun toggle(title: String, text: String?, on: Boolean, set: (Boolean) -> Unit): Row =
    Row.Builder()
        .setTitle(title)
        .apply { text?.let { addText(it) } }
        .setToggle(Toggle.Builder { set(it) }.setChecked(on).build())
        .build()
