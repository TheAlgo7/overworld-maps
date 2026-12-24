package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.tr
import com.thealgothrim.overworld.ui.skin.Shade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import com.thealgothrim.overworld.ui.skin.sheetFloat
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.R
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.theme.Skin
import com.thealgothrim.overworld.theme.THEMES
import com.thealgothrim.overworld.ui.rdr.Rdr
import com.thealgothrim.overworld.ui.vi.Vi
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.GameIconView
import com.thealgothrim.overworld.ui.skin.SkinDivider
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinFitText
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.skin.spec

/**
 * Google Maps' Layers sheet, in the theme: pick a map theme from preview cards (one tap switches),
 * and turn map details on or off: live traffic, traffic lights, incidents.
 */
@Composable
fun BoxScope.MapLayersSheet(theme: OverworldTheme, onClose: () -> Unit) {
  val spec = theme.spec
  val store = AppModule.themeStore
  val details by store.details.collectAsState()
  val live = AppModule.traffic.hasLiveTraffic
  val incidents = AppModule.traffic.hasIncidents

  // Tap outside to close.
  Box(
      Modifier.fillMaxSize()
          .entrance(rise = 0)
          .background(Shade.Black40)
          .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
  )
  Column(
      Modifier.align(Alignment.BottomCenter)
          // Never under the status bar: when it was taller than the screen its title went under it.
          .windowInsetsPadding(WindowInsets.statusBars)
          .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
          .padding(top = 24.dp)
          // GTA VI's and Algothrim's sheet floats above the gesture bar; the others reach the screen edge.
          .then(if (spec.rounded) Modifier.windowInsetsPadding(WindowInsets.navigationBars).sheetFloat(spec) else Modifier)
          .widthIn(max = 520.dp).fillMaxWidth()
          .entrance(rise = 48)
          // GTA panels are see-through; over the locate button and credit that reads as a glitch.
          .then(
              when {
                spec.vi -> Modifier.background(com.thealgothrim.overworld.ui.vi.Vi.SheetGround, RoundedCornerShape(14.dp))
                spec.algo -> Modifier.background(com.thealgothrim.overworld.ui.algo.Algo.Ground, RoundedCornerShape(com.thealgothrim.overworld.ui.algo.Algo.corner))
                else -> Modifier.background(Color.Black)
              }
          )
          .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
          // The panel reaches the screen edge; its content stays above the gesture bar.
          .then(if (spec.rounded) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars)),
  ) {
    Row(Modifier.padding(start = 18.dp, end = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      SkinFitText(spec.title(tr("Map theme")), spec.title, spec.titleSize(if (spec.vi) 22.sp else 20.sp, 24.sp), spec.fg, Modifier.weight(1f), spacing = spec.titleSpacing)
      WorldAction(spec, GameIcon.CLOSE, tr("Close map layers"), onClose)
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 16.dp, top = 6.dp)) {
      ThemeGrid(spec, theme.id) { WorldSwitch.select(it) }
      Spacer(Modifier.height(18.dp))
      SectionLabel(spec, tr("Map details"))
      Spacer(Modifier.height(10.dp))
      // Tiles, as Google's Layers sheet has them, lit in the accent when on: six rows with two lines
      // of words each ran the sheet past the top of the screen (Gaurav, 5 Dec). What a tile does
      // shows in one line under them once it's tapped.
      val tiles =
          listOfNotNull(
              Detail(tr("All traffic"), if (live) tr("Every road in traffic colours: amber slow, red jammed. Your route always shows its own.") else tr("Traffic on every road comes from Google: turn on Google routes and search in Settings."), details.traffic && live, live) {
                store.setDetails(details.copy(traffic = !details.traffic))
              },
              Detail(tr("Signals"), tr("Traffic lights along your route, from OpenStreetMap."), details.signals) { store.setDetails(details.copy(signals = !details.signals)) },
              if (incidents) Detail(tr("Incidents"), tr("Accidents, road works, closures and jams, with alerts ahead."), details.incidents) {
                store.setDetails(details.copy(incidents = !details.incidents))
              } else null,
              Detail(tr("Place icons"), tr("The game's shop, food and petrol icons. Tap one to go there."), details.placeIcons) { store.setDetails(details.copy(placeIcons = !details.placeIcons)) },
              Detail(tr("Place names"), tr("Towns, cities and areas by name. Red Dead's map always has them."), details.placeNames) { store.setDetails(details.copy(placeNames = !details.placeNames)) },
              Detail(tr("North"), tr("The N on the map's edge while driving (Red Dead: N, E, S and W)."), details.north) { store.setDetails(details.copy(north = !details.north)) },
              if (theme.buildings3d) Detail(tr("3D buildings"), tr("Buildings stand up like on the GTA VI minimap. Off lays them flat, lighter work for the phone."), details.buildings3d) {
                store.setDetails(details.copy(buildings3d = !details.buildings3d))
              } else null,
          )
      var told by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(3).forEach { row ->
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { d ->
              DetailTile(spec, d, Modifier.weight(1f)) {
                told = d.about
                if (d.enabled) d.toggle()
              }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
          }
        }
      }
      Spacer(Modifier.height(10.dp))
      // Two lines' room held, so the sheet doesn't change height as the words change.
      Box(Modifier.fillMaxWidth().heightIn(min = 36.dp)) {
        SkinText(told ?: tr("Tap a detail to turn it on or off."), spec.body, 13.sp, spec.sub, Modifier.padding(start = 2.dp), maxLines = 2)
      }
    }
  }
}

@Composable
internal fun WorldArt(t: OverworldTheme, modifier: Modifier) {
  // The app's own picture of this world over the capital's landmark, else the bundled one.
  val context = androidx.compose.ui.platform.LocalContext.current
  androidx.compose.runtime.LaunchedEffect(Unit) { com.thealgothrim.overworld.theme.WorldPictures.ensure(context) }
  val drawn = com.thealgothrim.overworld.theme.WorldPictures.pictures.collectAsState().value[t.id]
  val art = if (drawn != null) remember(drawn) { androidx.compose.ui.graphics.painter.BitmapPainter(drawn.asImageBitmap()) } else painterResource(themeArt(t))
  Image(
      art,
      contentDescription = t.name,
      contentScale = ContentScale.Crop,
      modifier = modifier,
  )
}

@Composable
internal fun ThemeCard(
    spec: SkinSpec,
    t: OverworldTheme,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
  // No tick: the picked card's name sits on the theme's accent instead (his 7 Nov ask, everywhere
  // since the 8 Nov sweep found the Layers sheet and the car remote still ticking).
  val frame = choiceColor(selected, spec.accent, spec.fg.copy(alpha = 0.25f))
  // GTA VI's cards are rounded like the rest of its glass.
  val shape = RoundedCornerShape(if (spec.rounded) 10.dp else 0.dp)
  Column(modifier.picked(selected).clickable(onClick = onClick)) {
    val corner = with(androidx.compose.ui.platform.LocalDensity.current) { (if (spec.rounded) 10.dp else 0.dp).toPx() }
    Box(
        Modifier.fillMaxWidth().aspectRatio(400f / 230f)
            // Where this world's picture sits, so picking it zooms the picture into the world.
            .onGloballyPositioned { WorldSwitch.card(t.id, it.boundsInWindow(), corner) }
            .clip(shape).border(choiceDp(selected, 3.dp, 1.dp), frame, shape)
    ) {
      // The name under it says which world this is; the picture saying it too read it out twice.
      WorldArt(t, Modifier.fillMaxSize().padding(choiceDp(selected, 3.dp, 1.dp)).clearAndSetSemantics {})
    }
    Spacer(Modifier.height(6.dp))
    Box(
        Modifier.fillMaxWidth().clip(shape).background(choiceColor(selected, spec.accent, spec.fg.copy(alpha = 0.08f))).padding(vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
      // Steps down rather than "RED DEA…" on a narrow phone (his is 384 dp wide).
      SkinFitText(t.name, spec.title, spec.titleSize(if (spec.vi) 18.sp else 16.sp, 19.sp), if (selected) spec.onAccent else spec.sub, spacing = spec.titleSpacing)
    }
  }
}

/**
 * One launcher icon as a picture, the way the phone's app list shows it, with its name under it.
 * Lit like [ThemeCard]: the accent round it and on its name, no tick. A locked one is drawn grey
 * and faint, with the kilometres that unlock it in place of its name.
 */
@Composable
internal fun AppIconTile(spec: SkinSpec, icon: com.thealgothrim.overworld.AppIcon, selected: Boolean, modifier: Modifier, locked: Boolean = false, labelSize: androidx.compose.ui.unit.TextUnit? = null, onClick: () -> Unit) {
  val frame = choiceColor(selected, spec.accent, spec.fg.copy(alpha = if (locked) 0.12f else 0.25f))
  val shape = RoundedCornerShape(percent = 26)
  val nameShape = RoundedCornerShape(if (spec.rounded) 10.dp else 0.dp)
  Column(modifier.picked(selected).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.fillMaxWidth().aspectRatio(1f).border(choiceDp(selected, 3.dp, 1.dp), frame, shape).padding(choiceDp(selected, 5.dp, 3.dp))) {
      Image(
          painterResource(icon.preview),
          contentDescription = if (locked) tr("{0} icon, locked", icon.label) else tr("{0} icon", icon.label),
          contentScale = ContentScale.Crop,
          alpha = if (locked) 0.35f else 1f,
          colorFilter = if (locked) androidx.compose.ui.graphics.ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0f) }) else null,
          modifier = Modifier.fillMaxSize().clip(shape),
      )
    }
    Spacer(Modifier.height(6.dp))
    Box(
        Modifier.fillMaxWidth().clip(nameShape).background(choiceColor(selected, spec.accent, spec.fg.copy(alpha = 0.08f))).padding(vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
      SkinFitText(
          appIconLabel(icon, locked),
          appIconLabelFont(spec),
          labelSize ?: appIconLabelMax(spec),
          if (selected) spec.onAccent else spec.sub,
          spacing = spec.titleSpacing,
          // Five to a row: "Crimson Stage" in a 62 dp tile.
          minSize = labelSize ?: 8.sp,
      )
    }
  }
}

internal fun appIconLabel(icon: com.thealgothrim.overworld.AppIcon, locked: Boolean) = if (locked) tr("{0} km", icon.unlockKm?.toInt()) else icon.label

// Algothrim's Unbounded is too wide for a tile this narrow ("Algothrim" clipped at 384 dp): Montserrat.
internal fun appIconLabelFont(spec: SkinSpec) = if (spec.algo) com.thealgothrim.overworld.ui.algo.Algo.sansSemiBold else spec.title

internal fun appIconLabelMax(spec: SkinSpec) = if (spec.algo) 14.sp else spec.titleSize(if (spec.vi) 16.sp else 14.sp, 16.sp)

/**
 * The worlds as picture cards, two to a row: four in one row left each card about 78 dp wide on his
 * 384 dp phone, and a row that scrolls sideways reads as a bug (his rule), so they stack.
 */
@Composable
internal fun ThemeGrid(spec: SkinSpec, selectedId: String, gap: androidx.compose.ui.unit.Dp = 12.dp, caption: Boolean = true, onPick: (String) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(gap)) {
    THEMES.chunked(2).forEach { pair ->
      Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
        pair.forEach { t -> ThemeCard(spec, t, selected = t.id == selectedId, modifier = Modifier.weight(1f)) { onPick(t.id) } }
        if (pair.size == 1) Spacer(Modifier.weight(1f))
      }
    }
    if (caption) {
      val spot by com.thealgothrim.overworld.theme.WorldPictures.spot.collectAsState()
      SkinText(tr("Each world at {0}", spot.caption), spec.body, 13.sp, spec.sub, Modifier.padding(start = 2.dp), maxLines = roomyLines())
    }
  }
}

/** The theme's preview picture on its card. */
private fun themeArt(t: OverworldTheme): Int =
    when (t.skin) {
      Skin.RDR -> R.drawable.theme_rdr2
      Skin.GTA6 -> R.drawable.theme_gta6
      Skin.GTA -> R.drawable.theme_gta5
      Skin.ALGO -> R.drawable.theme_algo
    }

@Composable
internal fun ToggleRow(spec: SkinSpec, title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
  Row(
      Modifier.fillMaxWidth().heightIn(min = 58.dp).then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f)) {
      SkinText(title, spec.body, 17.sp, if (enabled) spec.fg else spec.sub)
      SkinText(subtitle, spec.body, 13.sp, spec.sub, maxLines = 3)
    }
    Spacer(Modifier.width(12.dp))
    // On or Off in words, like every Settings row: never a tick box (his rule since 0.5.12; the
    // Layers sheet and the car remote still had them until the 8 Nov sweep).
    SkinText(spec.title(if (checked) tr("On") else tr("Off")), spec.title, spec.titleSize(if (spec.vi) 16.sp else 15.sp, 17.sp), if (checked && enabled) spec.fg else spec.sub, spacing = spec.titleSpacing)
  }
}

/**
 * The map's credits, fixed in place (MapLibre's own (i) button moved around): OpenStreetMap, and
 * Open Waters where the sea is shaded by depth (its CC BY 4.0 asks for the credit on the map).
 */
@Composable
fun MapCredit(spec: SkinSpec, modifier: Modifier = Modifier) {
  // White over a dark map (GTA V, the radars, GTA VI at night), dark over a light one.
  val variant by AppModule.viewModel.mapVariant.collectAsState()
  val theme by AppModule.themeStore.theme.collectAsState()
  val light = theme.isDark(variant)
  Text(
      if (theme.seaDepth) tr("© OpenStreetMap · Open Waters") else tr("© OpenStreetMap"),
      color = if (light) Color.White.copy(alpha = 0.6f) else Rdr.OffBlack.copy(alpha = 0.8f),
      fontSize = 10.sp,
      modifier = modifier.padding(horizontal = 4.dp),
  )
}

private class Detail(val label: String, val about: String, val on: Boolean, val enabled: Boolean = true, val toggle: () -> Unit)

/** One map detail: its name, and On or Off under it; on, the tile takes the world's accent. Never a tick. */
@Composable
private fun DetailTile(spec: SkinSpec, d: Detail, modifier: Modifier, onClick: () -> Unit) {
  val lit = d.on && d.enabled
  val shape = RoundedCornerShape(if (spec.algo) com.thealgothrim.overworld.ui.algo.Algo.corner else if (spec.rounded) 10.dp else 0.dp)
  val press = rememberPress(0.95f)
  Column(
      modifier
          .pressScale(press)
          .heightIn(min = 60.dp)
          .clip(shape)
          .background(choiceColor(lit, spec.accent, spec.fg.copy(alpha = 0.08f)))
          .clickable(interactionSource = press.source, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
          .padding(horizontal = 8.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
  ) {
    val ink = when { lit -> spec.onAccent; d.enabled -> spec.fg; else -> spec.sub }
    SkinFitText(spec.title(d.label), spec.title, spec.titleSize(if (spec.vi) 16.sp else 15.sp, 17.sp), ink, spacing = spec.titleSpacing)
    SkinText(if (!d.enabled) tr("Needs a key") else if (d.on) tr("On") else tr("Off"), spec.body, 12.sp, if (lit) spec.onAccent else spec.sub, maxLines = 1)
  }
}
