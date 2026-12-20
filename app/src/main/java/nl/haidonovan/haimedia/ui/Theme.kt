package nl.haidonovan.haimedia.ui

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import nl.haidonovan.haimedia.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Huisstijl "Diepte" (zie reports/UI UX identity Hai Media.md, richting B + signaalpad/draaiknop uit C).
 * Diep blauwzwart water; de artwork brengt de kleur. Eén signaalkleur: Biolicht.
 * Oude tokennamen (Accent, Surface, …) blijven bestaan maar wijzen naar het nieuwe palet.
 */
object HaiColors {
    // --- Diepte-palet ---
    val Abyss = Color(0xFF06121A)      // achtergrond
    val Diep = Color(0xFF11252E)       // kaarten, sheets
    val Diep2 = Color(0xFF183340)      // verhoogd oppervlak
    val Schuim = Color(0xFFE6F1F2)     // tekst (16.4:1 op Abyss)
    val Nevel = Color(0xFF8BA3AA)      // secundaire tekst (7.1:1)
    val Biolicht = Color(0xFF4FE0C1)   // signaal: afspelen, focus, voortgang, direct play
    val Koraal = Color(0xFFFF8A7A)     // tweede profielkleur, waarschuwing, transcoderen
    val Getij = Color(0xFF7FA8FF)      // links, tweede accent
    val Waterlijn = Color(0x73E6F1F2)  // onafgespeelde waterlijn (Schuim 45%)

    // --- compatibele namen (bestaande schermen) ---
    val Accent = Biolicht
    val AccentLight = Biolicht
    val BgTop = Color(0xFF0A1B25)
    val Bg = Abyss
    val BgBottom = Color(0xFF040C11)
    val Surface = Diep
    val SurfaceHigh = Diep2
    val SurfaceHighest = Color(0xFF1F404E)
    val Outline = Color(0xFF2A4752)
    val Text = Schuim
    val TextMuted = Nevel
    val Pill = Biolicht
    val Focus = Schuim
    val Star = Color(0xFFF5C518)
    val Played = Biolicht
    val Transcode = Koraal

    /** Achtergrond van schermen: diep water, iets lichter aan het oppervlak. */
    val screenBrush = Brush.verticalGradient(listOf(BgTop, Abyss, BgBottom))
}

/** Lettertypes (gebundeld, SIL OFL 1.1 — licenties in docs/licenses/fonts/). */
@OptIn(ExperimentalTextApi::class)
object HaiFonts {
    private fun vf(res: Int, w: FontWeight) =
        Font(res, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))

    /** Titels en grote cijfers: Bricolage Grotesque. */
    val Display = FontFamily(
        vf(R.font.bricolage_grotesque, FontWeight.Medium),
        vf(R.font.bricolage_grotesque, FontWeight.SemiBold),
        vf(R.font.bricolage_grotesque, FontWeight.Bold),
        vf(R.font.bricolage_grotesque, FontWeight.ExtraBold),
    )
    /** UI en lopende tekst: Atkinson Hyperlegible Next. */
    val Body = FontFamily(
        vf(R.font.atkinson_next, FontWeight.Normal),
        vf(R.font.atkinson_next, FontWeight.Medium),
        vf(R.font.atkinson_next, FontWeight.SemiBold),
        vf(R.font.atkinson_next, FontWeight.Bold),
    )
    /** Tijdcodes, technische info, signaalpad: Atkinson Hyperlegible Mono. */
    val Mono = FontFamily(
        vf(R.font.atkinson_mono, FontWeight.Normal),
        vf(R.font.atkinson_mono, FontWeight.Medium),
        vf(R.font.atkinson_mono, FontWeight.SemiBold),
    )
}

private val colors = darkColorScheme(
    primary = HaiColors.Biolicht,
    onPrimary = HaiColors.Abyss,
    primaryContainer = Color(0xFF0F4A41),
    onPrimaryContainer = Color(0xFFBFF5E8),
    secondary = HaiColors.Getij,
    onSecondary = Color(0xFF0A1A3A),
    secondaryContainer = HaiColors.Diep2,
    onSecondaryContainer = HaiColors.Schuim,
    tertiary = HaiColors.Koraal,
    background = HaiColors.Abyss,
    onBackground = HaiColors.Schuim,
    surface = HaiColors.Diep,
    onSurface = HaiColors.Schuim,
    surfaceVariant = HaiColors.Diep2,
    onSurfaceVariant = HaiColors.Nevel,
    surfaceContainerLowest = HaiColors.BgBottom,
    surfaceContainerLow = HaiColors.Abyss,
    surfaceContainer = HaiColors.Diep,
    surfaceContainerHigh = HaiColors.Diep2,
    surfaceContainerHighest = HaiColors.SurfaceHighest,
    outline = HaiColors.Outline,
    outlineVariant = Color(0xFF1C3540),
    error = HaiColors.Koraal,
    scrim = Color(0xCC02080C),
)

private fun style(family: FontFamily, size: Int, line: Int, weight: FontWeight, spacing: Double = 0.0) =
    TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp)

private val typography = Typography(
    displayLarge = style(HaiFonts.Display, 52, 56, FontWeight.ExtraBold, -1.2),
    displayMedium = style(HaiFonts.Display, 42, 46, FontWeight.ExtraBold, -1.0),
    displaySmall = style(HaiFonts.Display, 34, 38, FontWeight.ExtraBold, -0.6),
    headlineLarge = style(HaiFonts.Display, 30, 34, FontWeight.ExtraBold, -0.5),
    headlineMedium = style(HaiFonts.Display, 26, 30, FontWeight.Bold, -0.4),
    headlineSmall = style(HaiFonts.Display, 22, 26, FontWeight.Bold, -0.2),
    titleLarge = style(HaiFonts.Display, 20, 24, FontWeight.Bold, -0.1),
    titleMedium = style(HaiFonts.Display, 17, 22, FontWeight.SemiBold),
    titleSmall = style(HaiFonts.Body, 15, 20, FontWeight.SemiBold),
    bodyLarge = style(HaiFonts.Body, 16, 24, FontWeight.Normal),
    bodyMedium = style(HaiFonts.Body, 14, 20, FontWeight.Normal),
    bodySmall = style(HaiFonts.Body, 12, 16, FontWeight.Normal, 0.1),
    labelLarge = style(HaiFonts.Body, 14, 20, FontWeight.SemiBold, 0.1),
    labelMedium = style(HaiFonts.Body, 12, 16, FontWeight.Medium, 0.2),
    labelSmall = style(HaiFonts.Mono, 11, 14, FontWeight.Medium, 0.4),
)

/** Zachte, ruime hoeken (Diepte): kaarten 20–28 dp, posters 16 dp. */
private val shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** true op Android TV (leanback); bepaalt rail vs. lade, kaartmaten en focus-gedrag. */
val LocalIsTv = staticCompositionLocalOf { false }

/** Ingelogd als Jellyfin-beheerder (toont beheeracties, bv. op de detailpagina). */
val LocalIsAdmin = androidx.compose.runtime.compositionLocalOf { false }

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HaiMediaTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val tv = remember { ctx.isTv() }
    CompositionLocalProvider(LocalIsTv provides tv) {
        MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes) {
            // Standaard tekstkleur licht, ook voor tekst die niet in een Surface staat.
            // TV: Material-knoppen, menu's en dialogen zonder eigen focusRing krijgen een duidelijke Biolicht-focuslaag
            // (standaard is die ~10 % en op een tv onzichtbaar), zodat je overal ziet waar de D-pad-focus staat.
            CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides colors.onBackground,
                androidx.compose.material3.LocalRippleConfiguration provides if (tv) TvRipple else androidx.compose.material3.LocalRippleConfiguration.current,
                content = content,
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
private val TvRipple = androidx.compose.material3.RippleConfiguration(
    color = HaiColors.Biolicht,
    rippleAlpha = androidx.compose.material.ripple.RippleAlpha(draggedAlpha = 0.16f, focusedAlpha = 0.30f, hoveredAlpha = 0.08f, pressedAlpha = 0.20f),
)

fun Context.isTv(): Boolean = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
