package nl.haidonovan.haimedia.ui.admin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.AdminRepository
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.HaiTextField
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.SessionInfoDto

/*
 * Per-session actions for admins (home "Now playing" list and Admin → Now playing): a remote control, a message with a
 * title, and transcode info. Same look as the rest of Hai Media.
 */

private enum class SessionDialog { REMOTE, MESSAGE, INFO }

/** The three action buttons for a playing session; each opens its dialog. */
@Composable
fun SessionActions(x: SessionInfoDto, repo: AdminRepository, modifier: Modifier = Modifier, compact: Boolean = false) {
    var open by remember { mutableStateOf<SessionDialog?>(null) }
    val size = if (compact) 32.dp else 40.dp
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 4.dp)) {
        if (x.supportsMediaControl) ActionIcon(Icons.Filled.SettingsRemote, tr("Afstandsbediening", "Remote control"), size) { open = SessionDialog.REMOTE }
        ActionIcon(Icons.AutoMirrored.Filled.Chat, tr("Bericht sturen", "Send message"), size) { open = SessionDialog.MESSAGE }
        ActionIcon(Icons.Filled.Info, tr("Transcode-info", "Transcode info"), size, tint = if (x.playState?.playMethod == PlayMethod.TRANSCODE) HaiColors.Koraal else HaiColors.Nevel) { open = SessionDialog.INFO }
    }
    when (open) {
        SessionDialog.REMOTE -> RemoteDialog(x, repo) { open = null }
        SessionDialog.MESSAGE -> MessageWithTitleDialog(x, repo) { open = null }
        SessionDialog.INFO -> TranscodeInfoDialog(x) { open = null }
        null -> {}
    }
}

@Composable
private fun ActionIcon(icon: ImageVector, desc: String, size: androidx.compose.ui.unit.Dp, tint: androidx.compose.ui.graphics.Color = HaiColors.Biolicht, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(size)) { Icon(icon, desc, tint = tint, modifier = Modifier.size(size * 0.55f)) }
}

private fun title(x: SessionInfoDto): Pair<String, String?> {
    val item = x.nowPlayingItem
    val episode = item?.type == BaseItemKind.EPISODE
    return if (episode) item?.seriesName.orEmpty() to listOfNotNull(item?.name, item?.parentIndexNumber?.let { s -> item.indexNumber?.let { "S${s}E$it" } }).joinToString(" · ")
    else item?.name.orEmpty() to null
}

/** Remote control: seek, previous / stop / play-pause / next, volume. Follows the session every 2 s while open. */
@Composable
private fun RemoteDialog(start: SessionInfoDto, repo: AdminRepository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val id = start.id.orEmpty()
    var x by remember { mutableStateOf(start) }
    var seeking by remember { mutableStateOf<Float?>(null) }
    var volume by remember { mutableStateOf<Float?>(null) }
    var gone by remember { mutableStateOf(false) }
    LaunchedEffect(id) {
        while (true) {
            delay(2_000)
            val fresh = runCatching { repo.session(id) }.getOrNull()
            if (fresh?.nowPlayingItem == null) gone = true else { gone = false; x = fresh }
        }
    }
    fun cmd(c: PlaystateCommand) = scope.launch { runCatching { repo.playstate(id, c) }; delay(600); runCatching { repo.session(id) }.getOrNull()?.let { x = it } }
    val ps = x.playState
    val total = x.nowPlayingItem?.runTimeTicks ?: 0L
    val pos = ps?.positionTicks ?: 0L
    val paused = ps?.isPaused == true
    val (main, sub) = title(x)
    val sliderColors = SliderDefaults.colors(thumbColor = HaiColors.Biolicht, activeTrackColor = HaiColors.Biolicht, inactiveTrackColor = HaiColors.Nevel.copy(alpha = 0.3f))
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = HaiColors.Diep2,
        icon = { Icon(Icons.Filled.SettingsRemote, null, tint = HaiColors.Biolicht) },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(tr("Afstandsbediening", "Remote control"))
                Text(listOfNotNull(x.userName, x.client, x.deviceName).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(main, style = MaterialTheme.typography.labelLarge, color = HaiColors.Biolicht, maxLines = 1, overflow = TextOverflow.Ellipsis)
                sub?.let { Text(it, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (gone) Text(tr("Afspelen is gestopt.", "Playback has stopped."), color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                if (total > 0) {
                    Spacer(Modifier.height(10.dp))
                    val frac = seeking ?: (pos.toFloat() / total).coerceIn(0f, 1f)
                    Slider(frac, { seeking = it }, onValueChangeFinished = {
                        val f = seeking ?: return@Slider
                        scope.launch { runCatching { repo.seek(id, (f * total).toLong()) }; delay(800); seeking = null; runCatching { repo.session(id) }.getOrNull()?.let { x = it } }
                    }, colors = sliderColors, enabled = x.supportsMediaControl && !gone)
                    Row(Modifier.fillMaxWidth()) {
                        Text(Admin.clock((frac * total).toLong()), style = mono(11), color = HaiColors.Nevel, modifier = Modifier.weight(1f))
                        Text(Admin.clock(total), style = mono(11), color = HaiColors.Nevel)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { cmd(PlaystateCommand.PREVIOUS_TRACK) }, enabled = !gone) { Icon(Icons.Filled.SkipPrevious, tr("Vorige", "Previous"), tint = HaiColors.Schuim) }
                    IconButton(onClick = { cmd(PlaystateCommand.STOP) }, enabled = !gone) { Icon(Icons.Filled.Stop, tr("Stoppen", "Stop"), tint = HaiColors.Schuim) }
                    FilledIconButton(onClick = { cmd(if (paused) PlaystateCommand.UNPAUSE else PlaystateCommand.PAUSE) }, enabled = !gone, modifier = Modifier.size(60.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = HaiColors.Biolicht, contentColor = HaiColors.Abyss)) {
                        Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, if (paused) tr("Afspelen", "Play") else tr("Pauzeren", "Pause"), modifier = Modifier.size(32.dp))
                    }
                    IconButton(onClick = { cmd(PlaystateCommand.NEXT_TRACK) }, enabled = !gone) { Icon(Icons.Filled.SkipNext, tr("Volgende", "Next"), tint = HaiColors.Schuim) }
                }
                ps?.volumeLevel?.let { level ->
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, tr("Volume", "Volume"), tint = HaiColors.Schuim)
                        val v = volume ?: (level / 100f)
                        Slider(v, { volume = it }, onValueChangeFinished = {
                            val f = volume ?: return@Slider
                            scope.launch { runCatching { repo.setVolume(id, (f * 100).toInt()) }; delay(800); volume = null; runCatching { repo.session(id) }.getOrNull()?.let { x = it } }
                        }, colors = sliderColors, modifier = Modifier.weight(1f).padding(horizontal = 8.dp), enabled = !gone)
                        Text("${(v * 100).toInt()}%", style = mono(11), color = HaiColors.Nevel, modifier = Modifier.width(40.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Sluiten", "Close"), color = HaiColors.Biolicht) } },
    )
}

/** A message with a title; shows briefly on their screen. */
@Composable
private fun MessageWithTitleDialog(x: SessionInfoDto, repo: AdminRepository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var head by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = HaiColors.Diep2,
        title = { Text(tr("Bericht sturen", "Send message")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Aan: ${x.userName.orEmpty()} · verschijnt even in beeld op ${x.deviceName ?: "hun apparaat"}", "To: ${x.userName.orEmpty()} · shows briefly on ${x.deviceName ?: "their device"}"),
                    style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                HaiTextField(head, { head = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(tr("Titel (optioneel)", "Title (optional)")) }, singleLine = true)
                HaiTextField(text, { text = it.take(200) }, Modifier.fillMaxWidth().height(110.dp), label = { Text(tr("Bericht", "Message")) }, singleLine = false)
                if (failed) Text(tr("Versturen mislukt", "Couldn't send"), color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank() && !busy, onClick = {
                busy = true; failed = false
                scope.launch { val ok = runCatching { repo.sendMessage(x.id.orEmpty(), text.trim(), head.trim()) }.isSuccess; busy = false; if (ok) onDismiss() else failed = true }
            }) { Text(tr("Versturen", "Send")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuleren", "Cancel")) } },
    )
}

/** How it plays: method, why it transcodes (plain words) and the technical details. */
@Composable
private fun TranscodeInfoDialog(x: SessionInfoDto, onDismiss: () -> Unit) {
    val ps = x.playState
    val tc = x.transcodingInfo
    val item = x.nowPlayingItem
    val transcoding = ps?.playMethod == PlayMethod.TRANSCODE
    val video = item?.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO }
    val audio = item?.mediaStreams?.firstOrNull { it.type == MediaStreamType.AUDIO }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = HaiColors.Diep2,
        icon = { Icon(Icons.Filled.Info, null, tint = if (transcoding) HaiColors.Koraal else HaiColors.Biolicht) },
        title = { Text(tr("Hoe het afspeelt", "How it plays")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InfoBlock(tr("Afspeelwijze", "Playback method")) {
                    Text(Admin.methodLabel(ps?.playMethod, tc?.isVideoDirect), style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (transcoding) HaiColors.Koraal else HaiColors.Biolicht)
                    tc?.completionPercentage?.let { Text(tr("Transcode klaar: ${it.toInt()}%", "Transcode done: ${it.toInt()}%"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel) }
                }
                InfoBlock(tr("Wat er speelt", "What's playing")) {
                    val (main, sub) = title(x)
                    Line(main); sub?.let { Line(it) }
                    Line(listOfNotNull(x.userName, x.client, x.deviceName).joinToString(" · "))
                }
                tc?.transcodeReasons?.takeIf { it.isNotEmpty() }?.let { reasons ->
                    InfoBlock(tr("Waarom het transcodeert", "Why it transcodes")) { reasons.forEach { Line("• " + Admin.reason(it)) } }
                }
                InfoBlock(tr("Technisch", "Technical")) {
                    val src = listOfNotNull(video?.codec?.uppercase(), Admin.resolution(video?.width, video?.height), audio?.codec?.uppercase(), item?.container).joinToString(" · ")
                    if (src.isNotBlank()) Line(tr("Bron: $src", "Source: $src"))
                    if (tc != null) {
                        Line(tr("Naar: ", "To: ") + listOfNotNull(tc.videoCodec?.uppercase(), Admin.resolution(tc.width, tc.height), tc.audioCodec?.uppercase(), tc.container).joinToString(" · "))
                        Admin.mbps(tc.bitrate)?.let { Line(tr("Bitrate: $it", "Bitrate: $it")) }
                        tc.audioChannels?.let { Line(tr("Audiokanalen: $it", "Audio channels: $it")) }
                        tc.framerate?.let { Line(tr("Beeldsnelheid: ${"%.0f".format(it)} fps", "Frame rate: ${"%.0f".format(it)} fps")) }
                        tc.hardwareAccelerationType?.takeIf { it.name != "NONE" }?.let { Line(tr("Hardwareversnelling: ${it.name.lowercase()}", "Hardware acceleration: ${it.name.lowercase()}")) }
                    } else Line(tr("Geen transcode: het bestand gaat zoals het is naar het apparaat.", "No transcode: the file goes to the device as it is."))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK", color = HaiColors.Biolicht) } },
    )
}

@Composable
private fun InfoBlock(label: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().background(HaiColors.Diep, RoundedCornerShape(14.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label.uppercase(), style = mono(10), color = HaiColors.Biolicht)
        content()
    }
}

@Composable
private fun Line(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Schuim)
