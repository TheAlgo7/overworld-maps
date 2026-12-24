package com.thealgothrim.overworld.ui

import com.thealgothrim.overworld.lang.trn
import com.thealgothrim.overworld.lang.tr
import com.thealgothrim.overworld.ui.skin.Shade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thealgothrim.overworld.theme.Skin
import com.thealgothrim.overworld.ui.gta.Gta
import com.thealgothrim.overworld.ui.gta.GtaMenuSubheader
import com.thealgothrim.overworld.ui.rdr.Rdr
import com.thealgothrim.overworld.ui.rdr.RdrDivider
import com.thealgothrim.overworld.ui.rdr.RdrText
import com.thealgothrim.overworld.ui.rdr.roughBox
import com.thealgothrim.overworld.ui.skin.GameIcon
import com.thealgothrim.overworld.ui.skin.GameIconView
import com.thealgothrim.overworld.ui.skin.SkinSpec
import com.thealgothrim.overworld.ui.skin.SkinFitText
import com.thealgothrim.overworld.ui.skin.SkinText
import com.thealgothrim.overworld.ui.vi.Vi
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/**
 * Choices side by side, the one in use lit in the world's accent: one tap, no tick boxes (his rule
 * for every setting). [label] names each; [icon] adds a picture above the word. With [sameSize]
 * every word takes the size the longest needs, so no chip's word looks smaller than the next one's.
 */
@Composable
fun <T> ChoiceRow(spec: SkinSpec, options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit, sameSize: Boolean = false, icon: ((T) -> GameIcon?)? = null) {
  androidx.compose.foundation.layout.BoxWithConstraints {
    val words = options.map { spec.title(label(it)) }
    val style = TextStyle(fontFamily = spec.title, letterSpacing = spec.titleSpacing)
    fun chip(perRow: Int) = (maxWidth - 8.dp * (perRow - 1)) / perRow - 12.dp
    // With the phone's text enlarged, five chips across left no room for their words ("PETR",
    // "MONT"): they go on to a second row there instead. At normal text it's always one row.
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    val asked = spec.titleSize(if (spec.vi) 15.sp else 14.sp, 15.sp)
    val perRow =
        if (density.fontScale <= 1.15f) options.size
        else androidx.compose.runtime.remember(words, style, maxWidth, density) {
          fun fitting(size: androidx.compose.ui.unit.TextUnit): Int {
            val widest = words.maxOf { measurer.measure(it, style.copy(fontSize = size), softWrap = false, maxLines = 1).size.width }
            return (1..options.size).map { rows -> (options.size + rows - 1) / rows }.firstOrNull { widest <= with(density) { chip(it).toPx() } } ?: 1
          }
          // Four or five across wrap as soon as a word would shrink by more than a tenth, but no
          // further than three across for that alone: below that only so a word isn't cut.
          minOf(fitting(9.sp), if (options.size > 3) fitting(asked * 0.9f).coerceAtLeast(3) else options.size)
        }
    val textSize = if (!sameSize) null else sharedFitSize(words, style, chip(perRow), asked)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      options.chunked(perRow).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          row.forEach { o -> ChoiceChip(spec, label(o), o == selected, { onPick(o) }, Modifier.weight(1f), icon?.invoke(o), textSize) }
          repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
        }
      }
    }
  }
}

/** The largest size from [max] down to [min], in half points, at which every one of [texts] fits [width] on one line. */
@Composable
fun sharedFitSize(texts: List<String>, style: TextStyle, width: Dp, max: androidx.compose.ui.unit.TextUnit, min: androidx.compose.ui.unit.TextUnit = 9.sp): androidx.compose.ui.unit.TextUnit {
  val measurer = androidx.compose.ui.text.rememberTextMeasurer()
  val px = with(androidx.compose.ui.platform.LocalDensity.current) { width.roundToPx() }
  val floor = fitFloor(min)
  return androidx.compose.runtime.remember(texts, style, px, max, floor) {
    var size = max.value
    while (size > floor.value && texts.any { measurer.measure(it, style.copy(fontSize = size.sp), softWrap = false, maxLines = 1).size.width > px }) size -= 0.5f
    size.sp
  }
}

/** One choice: lit in the accent when [on] (a chosen option, or a switch that's on). */
@Composable
fun ChoiceChip(spec: SkinSpec, label: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: GameIcon? = null, textSize: androidx.compose.ui.unit.TextUnit? = null) {
  val shape = RoundedCornerShape(if (spec.rounded) 10.dp else 0.dp)
  val ink = if (on) spec.onAccent else spec.fg
  val press = rememberPress(0.94f)
  // The chosen one's fill eases over instead of snapping between chips.
  val fill by androidx.compose.animation.animateColorAsState(
      if (on) spec.accent else spec.fg.copy(alpha = 0.1f),
      androidx.compose.animation.core.tween(Motion.SHORT + 50, easing = Motion.Emphasized),
      label = "choice",
  )
  Column(
      modifier
          .picked(on)
          .pressScale(press)
          .heightIn(min = if (icon != null) 58.dp else 42.dp)
          .clip(shape)
          .background(fill)
          .then(if (spec.rdr && on) Modifier.border(1.5.dp, Rdr.White.copy(alpha = 0.8f)) else Modifier)
          .clickable(interactionSource = press.source, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
          .padding(horizontal = 6.dp, vertical = 6.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
  ) {
    icon?.let {
      GameIconView(it, ink, Modifier.size(20.dp))
      Spacer(Modifier.height(3.dp))
    }
    // Shrinks to fit rather than cutting the word: Red Dead's wide capitals cut "Petrol" and
    // "18 months" to "PETR…" in a row of five.
    val size = spec.titleSize(if (spec.vi) 15.sp else 14.sp, 15.sp)
    androidx.compose.foundation.text.BasicText(
        spec.title(label),
        // One unbroken line: wrapping let a word too wide for the chip break onto a hidden second
        // line, so Red Dead's lit "PETROL" lost its L at 384 dp instead of stepping down a size.
        softWrap = false,
        maxLines = 1,
        style = androidx.compose.ui.text.TextStyle(fontFamily = spec.title, color = ink, letterSpacing = spec.titleSpacing, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = textSize ?: fitFloor(9.sp), maxFontSize = textSize ?: size, stepSize = 0.5.sp),
    )
  }
}

/**
 * The game menu's tabs across the top: GTA V's white tab with black letters on a row of dark ones,
 * GTA VI's pink pill among glass ones, Red Dead's rough frame round the open one. With [scroll],
 * the row slides sideways like GTA V's pause menu and keeps the open tab in view.
 */
@Composable
fun GameTabs(spec: SkinSpec, labels: List<String>, open: Int, onOpen: (Int) -> Unit, scroll: Boolean = false, bleed: Dp = 0.dp) {
  if (!scroll) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (spec.gta) 2.dp else 6.dp)) {
      labels.forEachIndexed { i, label -> GameTab(spec, label, i == open, { onOpen(i) }, Modifier.weight(1f)) }
    }
    return
  }
  val state = rememberLazyListState()
  LaunchedEffect(open) { runCatching { state.animateScrollToItem((open - 1).coerceAtLeast(0)) } }
  LazyRow(
      Modifier.fillMaxWidth().bleed(bleed),
      state = state,
      contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = bleed),
      horizontalArrangement = Arrangement.spacedBy(if (spec.gta) 2.dp else 6.dp),
  ) {
    itemsIndexed(labels) { i, label -> GameTab(spec, label, i == open, { onOpen(i) }, Modifier.widthIn(min = 92.dp)) }
  }
}

/**
 * Widens a sideways-scrolling row by [x] past its parent's padding on both sides, so it runs to
 * the screen's edge like Google Maps' chips: the last chip or tab is cut by the screen, which
 * reads as "slide for more", not by the page margin, which read as clipped ("SAV", "PRIV";
 * review, 5 Dec). Give the row the same [x] as content padding so it still starts in line.
 */
fun Modifier.bleed(x: Dp): Modifier =
    if (x == 0.dp) this
    else
        layout { measurable, constraints ->
          val extra = x.roundToPx()
          val width = constraints.maxWidth + 2 * extra
          val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
          layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
        }

@Composable
private fun GameTab(spec: SkinSpec, label: String, on: Boolean, onClick: () -> Unit, modifier: Modifier) {
  val tab = modifier.picked(on, tab = true).height(48.dp)
  when {
    spec.gta ->
        Box(tab.background(choiceColor(on, Gta.RowSelected, Gta.Panel)).clickable(onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
          SkinFitText(label.uppercase(), spec.title, 14.sp, choiceColor(on, Color.Black, Gta.White), spacing = androidx.compose.material3.LocalTextStyle.current.letterSpacing, minSize = 11.sp)
        }
    spec.vi -> {
      // The game's Settings tabs: slanted boxes, a faint fill and edge, the open one solid white.
      val shape = ViSlant
      Box(
          tab.clip(shape).background(choiceColor(on, Vi.TabOpen, Shade.White10)).border(1.dp, choiceColor(on, Vi.TabOpen, Shade.White25), shape).clickable(onClick = onClick).padding(horizontal = 14.dp),
          contentAlignment = Alignment.Center,
      ) {
        SkinFitText(label.uppercase(), Vi.condensedBold, 17.sp, choiceColor(on, Vi.OnSilver, Vi.White), spacing = 0.6.sp, minSize = 11.sp)
      }
    }
    // Algothrim: the site's pills, the open one crimson.
    spec.algo -> {
      val pill = RoundedCornerShape(percent = 50)
      Box(
          tab.clip(pill)
              .background(choiceColor(on, com.thealgothrim.overworld.ui.algo.Algo.Crimson, Shade.White08))
              .border(1.dp, choiceColor(on, com.thealgothrim.overworld.ui.algo.Algo.Crimson, Shade.White20), pill)
              .clickable(onClick = onClick)
              .padding(horizontal = 10.dp),
          contentAlignment = Alignment.Center,
      ) {
        // A size down rather than "Timelin..." when three pills share a small phone at big text.
        SkinFitText(label, com.thealgothrim.overworld.ui.algo.Algo.sansSemiBold, 15.sp, Color.White, minSize = 11.sp)
      }
    }
    else ->
        Box(tab.then(if (on) Modifier.roughBox() else Modifier).clickable(onClick = onClick).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
          // A size down rather than "TIMELI..." on a small phone at big text.
          SkinFitText(label.uppercase(), com.thealgothrim.overworld.theme.GameFonts.lino, 16.sp, if (on) Color.White else Rdr.Grey, spacing = 1.sp, minSize = 11.sp)
        }
  }
}

/** GTA VI's slanted tab: a box leaning right, like the tabs along the top of the game's Settings. */
private val ViSlant =
    androidx.compose.foundation.shape.GenericShape { size, _ ->
      val lean = size.height * 0.18f
      moveTo(lean, 0f); lineTo(size.width, 0f); lineTo(size.width - lean, size.height); lineTo(0f, size.height); close()
    }

/** A group's title: GTA V's black subheader bar, GTA VI's big white capitals, Red Dead's engraved rule. */
@Composable
fun SkinSectionTitle(spec: SkinSpec, title: String) {
  when (spec.skin) {
    Skin.GTA -> Box(Modifier.padding(top = 10.dp).sectionHeading()) { GtaMenuSubheader(title) }
    // Big white condensed capitals, like Settings' "VISUAL EFFECTS".
    Skin.GTA6 ->
        Text(
            title.uppercase(),
            color = Vi.White,
            fontFamily = Vi.condensedBold,
            fontSize = 24.sp,
            letterSpacing = 0.4.sp,
            modifier = Modifier.padding(start = 4.dp, top = 22.dp, bottom = 6.dp).sectionHeading(),
        )
    Skin.RDR ->
        Column(Modifier.padding(top = 14.dp)) {
          RdrText(title.uppercase(), 16.sp, Modifier.sectionHeading(), color = Rdr.Grey, spacing = 2.sp)
          RdrDivider()
        }
    // The site's section headings: Unbounded, white, with a short crimson line under it.
    Skin.ALGO ->
        Column(Modifier.padding(start = 4.dp, top = 22.dp, bottom = 8.dp)) {
          Text(title, color = com.thealgothrim.overworld.ui.algo.Algo.White, fontFamily = com.thealgothrim.overworld.ui.algo.Algo.display, fontSize = 19.sp, modifier = Modifier.sectionHeading())
          Spacer(Modifier.height(6.dp))
          Box(Modifier.width(28.dp).height(2.dp).background(com.thealgothrim.overworld.ui.algo.Algo.Crimson, RoundedCornerShape(1.dp)))
        }
  }
}

/** A text box in the world's look: for a place's own name, a note, a list's name. */
@Composable
fun SkinField(spec: SkinSpec, value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, singleLine: Boolean = true) {
  val shape = RoundedCornerShape(if (spec.rounded) 10.dp else 0.dp)
  Box(
      modifier
          .fillMaxWidth()
          .heightIn(min = 48.dp)
          .clip(shape)
          .background(spec.fg.copy(alpha = 0.08f))
          .border(1.dp, spec.fg.copy(alpha = 0.25f), shape)
          .padding(horizontal = 12.dp, vertical = 12.dp),
      contentAlignment = Alignment.CenterStart,
  ) {
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = singleLine,
        maxLines = if (singleLine) 1 else 4,
        textStyle = TextStyle(color = spec.fg, fontFamily = spec.body, fontSize = 17.sp),
        cursorBrush = SolidColor(spec.accent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
          if (value.isEmpty()) SkinText(hint, spec.body, 17.sp, spec.sub)
          inner()
        },
    )
  }
}

/** A short line of help under a group, in the sub colour. */
@Composable
fun SkinHelp(spec: SkinSpec, text: String, modifier: Modifier = Modifier) {
  SkinText(text, spec.body, 14.sp, spec.sub, modifier.padding(horizontal = 4.dp, vertical = 6.dp), maxLines = 6)
}

/** A row with a small label on the left and its chips filling the rest, for one setting. */
@Composable
fun <T> LabeledChoices(spec: SkinSpec, title: String, options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
  Column(Modifier.padding(vertical = 6.dp)) {
    SkinText(spec.title(title), spec.title, spec.titleSize(14.sp, 16.sp), spec.sub, Modifier.padding(start = 2.dp, bottom = 6.dp), spacing = spec.titleSpacing)
    ChoiceRow(spec, options, selected, label, onPick)
  }
}

/** Small "N places" style counts. */
/** "1 trip", "3 trips" in the app's language; the words are keys "{0} trip" and "{0} trips". */
fun count(n: Int, one: String, many: String = one + "s"): String = trn(n, "{0} $one", "{0} $many")

/** A gap, for spacing groups in a page. */
@Composable
fun Gap(h: Int = 12) = Spacer(Modifier.height(h.dp))

/** A fixed-width gap. */
@Composable
fun HGap(w: Int = 10) = Spacer(Modifier.width(w.dp))

/**
 * A row of the world's icons to pick one for a list, the picked one lit in the accent. Slides
 * sideways when they don't all fit.
 */
@Composable
fun IconPicker(spec: SkinSpec, icons: List<GameIcon>, selected: GameIcon, onPick: (GameIcon) -> Unit) {
  val shape = RoundedCornerShape(if (spec.rounded) 10.dp else 0.dp)
  Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    icons.forEach { icon ->
      val on = icon == selected
      Box(
          Modifier.size(48.dp).picked(on).semantics { contentDescription = icon.name.lowercase().replace('_', ' ') + " icon" }.clip(shape).background(choiceColor(on, spec.accent, spec.fg.copy(alpha = 0.1f)))
              .then(if (spec.rdr && on) Modifier.border(1.5.dp, Rdr.White.copy(alpha = 0.8f)) else Modifier)
              .clickable { onPick(icon) },
          contentAlignment = Alignment.Center,
      ) { GameIconView(icon, if (on) spec.onAccent else spec.fg, Modifier.size(24.dp)) }
    }
  }
}

/**
 * "Overworld is free. Support it": one quiet line at the foot of Settings and You, so the way to
 * support the app can be found without hunting (see prefs/SupportAsk). It opens the website's page
 * in the browser; nothing is sold or unlocked in the app.
 */
@Composable
fun SupportLine(spec: SkinSpec) {
  val context = androidx.compose.ui.platform.LocalContext.current
  Row(
      Modifier.fillMaxWidth()
          .padding(top = 22.dp, bottom = 6.dp)
          .clickable {
            runCatching {
              context.startActivity(
                  android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(com.thealgothrim.overworld.prefs.SupportAsk.URL))
                      .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
              )
            }
          }
          .padding(vertical = 10.dp),
      verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
  ) {
    com.thealgothrim.overworld.ui.skin.GameIconView(com.thealgothrim.overworld.ui.skin.GameIcon.HEART, spec.accent, Modifier.size(22.dp))
    Spacer(Modifier.width(12.dp))
    androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
      com.thealgothrim.overworld.ui.skin.SkinText(tr("Overworld is free, with no ads."), spec.body, 15.sp, spec.fg)
      com.thealgothrim.overworld.ui.skin.SkinText(tr("Support it and help keep it that way"), spec.body, 13.sp, spec.fg)
    }
    com.thealgothrim.overworld.ui.skin.GameIconView(com.thealgothrim.overworld.ui.skin.GameIcon.NAVIGATE, spec.sub, Modifier.size(16.dp))
  }
}

/**
 * The route colours as pictures (his 23 Nov ask: show what colour each one is): a stretch of route
 * in that colour and its edge over the world's ground, the name under it lit like a world card.
 */
@Composable
fun RouteSwatches(spec: SkinSpec, looks: List<com.thealgothrim.overworld.theme.ThemeStore.RouteLook>, selected: Int, compact: Boolean = false, onPick: (Int) -> Unit) {
  val shape = RoundedCornerShape(if (spec.rounded) 10.dp else 0.dp)
  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    looks.forEachIndexed { i, look ->
      val on = i == selected
      Column(Modifier.weight(1f).picked(on).clip(shape).clickable { onPick(i) }) {
        Box(
            Modifier.fillMaxWidth().height(if (compact) 30.dp else 46.dp).clip(shape).background(look.ground)
                .border(choiceDp(on, 3.dp, 1.dp), choiceColor(on, spec.accent, spec.fg.copy(alpha = 0.25f)), shape),
        ) {
          androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            // A gentle bend, like a route round a corner: edge first, the line on top.
            val path = androidx.compose.ui.graphics.Path().apply {
              moveTo(size.width * 0.08f, size.height * 0.72f)
              cubicTo(size.width * 0.42f, size.height * 0.72f, size.width * 0.52f, size.height * 0.30f, size.width * 0.92f, size.height * 0.30f)
            }
            val w = (if (compact) 6.dp else 9.dp).toPx()
            val cap = androidx.compose.ui.graphics.StrokeCap.Round
            drawPath(path, look.casing, style = androidx.compose.ui.graphics.drawscope.Stroke(w + 4.dp.toPx(), cap = cap))
            drawPath(path, look.line, style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = cap))
          }
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.fillMaxWidth().clip(shape).background(choiceColor(on, spec.accent, spec.fg.copy(alpha = 0.08f))).padding(vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
          com.thealgothrim.overworld.ui.skin.SkinFitText(look.name, spec.title, spec.titleSize(if (spec.vi) 16.sp else 14.sp, 16.sp), choiceColor(on, spec.onAccent, spec.sub), spacing = spec.titleSpacing)
        }
      }
    }
  }
}
