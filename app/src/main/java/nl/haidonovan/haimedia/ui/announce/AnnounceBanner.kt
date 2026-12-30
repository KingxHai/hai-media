package nl.haidonovan.haimedia.ui.announce

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.HaiMediaApp
import nl.haidonovan.haimedia.data.Announcement
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.focusRing

internal val StickyColor = Color(0xFFF5B94A)

/** Mededelingen van de beheerder, bovenaan de home. Ververst bij terugkeer in de app en elke 10 minuten. */
@Composable
fun AnnounceBanner(side: Dp, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as HaiMediaApp
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf(last.orEmpty()) }
    val tv = nl.haidonovan.haimedia.ui.LocalIsTv.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                app.announcements.mine()?.let { m ->
                    items = m.items.orEmpty(); last = items
                    AnnounceWatch.shown(ctx, m)   // al in beeld: geen melding meer
                }
                delay(10 * 60_000L)
            }
        }
    }
    if (items.isEmpty()) return
    Column(modifier.fillMaxWidth().padding(start = side, end = side, top = 6.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { a ->
            AnnounceCard(a, onClose = if (a.sticky) null else ({
                // De knop verdwijnt: focus eerst naar wat eronder staat, anders springt hij op tv naar het menu
                if (tv) focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                items = items.filter { it.id != a.id }; last = items
                scope.launch { app.announcements.close(a.id) }
            }))
        }
    }
}

/** Laatst opgehaald: terug naar de home toont hem meteen, zonder dat de pagina verspringt. */
private var last: List<Announcement>? = null

@Composable
internal fun AnnounceCard(a: Announcement, onClose: (() -> Unit)?) {
    val shape = RoundedCornerShape(18.dp)
    val color = if (a.sticky) StickyColor else HaiColors.Biolicht
    Row(Modifier.fillMaxWidth().background(HaiColors.Diep, shape).border(1.dp, color.copy(alpha = 0.7f), shape).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Campaign, null, Modifier.size(24.dp), tint = color)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (a.title.isNotBlank()) Text(a.title, style = MaterialTheme.typography.titleSmall, color = HaiColors.Schuim)
            if (a.text.isNotBlank()) Text(a.text, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Schuim.copy(alpha = 0.88f))
        }
        if (onClose != null) {
            val interaction = remember { MutableInteractionSource() }
            IconButton(onClick = onClose, interactionSource = interaction, modifier = Modifier.focusRing(interaction, CircleShape, 1.08f)) {
                Icon(Icons.Filled.Close, tr("Mededeling sluiten", "Close announcement"), tint = HaiColors.Nevel)
            }
        }
    }
}
