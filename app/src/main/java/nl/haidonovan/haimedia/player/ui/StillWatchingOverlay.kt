package nl.haidonovan.haimedia.player.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nl.haidonovan.haimedia.player.osd.StillWatchingTracker
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.spoilerSafeLine
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle

/**
 * "Ben je nog aan het kijken?" — rustige Diepte-laag over het gepauzeerde beeld. "Ja, verder kijken"
 * (Biolicht) krijgt de focus. Zonder antwoord na een minuut dimt de laag het scherm bijna helemaal;
 * de speler blijft gepauzeerd (het scherm mag dan ook uit, want er wordt niet afgespeeld).
 */
@Composable
internal fun StillWatchingOverlay(state: PlayerUiState, actions: PlayerActions) {
    val askedAt = state.stillWatchingAskedAt ?: return
    val dimmed = StillWatchingTracker.dimmed(state.nowMs, askedAt)
    val scrim by animateColorAsState(if (dimmed) Color(0xF5000000) else Color(0xCC02080C), tween(1_500), label = "nogkijken-dim")
    val contentAlpha by animateFloatAsState(if (dimmed) 0.35f else 1f, tween(1_500), label = "nogkijken-alpha")
    val yes = remember { FocusRequester() }
    LaunchedEffect(askedAt) { runCatching { yes.requestFocus() } }
    Box(
        Modifier
            .fillMaxSize()
            .background(scrim)
            // Alle aanrakingen opvangen: tikken naast de knoppen doet niets (en start niet per ongeluk)
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.alpha(contentAlpha).widthIn(max = 520.dp).padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            androidx.compose.material3.Text(
                tr("Ben je nog aan het kijken?", "Are you still watching?"),
                style = OsdText.title.copy(fontSize = 30.sp, lineHeight = 34.sp),
                textAlign = TextAlign.Center,
            )
            val next = state.meta?.nextEpisode
            androidx.compose.material3.Text(
                if (next != null) tr("Volgende: ${next.spoilerSafeLine()}", "Next: ${next.spoilerSafeLine()}") else tr("Het afspelen is gepauzeerd.", "Playback is paused."),
                style = OsdText.sub,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 14.dp)) {
                PillButton(tr("Ja, verder kijken", "Yes, keep watching"), { actions.stillWatchingContinue() }, Modifier.focusRequester(yes), style = PillStyle.Accent)
                PillButton(tr("Stoppen", "Stop"), { actions.stillWatchingStop() }, style = PillStyle.Tonal)
            }
        }
    }
}
