package nl.haidonovan.haimedia.player.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.haidonovan.haimedia.player.osd.SignalPath
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.HaiFonts

/** Tekststijlen van de speler. */
internal object OsdText {
    val title = TextStyle(fontFamily = HaiFonts.Display, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 26.sp, color = HaiColors.Schuim, letterSpacing = (-0.2).sp)
    val sub = TextStyle(fontFamily = HaiFonts.Body, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp, color = HaiColors.Nevel)
    val button = TextStyle(fontFamily = HaiFonts.Body, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp, color = HaiColors.Schuim)
    val mono = TextStyle(fontFamily = HaiFonts.Mono, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, color = HaiColors.Schuim)
    val monoSmall = TextStyle(fontFamily = HaiFonts.Mono, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.4.sp)
    val big = TextStyle(fontFamily = HaiFonts.Display, fontWeight = FontWeight.ExtraBold, fontSize = 44.sp, lineHeight = 48.sp, color = HaiColors.Schuim, letterSpacing = (-1).sp)
}

/** Zichtbare focus voor D-pad: Schuim-rand + lichte schaal (nooit alleen kleur). */
fun Modifier.haiFocus(shape: Shape = RoundedCornerShape(12.dp), scale: Float = 1.06f): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { focused = it.isFocused }
        .graphicsLayer { val s = if (focused) scale else 1f; scaleX = s; scaleY = s }
        // Ring 3 dp outside the element: also visible on a selected (Biolicht-filled) chip, where a border on the edge
        // disappeared against the light fill
        .drawWithContent {
            drawContent()
            if (focused) {
                val gap = 3.dp.toPx()
                val outline = shape.createOutline(androidx.compose.ui.geometry.Size(size.width + 2 * gap, size.height + 2 * gap), layoutDirection, this)
                translate(-gap, -gap) { drawOutline(outline, HaiColors.Schuim, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx())) }
            }
        }
}

/** Tekstknop in de knoppenrij (Audio · Ondertitels · …). */
@Composable
internal fun OsdTextButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = false) {
    val shape = RoundedCornerShape(12.dp)
    Text(
        label,
        style = OsdText.button.copy(color = if (active) HaiColors.Biolicht else HaiColors.Schuim),
        maxLines = 1,
        modifier = modifier
            .haiFocus(shape)
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
    )
}

/**
 * Knop in de onderbalk van de speler: icoon met een klein bijschrift eronder, zodat meteen duidelijk is
 * wat hij doet. [caption] mag de actuele waarde zijn (bv. "720p", "1,5×"); actief = Biolicht.
 */
@Composable
internal fun OsdBarButton(icon: ImageVector, caption: String, description: String, onClick: () -> Unit,
                          modifier: Modifier = Modifier, active: Boolean = false) {
    val shape = RoundedCornerShape(12.dp)
    val color = if (active) HaiColors.Biolicht else HaiColors.Schuim
    androidx.compose.foundation.layout.Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .haiFocus(shape)
            .clip(shape)
            .clickable(onClickLabel = description, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .widthIn(min = 52.dp),
    ) {
        androidx.compose.material3.Icon(icon, null, tint = color, modifier = Modifier.size(24.dp))
        Text(caption, style = OsdText.monoSmall.copy(color = color, fontSize = 10.sp), maxLines = 1,
            modifier = Modifier.padding(top = 2.dp))
    }
}

/** Ronde icoonknop. */
@Composable
internal fun OsdIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 26.dp,
    background: Color = Color(0x3306121A),
    tint: Color = HaiColors.Schuim,
) {
    Box(
        modifier
            .size(size)
            .haiFocus(CircleShape, 1.1f)
            .clip(CircleShape)
            .background(background)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(iconSize)) }
}

/** Keuzechip (snelheid, sporen, slaaptimer). */
@Composable
internal fun OsdChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, mono: Boolean = false) {
    val shape = RoundedCornerShape(50)
    val style = (if (mono) OsdText.mono else OsdText.button).copy(color = if (selected) HaiColors.Abyss else HaiColors.Schuim)
    Text(
        label, style = style, maxLines = 1,
        modifier = modifier
            .haiFocus(shape)
            .clip(shape)
            .background(if (selected) HaiColors.Biolicht else HaiColors.Diep2)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/**
 * Het signaalpad als regel in Mono: Biolicht als alles origineel blijft, Koraal waar de server omzet.
 * [short] = korte versie voor smalle schermen.
 */
@Composable
internal fun SignalStrip(input: SignalPath.SignalInput?, onClick: () -> Unit, modifier: Modifier = Modifier, short: Boolean = false) {
    if (input == null) return
    // Standaard eenvoudig (kwaliteit + direct/omgezet); uitgebreid via Instellingen → Afspelen
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = androidx.compose.runtime.remember { nl.haidonovan.haimedia.player.PlaybackPrefs(ctx) }
    val detailed = prefs.settings.collectAsState(initial = null).value?.detailedSignal == true
    val parts = SignalPath.parts(input)
    val base = if (SignalPath.isAltered(input)) HaiColors.Koraal else HaiColors.Biolicht
    val text = if (!detailed) buildAnnotatedString {
        withStyle(SpanStyle(color = base)) { append(SignalPath.simpleText(input)) }
    } else if (short) buildAnnotatedString {
        withStyle(SpanStyle(color = base)) { append(SignalPath.shortText(input)) }
    } else buildAnnotatedString {
        parts.forEachIndexed { i, p ->
            if (i > 0) withStyle(SpanStyle(color = HaiColors.Nevel)) { append(SignalPath.ARROW) }
            withStyle(SpanStyle(color = when { p.warn -> HaiColors.Koraal; p.engine -> HaiColors.Getij; else -> base })) { append(p.text) }
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Text(
        text, style = OsdText.monoSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .haiFocus(shape, 1.02f)
            .clip(shape)
            .clickable(onClickLabel = tr("Afspeelinfo", "Playback info"), onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/** Stepper voor sync: [−250] [−50]  +100 ms  [+50] [+250]. */
@Composable
internal fun SyncStepper(label: String, valueMs: Int, onChange: (Int) -> Unit, small: Int = 50, large: Int = 250) {
    androidx.compose.foundation.layout.Column {
        Text(label, style = OsdText.sub)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
            OsdChip("−$large", false, { onChange(valueMs - large) }, mono = true)
            OsdChip("−$small", false, { onChange(valueMs - small) }, mono = true)
            Text(
                (if (valueMs > 0) "+" else "") + "$valueMs ms",
                style = OsdText.mono.copy(color = if (valueMs == 0) HaiColors.Nevel else HaiColors.Biolicht, fontSize = 15.sp),
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            OsdChip("+$small", false, { onChange(valueMs + small) }, mono = true)
            OsdChip("+$large", false, { onChange(valueMs + large) }, mono = true)
            if (valueMs != 0) OsdChip("0", false, { onChange(0) }, mono = true)
        }
    }
}
