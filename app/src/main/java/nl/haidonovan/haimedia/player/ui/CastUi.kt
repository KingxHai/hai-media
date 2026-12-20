package nl.haidonovan.haimedia.player.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.cast.MediaRouteButton
import androidx.media3.common.util.UnstableApi
import nl.haidonovan.haimedia.ui.HaiColors

/**
 * Cast-knop in de OSD (Media3's Compose-MediaRouteButton: kiezer- en bedieningsdialoog van Google), rond en
 * getint zoals de andere OSD-knoppen. Alleen tonen als Cast beschikbaar is ([PlayerUiState.castAvailable]).
 */
@OptIn(UnstableApi::class)
@Composable
internal fun CastButton(casting: Boolean, modifier: Modifier = Modifier) {
    val tint = if (casting) HaiColors.Biolicht else HaiColors.Schuim
    Box(
        modifier.size(44.dp).clip(CircleShape)
            .background(if (casting) HaiColors.Biolicht.copy(alpha = 0.18f) else Color(0x3306121A)),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides tint) {
            MediaRouteButton(Modifier.size(44.dp))
        }
    }
}

/**
 * Rustige laag over het (lege) videovlak tijdens het casten: donker, cast-icoon en de naam van het toestel.
 * De OSD ligt erboven en blijft bruikbaar.
 */
@Composable
internal fun CastingOverlay(device: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(HaiColors.Abyss), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.CastConnected, contentDescription = null, tint = HaiColors.Biolicht, modifier = Modifier.size(64.dp))
            Text(
                tr("Casten naar $device", "Casting to $device"),
                style = OsdText.title, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp),
            )
            Text(tr("Bedien het afspelen hier of met je tv", "Control playback here or with your TV"), style = OsdText.sub, textAlign = TextAlign.Center)
        }
    }
}
