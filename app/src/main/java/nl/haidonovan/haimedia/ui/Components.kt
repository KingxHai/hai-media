package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import android.view.KeyEvent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.ui.diepte.HaiMotion
import nl.haidonovan.haimedia.ui.diepte.LocalLowEnd
import nl.haidonovan.haimedia.ui.diepte.LocalReduceMotion
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

// --- Focus (D-pad) ------------------------------------------------------------------------

/**
 * Diepte-focus: het element "komt boven" (schaal), krijgt een gloed in [glow] en een 2 dp Schuim-rand.
 * Nooit alleen kleur. Op touch zie je alleen een lichte indruk bij indrukken.
 */
@Composable
fun Modifier.focusRing(
    interaction: MutableInteractionSource,
    shape: Shape,
    scaleTo: Float = HaiMotion.RISE_SCALE,
    width: Dp = 2.dp,
    glow: Color = HaiColors.Biolicht,
): Modifier {
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val reduce = LocalReduceMotion.current
    val target = when { focused -> scaleTo; pressed -> 0.97f; else -> 1f }
    val scale by animateFloatAsState(target, HaiMotion.spatial(reduce), label = "rise")
    val elevation by animateDpAsState(if (focused) 18.dp else 0.dp, HaiMotion.effect(reduce), label = "glow")
    val glowOn = !LocalLowEnd.current
    return this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (glowOn && elevation > 0.dp) Modifier.shadow(elevation, shape, clip = false, ambientColor = glow, spotColor = glow) else Modifier)
        .border(if (focused) width else 0.dp, if (focused) HaiColors.Schuim else Color.Transparent, shape)
}

/** Vangt één D-pad-toets af; [handler] geeft true als hij hem heeft afgehandeld. */
fun Modifier.onDpad(keyCode: Int, handler: () -> Boolean): Modifier = onPreviewKeyEvent { e ->
    e.nativeKeyEvent.keyCode == keyCode && e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN && handler()
}

// --- "Alles →" op TV ------------------------------------------------------------------------

/**
 * TV: "Alles →" als laatste tegel van een rij, even groot als de kaarten ([width] × [aspect]). Een klein linkje
 * rechts in de kop is met de D-pad lastig (omlaag van de rij erboven landde erop, vanaf de kaarten kwam je er niet),
 * dus op TV staat hij hier en verbergen de rijkoppen hun linkje.
 */
@Composable
fun SeeAllTile(onClick: () -> Unit, width: Dp, aspect: Float, title: String? = null) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = onClick, shape = shape, color = HaiColors.Diep, contentColor = HaiColors.Biolicht,
        border = androidx.compose.foundation.BorderStroke(1.dp, HaiColors.Outline), interactionSource = interaction,
        modifier = Modifier.width(width).aspectRatio(aspect).focusRing(interaction, shape)
            .semantics { contentDescription = if (title != null) tr("Alles van $title", "All of $title") else tr("Alles", "All") },
    ) {
        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(32.dp))
            Spacer(Modifier.height(8.dp))
            Text(tr("Alles", "All"), style = MaterialTheme.typography.titleMedium)
        }
    }
}

// --- TV-rijen: vaste focusplek ------------------------------------------------------------------

/**
 * TV: in een horizontale rij schuift de kaart met focus naar een vaste plek ([start] vanaf links, de rij-marge)
 * in plaats van zo weinig mogelijk. Anders bleef de vorige kaart half zichtbaar en leek de rij onder de rail
 * door te schuiven. Op telefoon verandert er niets.
 */
/** Marge tussen de linker afsnijlijn van een TV-rij en de kaart met focus (ruimte voor de focusrand). */
val TvRowInset = 12.dp

/**
 * TV: snijdt alleen links af (boven/onder/rechts blijven vrij voor gloed en schaal), zodat kaarten die uit de rij
 * schuiven niet half onder de rail blijven hangen. Zet de rij-marge min [TvRowInset] als padding vóór deze modifier.
 */
fun Modifier.clipStart(): Modifier = drawWithContent {
    clipRect(left = 0f, top = -100_000f, right = size.width + 100_000f, bottom = size.height + 100_000f) { this@drawWithContent.drawContent() }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TvRowPivot(start: Dp = TvRowInset, content: @Composable () -> Unit) {
    if (!LocalIsTv.current) { content(); return }
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { start.toPx() }
    val spec = remember(px) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                // Past de kaart niet eens (breder dan het venster): standaardgedrag
                if (size >= containerSize - px) {
                    // zelfde als het standaardgedrag: zo min mogelijk schuiven
                    val trailing = offset + size
                    return when { offset >= 0 && trailing <= containerSize -> 0f; offset < 0 -> offset; else -> trailing - containerSize }
                }
                return offset - px
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides spec, content = content)
}

// --- Knoppen ------------------------------------------------------------------------------

/** "Druppel": rond met één scherpere hoek. [sharp] = straal van die hoek in procenten. */
fun dropShape(sharp: Int = 14) = RoundedCornerShape(topStartPercent = sharp, topEndPercent = 50, bottomEndPercent = 50, bottomStartPercent = 50)

/**
 * De grote Biolicht-afspeelknop in druppelvorm. Rust = bijna rond; ingedrukt/focus = de druppelpunt wordt scherper.
 */
/**
 * Rond met een subtiele vin: de linkerbovenhoek loopt uit in een punt, de achterrand buigt naar binnen.
 * [t] 0 = mild, 1 = uitgesproken vin.
 */
fun finShape(t: Float) = androidx.compose.foundation.shape.GenericShape { size, _ ->
    fun l(a: Float, b: Float) = a + (b - a) * t
    val w = size.width; val h = size.height
    // Gespiegeld getekend (x → w - x): punt linksboven, zoals de vin in het app-icoon; hij zwemt mee met de ▶
    fun x(f: Float) = w - f * w
    val tf = l(0.86f, 0.97f); val ty = l(0.10f, 0f) * h
    val bow = l(0.03f, 0.08f)
    moveTo(x(tf), ty)
    cubicTo(x(0.60f), 0.02f * h, x(0f), 0.10f * h, x(0f), 0.56f * h)
    cubicTo(x(0f), 0.86f * h, x(0.24f), h, x(0.52f), h)
    cubicTo(x(0.80f), h, x(1f), 0.84f * h, x(1f), 0.58f * h)
    cubicTo(x(1f - bow), 0.40f * h, x(tf - bow), 0.22f * h, x(tf), ty)
    close()
}

@Composable
fun DropPlayButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val reduce = LocalReduceMotion.current
    // Een vleugje haaienvin: punt linksboven (als het app-icoon) met een holle achterrand; bij indrukken iets ronder
    val fin by animateFloatAsState(if (pressed || focused) 0f else 0.3f, HaiMotion.spatial(reduce), label = "fin")
    val shape = remember(fin) { finShape(fin) }
    Surface(
        onClick = onClick, shape = shape, color = HaiColors.Biolicht, contentColor = HaiColors.Abyss,
        interactionSource = interaction,
        modifier = modifier.size(size).focusRing(interaction, shape, 1.08f).semantics { this.contentDescription = contentDescription },
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.PlayArrow, null, Modifier.size(size * 0.5f)) }
    }
}

enum class PillStyle { Light, Accent, Tonal }

/** Afgeronde knop met tekst. Accent = Biolicht met Abyss-tekst; Tonal = Diep2. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    style: PillStyle = PillStyle.Tonal,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val (bg, fg) = when (style) {
        PillStyle.Light -> HaiColors.Schuim to HaiColors.Abyss
        PillStyle.Accent -> HaiColors.Biolicht to HaiColors.Abyss
        PillStyle.Tonal -> HaiColors.Diep2 to HaiColors.Schuim
    }
    Surface(
        onClick = onClick, enabled = enabled, shape = CircleShape, color = bg, contentColor = fg,
        interactionSource = interaction,
        modifier = modifier.focusRing(interaction, CircleShape, 1.05f),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** Ronde icoonknop; [active] kleurt hem in. */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    activeColor: Color = HaiColors.Biolicht,
    size: Dp = 46.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick, shape = CircleShape, interactionSource = interaction,
        color = if (active) activeColor.copy(alpha = 0.18f) else HaiColors.Abyss.copy(alpha = 0.45f),
        contentColor = if (active) activeColor else HaiColors.Schuim,
        border = BorderStroke(1.dp, if (active) activeColor.copy(alpha = 0.6f) else HaiColors.Schuim.copy(alpha = 0.22f)),
        modifier = modifier.size(size).focusRing(interaction, CircleShape, 1.08f),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription, Modifier.size(size * 0.48f)) }
    }
}

/**
 * Keuze-chip ("eilandje"): seizoenen, filters, Samen/+ Lijst.
 * Geselecteerd = gevuld Diep2 + Biolicht-rand + vet (niet alleen kleur).
 */
@Composable
fun SelectPill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, leading: ImageVector? = null) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick, shape = CircleShape, interactionSource = interaction,
        color = if (selected) HaiColors.Diep2 else HaiColors.Diep.copy(alpha = 0.7f),
        contentColor = if (selected) HaiColors.Schuim else HaiColors.Nevel,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) HaiColors.Biolicht else HaiColors.Outline),
        modifier = modifier.focusRing(interaction, CircleShape, 1.05f),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) { Icon(leading, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

/** Kwaliteits-chip: outline, afgerond (4K, Dolby Vision, Atmos …). */
@Composable
fun InfoChip(text: String, modifier: Modifier = Modifier, outlined: Boolean = true) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = HaiColors.Schuim,
        modifier = modifier
            .then(
                if (outlined) Modifier.border(1.dp, HaiColors.Nevel.copy(alpha = 0.55f), CircleShape)
                else Modifier.background(HaiColors.Diep2, CircleShape)
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

// --- Koppen -------------------------------------------------------------------------------

/** Sectiekop in Bricolage; met [onSeeAll] een "Alles"-knop ernaast. */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, onSeeAll: (() -> Unit)? = null) {
    val tv = LocalIsTv.current
    Row(modifier.fillMaxWidth().padding(start = if (tv) 48.dp else 20.dp, end = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = HaiColors.Schuim, modifier = Modifier.weight(1f, fill = false))
        if (onSeeAll != null && !tv) { // TV: SeeAllTile at the end of the row
            Spacer(Modifier.width(10.dp))
            val interaction = remember { MutableInteractionSource() }
            Surface(onClick = onSeeAll, shape = CircleShape, color = Color.Transparent, contentColor = HaiColors.Getij,
                interactionSource = interaction, modifier = Modifier.focusRing(interaction, CircleShape, 1.05f)) {
                Text(tr("Alles →", "All →"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }
    }
}

/** Grote paginatitel bovenaan top-level schermen (Bricolage), optioneel met iets rechts. */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    val tv = LocalIsTv.current
    Row(
        modifier.fillMaxWidth().then(if (tv) Modifier else Modifier.statusBarsPadding())
            .padding(start = if (tv) 48.dp else 20.dp, end = if (tv) 48.dp else 16.dp, top = if (tv) 28.dp else 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke()
    }
}

// --- Laden: rustige "deining" in plaats van een glimmende shimmer ---------------------------

fun Modifier.shimmer(shape: Shape = RoundedCornerShape(16.dp)): Modifier = composed {
    if (LocalReduceMotion.current || LocalLowEnd.current) return@composed clip(shape).background(HaiColors.Diep)
    val t = rememberInfiniteTransition(label = "deining")
    val x by t.animateFloat(-1f, 2f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart), label = "x")
    clip(shape).background(
        Brush.linearGradient(
            listOf(HaiColors.Diep, HaiColors.Diep2, HaiColors.Diep),
            start = androidx.compose.ui.geometry.Offset(x * 900f, 0f),
            end = androidx.compose.ui.geometry.Offset(x * 900f + 700f, 200f),
        )
    )
}

@Composable
fun SkeletonRow(wide: Boolean, count: Int = 6) {
    val tv = LocalIsTv.current
    val w = cardWidth(wide, tv)
    Column(Modifier.padding(vertical = 10.dp)) {
        Box(Modifier.padding(start = if (tv) 48.dp else 20.dp, bottom = 12.dp).width(160.dp).height(20.dp).shimmer(RoundedCornerShape(8.dp)))
        Row(Modifier.padding(horizontal = if (tv) 48.dp else 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(count) {
                Column {
                    Box(Modifier.width(w).aspectRatio(if (wide) 16f / 9f else 2f / 3f).shimmer())
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.width(w * 0.7f).height(12.dp).shimmer(RoundedCornerShape(6.dp)))
                }
            }
        }
    }
}

// --- Fout / leeg --------------------------------------------------------------------------

@Composable
fun ErrorState(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Offline (server onbereikbaar): rustige tekst + route naar Downloads; weer online = vanzelf opnieuw laden
        val offline by nl.haidonovan.haimedia.download.Connectivity.offline.collectAsState()
        val wasOffline = remember { booleanArrayOf(false) }
        LaunchedEffect(offline) {
            if (offline) wasOffline[0] = true
            else if (wasOffline[0]) { wasOffline[0] = false; onRetry() }
        }
        Icon(Icons.Filled.CloudOff, null, Modifier.size(52.dp), tint = HaiColors.Nevel)
        if (offline) {
            Text(tr("Offline", "Offline"), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(tr("Je downloads kun je gewoon kijken. Zodra er weer verbinding is, laadt dit vanzelf.", "You can still watch your downloads. This reloads by itself once you're back online."),
                style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel, textAlign = TextAlign.Center)
            // De offline-banner onderin heeft al de knop naar Downloads
            PillButton(tr("Opnieuw proberen", "Try again"), onRetry, icon = Icons.Filled.Refresh, style = PillStyle.Tonal)
            return@Column
        }
        Text(tr("Geen verbinding met de diepte", "Can't reach the depths"), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel, textAlign = TextAlign.Center)
        PillButton(tr("Opnieuw proberen", "Try again"), onRetry, icon = Icons.Filled.Refresh, style = PillStyle.Accent)
    }
}

@Composable
fun FullScreenError(message: String, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ErrorState(message, onRetry) }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = HaiColors.Nevel)
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        text?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel, textAlign = TextAlign.Center) }
    }
}

/** Lege rij: een rustige regel tekst in plaats van niets. */
@Composable
fun EmptyRowHint(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel,
        modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth()
            .background(HaiColors.Diep.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
            .padding(horizontal = 18.dp, vertical = 18.dp),
    )
}

// --- Avatar & profielchip -----------------------------------------------------------------

/** Gebruikersfoto; zonder foto de eerste letter op Diep2 met een Biolicht-ring. */
@Composable
fun Avatar(url: String?, name: String, size: Dp = 36.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(CircleShape).background(HaiColors.Diep2).border(1.5.dp, HaiColors.Biolicht.copy(alpha = 0.7f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(name.take(1).uppercase(), color = HaiColors.Schuim, style = MaterialTheme.typography.titleMedium)
        if (url != null) NetImage(url, Modifier.matchParentSize(), contentDescription = null)
    }
}

/** Profielchip rechtsboven ("◐ Hai"): tik → Ik. */
@Composable
fun ProfileChip(url: String?, name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick, shape = CircleShape, color = HaiColors.Abyss.copy(alpha = 0.5f), contentColor = HaiColors.Schuim,
        border = BorderStroke(1.dp, HaiColors.Nevel.copy(alpha = 0.4f)), interactionSource = interaction,
        modifier = modifier.focusRing(interaction, CircleShape, 1.05f).semantics { contentDescription = tr("Profiel ${name}, naar Ik", "Profile ${name}, go to Me") },
    ) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(url, name, 26.dp)
            Spacer(Modifier.width(8.dp))
            Text(name.ifBlank { tr("Ik", "Me") }, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

// --- Titels & metadata --------------------------------------------------------------------

/** Titel in Bricolage (Diepte gebruikt bewust geen Jellyfin-logo's: de typografie is de identiteit). */
@Composable
fun DisplayTitle(item: BaseItemDto, modifier: Modifier = Modifier, large: Boolean = true) {
    Text(
        cardTitle(item), style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
        color = HaiColors.Schuim, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = modifier,
    )
}

/** Titellogo als het er is, anders de titel (alleen nog voor de TV-detailpagina gebruikt). */
@Composable
fun TitleLogo(item: BaseItemDto, modifier: Modifier, center: Boolean) {
    val images = LocalImages.current
    val logo = remember(item.id) { images.logo(item) }
    if (logo != null) NetImage(logo, modifier, contentDescription = item.name, contentScale = ContentScale.Fit,
        alignment = if (center) Alignment.Center else Alignment.CenterStart)
    else DisplayTitle(item)
}

/** "2024 · 2 u 46 · ★ 8.2 · Drama" in Nevel, met leeftijdskeuring als chip. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MetaLine(item: BaseItemDto, modifier: Modifier = Modifier, center: Boolean = false, color: Color = HaiColors.Nevel) {
    val parts = buildList {
        cardSubtitle(item)?.takeIf { item.type != BaseItemKind.EPISODE }?.let { add(it) }
        item.runTimeTicks?.takeIf { it > 0 }?.let { add(formatRuntime(it)) }
        item.communityRating?.let { add(Ratings.communityText(it)) }
        item.criticRating?.let { add(Ratings.criticText(it)) }
        item.genres?.take(2)?.takeIf { it.isNotEmpty() }?.let { add(it.joinToString(", ")) }
    }
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp, if (center) Alignment.CenterHorizontally else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(parts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = color)
        item.officialRating?.let { Spacer(Modifier.width(4.dp)); InfoChip(it) }
    }
}

/** 6420000000 ticks → "1 u 47" / "47 min". */
fun formatRuntime(ticks: Long): String = formatMinutes((ticks / 600_000_000L).toInt())

fun formatMinutes(min: Int): String = if (min >= 60) "${min / 60} ${tr("u", "h")} ${"%02d".format(min % 60)}" else "$min min"

fun formatMs(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Standaard-padding onderaan lijsten. */
val ListBottomPadding = PaddingValues(bottom = 32.dp)
