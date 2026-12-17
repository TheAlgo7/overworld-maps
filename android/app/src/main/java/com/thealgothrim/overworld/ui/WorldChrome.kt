package com.thealgothrim.overworld.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.thealgothrim.overworld.AppModule
import com.thealgothrim.overworld.theme.OverworldTheme
import com.thealgothrim.overworld.theme.WorldPictures
import com.thealgothrim.overworld.ui.skin.*
import com.thealgothrim.overworld.ui.vi.viGlass
import com.thealgothrim.overworld.ui.algo.algoGlass

/**
 * A panel on the map in the world's own surface: GTA V's square black box, Red Dead's ink with
 * its engraved inner rule, GTA VI's violet glass, Algothrim's black glass. [rail] is the map
 * buttons' column, in the face the round map buttons wear; [inset] drops the shadow for groups
 * inside a menu that already has its own backdrop.
 */
internal fun Modifier.instrument(spec: SkinSpec, rail: Boolean = false, inset: Boolean = false): Modifier =
    if (!rail) skinPanel(spec, elevated = !inset)
    else when {
      spec.vi -> viGlass(corner = 16.dp)
      spec.algo -> algoGlass()
      spec.rdr -> shadow(8.dp, androidx.compose.ui.graphics.RectangleShape, clip = false)
          .background(com.thealgothrim.overworld.ui.rdr.Rdr.OffBlack)
          .border(1.5.dp, com.thealgothrim.overworld.ui.rdr.Rdr.Grey.copy(alpha = 0.7f))
      else -> shadow(8.dp, androidx.compose.ui.graphics.RectangleShape, clip = false).background(Color(0xE6000000))
    }

@Composable
internal fun MapTools(spec: SkinSpec, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
  Column(modifier.instrument(spec, rail = true), horizontalAlignment = Alignment.CenterHorizontally, content = content)
}

@Composable
internal fun MapTool(spec: SkinSpec, icon: GameIcon, label: String, onClick: () -> Unit, first: Boolean = false) {
  if (!first) Box(Modifier.width(26.dp).height(1.dp).background(spec.fg.copy(alpha = .22f)))
  Box(Modifier.size(50.dp).clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
      .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
    GameIconView(icon, spec.fg, Modifier.size(24.dp))
  }
}

/**
 * A sheet on the map: GTA VI's and Algothrim's float off the edges, GTA V's and Red Dead's run
 * edge to edge like the games' own; on a wide screen none runs wider than 520 dp.
 */
internal fun Modifier.mapSheet(spec: SkinSpec) =
    (if (spec.rounded) padding(start = 12.dp, end = 12.dp, bottom = 10.dp) else this).widthIn(max = 520.dp).fillMaxWidth()

/** Use raised surfaces on the map. Groups in a scrolling menu share a quieter edge. */
@Composable
internal fun WorldPanel(
    spec: SkinSpec,
    modifier: Modifier = Modifier,
    raised: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
  Column(modifier.instrument(spec, inset = !raised), content = content)
}

@Composable
internal fun WorldAction(
    spec: SkinSpec, icon: GameIcon, label: String, action: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val press = rememberPress(.93f)
  Box(modifier.size(48.dp).pressScale(press)
      .clip(RoundedCornerShape(50))
      .clickable(interactionSource = press.source, indication = androidx.compose.foundation.LocalIndication.current,
          role = Role.Button, onClick = action)
      .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
    GameIconView(icon, spec.fg, Modifier.size(23.dp))
  }
}

@Composable
internal fun SectionLabel(spec: SkinSpec, label: String, modifier: Modifier = Modifier) {
  Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    val tint = when {
      spec.rdr -> Color(0xFFFFD49A)
      spec.gta -> Color(0xFFC89AFF)
      spec.algo -> Color(0xFFFF6681)
      else -> spec.accent
    }
    Box(Modifier.width(if (spec.algo) 20.dp else 12.dp).height(3.dp).background(tint))
    Spacer(Modifier.width(8.dp))
    SkinText(spec.title(label), spec.title, spec.titleSize(15.sp, 16.sp), spec.fg, spacing = spec.titleSpacing)
  }
}

/** Keep both metrics visible for long journeys and wider display fonts. */
@Composable
internal fun TripMetrics(spec: SkinSpec, seconds: Double, metres: Double?, eta: com.thealgothrim.overworld.traffic.TrafficEta?) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    SkinFitText(formatDuration(seconds).uppercase(), spec.big, 34.sp, spec.trafficColor(eta),
        Modifier.weight(1.5f), minSize = 14.sp)
    if (metres != null) {
      Spacer(Modifier.width(8.dp))
      Box(Modifier.height(26.dp).width(1.dp).background(spec.fg.copy(alpha = .24f)))
      Spacer(Modifier.width(12.dp))
      SkinFitText(formatDistance(metres), spec.body, 19.sp, spec.fg, Modifier.weight(1f))
    }
  }
}
