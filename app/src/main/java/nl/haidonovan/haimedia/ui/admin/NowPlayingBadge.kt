package nl.haidonovan.haimedia.ui.admin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import nl.haidonovan.haimedia.HaiMediaApp
import nl.haidonovan.haimedia.data.AdminRepository
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.Avatar
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.LocalImages
import nl.haidonovan.haimedia.ui.NetImage
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SessionInfoDto

/**
 * Home header, admins only: a small ▶ with how many people are watching right now. Tapping it opens a quick list of
 * who watches what; "All in Admin" opens Me → Admin → Now playing. Refreshes every 20 s while the screen is in front
 * (every 5 s while the list is open) and hides when nobody is watching.
 */
@Composable
fun NowPlayingBadge(onOpenAdmin: () -> Unit, modifier: Modifier = Modifier) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as HaiMediaApp
    val repo = remember { AdminRepository(app.jellyfin) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var playing by remember { mutableStateOf<List<SessionInfoDto>>(emptyList()) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(open) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                runCatching { repo.sessions() }.onSuccess { list -> playing = list.filter { it.nowPlayingItem != null } }
                delay(if (open) 5_000 else 20_000)
            }
        }
    }
    if (playing.isEmpty() && !open) return
    Box(modifier) {
        Surface(
            onClick = { open = true }, shape = CircleShape, color = HaiColors.Biolicht.copy(alpha = 0.16f), contentColor = HaiColors.Biolicht,
            border = BorderStroke(1.dp, HaiColors.Biolicht.copy(alpha = 0.55f)),
            modifier = Modifier.semantics {
                contentDescription = tr("${playing.size} ${if (playing.size == 1) "persoon kijkt" else "mensen kijken"} nu", "${playing.size} ${if (playing.size == 1) "person is" else "people are"} watching now")
            },
        ) {
            Row(Modifier.padding(start = 8.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp))
                Spacer(Modifier.width(3.dp))
                Text("${playing.size}", style = mono(12).copy(fontWeight = FontWeight.Bold))
            }
        }
        DropdownMenu(
            expanded = open, onDismissRequest = { open = false }, shape = RoundedCornerShape(18.dp),
            containerColor = HaiColors.Diep, border = BorderStroke(1.dp, HaiColors.Nevel.copy(alpha = 0.3f)),
            modifier = Modifier.widthIn(min = 280.dp, max = 360.dp),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tr("NU BEZIG", "NOW PLAYING"), style = mono(11), color = HaiColors.Biolicht)
                if (playing.isEmpty()) Text(tr("Niemand kijkt nu", "Nobody is watching"), style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
                playing.forEach { QuickSession(it); SessionActions(it, repo, Modifier.align(Alignment.End), compact = true) }
                TextButton(onClick = { open = false; onOpenAdmin() }, modifier = Modifier.align(Alignment.End)) {
                    Text(tr("Alles in beheer", "All in Admin"), color = HaiColors.Biolicht)
                }
            }
        }
    }
}

@Composable
private fun QuickSession(x: SessionInfoDto) {
    val images = LocalImages.current
    val item = x.nowPlayingItem ?: return
    val ps = x.playState
    val episode = item.type == BaseItemKind.EPISODE
    val poster = remember(item.id) {
        if (episode && item.seriesId != null && item.seriesPrimaryImageTag != null) images.item(item.seriesId!!, ImageType.PRIMARY, item.seriesPrimaryImageTag, maxHeight = 200)
        else images.poster(item, 200)
    }
    val transcoding = ps?.playMethod == PlayMethod.TRANSCODE
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(42.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(HaiColors.Diep2)) {
            NetImage(poster, Modifier.fillMaxSize())
        }
        Column(Modifier.padding(start = 12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val paused = ps?.isPaused == true
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(x.userId?.let { images.user(it.toString(), x.userPrimaryImageTag) }, x.userName.orEmpty(), 18.dp)
                Text(x.userName.orEmpty(), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 6.dp).weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // Playing / paused, like a small status pill
                Row(
                    Modifier.background(if (paused) HaiColors.Nevel.copy(alpha = 0.18f) else HaiColors.Biolicht.copy(alpha = 0.18f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (paused) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(12.dp), tint = if (paused) HaiColors.Nevel else HaiColors.Biolicht)
                    Text(if (paused) tr("GEPAUZEERD", "PAUSED") else tr("SPEELT", "PLAYING"), style = mono(9).copy(fontWeight = FontWeight.Bold),
                        color = if (paused) HaiColors.Nevel else HaiColors.Biolicht, modifier = Modifier.padding(start = 3.dp))
                }
            }
            Text(if (episode) item.seriesName.orEmpty() else item.name.orEmpty(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (episode) Text(
                listOfNotNull(item.parentIndexNumber?.let { s -> item.indexNumber?.let { "S${s}E$it" } }, item.name).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val total = item.runTimeTicks ?: 0L
            val pos = ps?.positionTicks ?: 0L
            if (total > 0) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Bar((pos.toFloat() / total).coerceIn(0f, 1f)) }
                Text("${Admin.clock(pos)} / ${Admin.clock(total)}", style = mono(10), color = HaiColors.Nevel, modifier = Modifier.padding(start = 8.dp))
            }
            Text(
                listOfNotNull(if (transcoding) tr("Transcode", "Transcode") else tr("Direct", "Direct"), x.client, x.deviceName).joinToString(" · "),
                style = mono(10), color = if (transcoding) HaiColors.Koraal else HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
