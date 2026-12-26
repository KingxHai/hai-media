package nl.haidonovan.haimedia.ui.admin

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.AdminRepository
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.HaiTextField
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.SelectPill
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.RemoteImageInfo
import org.jellyfin.sdk.model.api.RemoteSearchResult
import org.jellyfin.sdk.model.api.UserDto
import org.jellyfin.sdk.model.api.VirtualFolderInfo
import java.util.UUID

// --- Meldingen (Server-tabblad) -----------------------------------------------------------

@Composable
internal fun AlertSettings() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val on by AdminWatch.enabled(ctx).collectAsState(initial = emptySet())
    var pending by remember { mutableStateOf<AdminAlert?>(null) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val a = pending; pending = null
        if (ok && a != null) scope.launch { AdminWatch.set(ctx, a, true) }
    }
    Label(tr("MELDINGEN", "NOTIFICATIONS"))
    Card {
        Text(tr("De app kijkt elk kwartier even mee en stuurt een melding.", "The app checks every 15 minutes and sends a notification."),
            style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
        AdminAlert.entries.forEach { a ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.label, style = MaterialTheme.typography.titleSmall)
                    Text(a.sub, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                }
                Switch(a in on, { v ->
                    if (v && !AdminWatch.canNotify(ctx) && Build.VERSION.SDK_INT >= 33) { pending = a; ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
                    else scope.launch { AdminWatch.set(ctx, a, v) }
                }, colors = SwitchDefaults.colors(checkedTrackColor = HaiColors.Biolicht, checkedThumbColor = HaiColors.Abyss))
            }
        }
        if (on.isNotEmpty()) TextButton(onClick = { AdminWatch.checkNow(ctx) }) { Text(tr("Nu controleren", "Check now")) }
        if (on.isNotEmpty() && !AdminWatch.canNotify(ctx)) Notice(tr("Meldingen staan uit voor Hai Media in de Android-instellingen", "Notifications are off for Hai Media in Android settings"))
    }
}

// --- Titel beheren (detailpagina) ----------------------------------------------------------

private enum class ItemStep { MENU, IDENTIFY, POSTER, BACKDROP }

/** Beheeracties voor één titel: metadata vernieuwen, opnieuw identificeren, beelden kiezen, verwijderen. */
@Composable
fun AdminItemDialog(item: BaseItemDto, repo: AdminRepository, onDismiss: () -> Unit, onChanged: () -> Unit, onDeleted: () -> Unit) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(ItemStep.MENU) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val canIdentify = item.type == BaseItemKind.MOVIE || item.type == BaseItemKind.SERIES
    fun run(done: String, block: suspend () -> Unit) {
        busy = true; msg = null
        scope.launch {
            val r = runCatching { block() }
            busy = false
            msg = r.fold({ done }, { tr("Mislukt: ", "Failed: ") + (it.message ?: it.javaClass.simpleName) })
            if (r.isSuccess) onChanged()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = HaiColors.Diep2,
        title = {
            Text(when (step) {
                ItemStep.MENU -> tr("Beheer · ", "Admin · ") + item.name.orEmpty()
                ItemStep.IDENTIFY -> tr("Opnieuw identificeren", "Identify again")
                ItemStep.POSTER -> tr("Poster kiezen", "Choose poster")
                ItemStep.BACKDROP -> tr("Achtergrond kiezen", "Choose backdrop")
            }, maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        text = {
            Column(Modifier.heightIn(max = 520.dp)) {
                when (step) {
                    ItemStep.MENU -> Column(Modifier.verticalScroll(rememberScrollState())) {
                        MenuRow(tr("Ontbrekende metadata ophalen", "Fetch missing metadata"), tr("Vult aan wat leeg is", "Fills in what's empty")) {
                            run(tr("Bezig met vernieuwen…", "Refreshing…")) { repo.refreshItem(item.id, replaceAll = false) }
                        }
                        MenuRow(tr("Alle metadata vervangen", "Replace all metadata"), tr("Haalt alles opnieuw op, ook beelden", "Fetches everything again, images too")) {
                            run(tr("Bezig met vervangen…", "Replacing…")) { repo.refreshItem(item.id, replaceAll = true) }
                        }
                        if (canIdentify) MenuRow(tr("Opnieuw identificeren", "Identify again"), tr("Als de verkeerde titel is herkend", "When the wrong title was matched")) { step = ItemStep.IDENTIFY }
                        MenuRow(tr("Poster kiezen", "Choose poster"), null) { step = ItemStep.POSTER }
                        MenuRow(tr("Achtergrond kiezen", "Choose backdrop"), null) { step = ItemStep.BACKDROP }
                        MenuRow(tr("Verwijderen uit de bibliotheek", "Delete from library"), tr("Verwijdert ook het bestand van de server", "Also deletes the file from the server"), danger = true) { confirmDelete = true }
                    }
                    ItemStep.IDENTIFY -> IdentifyPane(item, repo) { r -> run(tr("Gekoppeld aan ${r.name}", "Matched to ${r.name}")) { repo.applyIdentify(item.id, r) }; step = ItemStep.MENU }
                    ItemStep.POSTER, ItemStep.BACKDROP -> ImagePane(item, repo, if (step == ItemStep.POSTER) ImageType.PRIMARY else ImageType.BACKDROP) { url ->
                        val t = if (step == ItemStep.POSTER) ImageType.PRIMARY else ImageType.BACKDROP
                        run(tr("Beeld aangepast", "Image updated")) { repo.setRemoteImage(item.id, t, url) }; step = ItemStep.MENU
                    }
                }
                if (busy) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp, color = HaiColors.Biolicht)
                    Text(tr("  Even geduld…", "  Hang on…"), style = MaterialTheme.typography.bodySmall)
                }
                msg?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.startsWith(tr("Mislukt", "Failed"))) HaiColors.Koraal else HaiColors.Biolicht, modifier = Modifier.padding(top = 10.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = { if (step == ItemStep.MENU) onDismiss() else step = ItemStep.MENU }) { Text(if (step == ItemStep.MENU) tr("Sluiten", "Close") else tr("Terug", "Back")) } },
    )
    if (confirmDelete) DeleteTitleFlow(item, repo, onClose = { confirmDelete = false }, onDeleted = onDeleted,
        onFailed = { msg = it }, onBusy = { busy = it })
}

/**
 * Een titel verwijderen: twee keer bevestigen, en bij een film of serie met Jellyseerr-koppeling ook uit
 * Radarr/Sonarr halen (anders downloaden die hem opnieuw). [onClose] komt altijd aan het eind, ook na afbreken.
 */
@Composable
fun DeleteTitleFlow(
    item: BaseItemDto, repo: AdminRepository, onClose: () -> Unit, onDeleted: () -> Unit,
    onFailed: (String) -> Unit = {}, onBusy: (Boolean) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var step by remember(item.id) { mutableStateOf(1) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as nl.haidonovan.haimedia.HaiMediaApp
    val seerrLinked by app.seerr.link.collectAsState(initial = null)
    val tmdb = item.providerIds?.entries?.firstOrNull { it.key.equals("Tmdb", true) }?.value?.toIntOrNull()
    val seerrType = when (item.type) { BaseItemKind.MOVIE -> nl.haidonovan.haimedia.data.SeerrMediaType.MOVIE; BaseItemKind.SERIES -> nl.haidonovan.haimedia.data.SeerrMediaType.TV; else -> null }
    val canArr = seerrLinked?.linked == true && tmdb != null && seerrType != null
    var alsoArr by remember { mutableStateOf(true) }
    if (step == 1) Confirm(tr("${item.name} verwijderen?", "Delete ${item.name}?"),
        tr("De titel en het bestand worden van de server verwijderd. Dit kan niet ongedaan worden gemaakt.", "The title and its file are deleted from the server. This can't be undone."),
        tr("Doorgaan", "Continue"), onDismiss = { if (step == 1) onClose() },
        extra = if (!canArr) null else ({
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(10.dp)).clickable { alsoArr = !alsoArr }, verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(alsoArr, { alsoArr = it })
                Column {
                    Text(tr("Ook uit Radarr/Sonarr halen", "Also remove from Radarr/Sonarr"), style = MaterialTheme.typography.titleSmall)
                    Text(tr("Via Jellyseerr, zodat het niet opnieuw gedownload wordt", "Through Jellyseerr, so it isn't downloaded again"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                }
            }
        })) { step = 2 }
    if (step == 2) Confirm(tr("Echt verwijderen?", "Really delete?"), tr("Laatste kans: ${item.name} is daarna weg.", "Last chance: ${item.name} will be gone."),
        tr("Verwijderen", "Delete"), onDismiss = { if (step == 2) onClose() }) {
        step = 3; onBusy(true)
        // the flow stays composed (step 3, no dialog) until the delete is done, so this scope lives long enough
        scope.launch {
            val size = repo.sizeBeforeDelete(item)
            val r = runCatching { repo.deleteItem(item.id) }
            if (r.isSuccess) {
                runCatching { app.freed.add(item.name.orEmpty(), size) }
                val out = if (canArr && alsoArr) app.seerr.removeEverywhere(seerrType!!, tmdb!!).text else null
                android.widget.Toast.makeText(context, listOfNotNull(AdminLibrary.deletedText(item.name.orEmpty(), size), out).joinToString("\n"), android.widget.Toast.LENGTH_LONG).show()
            }
            onBusy(false)
            if (r.isSuccess) onDeleted() else onFailed(tr("Mislukt: ", "Failed: ") + (r.exceptionOrNull()?.message ?: ""))
            onClose()
        }
    }
}

@Composable
private fun MenuRow(title: String, sub: String?, danger: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = if (danger) HaiColors.Koraal else HaiColors.Schuim)
        sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel) }
    }
}

@Composable
private fun IdentifyPane(item: BaseItemDto, repo: AdminRepository, pick: (RemoteSearchResult) -> Unit) {
    var name by remember { mutableStateOf(item.name.orEmpty()) }
    var year by remember { mutableStateOf(item.productionYear?.toString().orEmpty()) }
    var results by remember { mutableStateOf<List<RemoteSearchResult>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var chosen by remember { mutableStateOf<RemoteSearchResult?>(null) }
    val scope = rememberCoroutineScope()
    fun search() { results = null; err = null; scope.launch { runCatching { repo.identifySearch(item, name.trim(), year.toIntOrNull()) }.onSuccess { results = it }.onFailure { err = it.message ?: "?" } } }
    LaunchedEffect(Unit) { search() }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            HaiTextField(name, { name = it }, Modifier.weight(1f), singleLine = true, label = { Text(tr("Titel", "Title")) })
            HaiTextField(year, { year = it.filter(Char::isDigit).take(4) }, Modifier.width(84.dp), singleLine = true, label = { Text(tr("Jaar", "Year")) })
        }
        TextButton(onClick = { search() }) { Text(tr("Zoeken", "Search")) }
        err?.let { Text(it, color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall) }
        val list = results
        if (list == null && err == null) CircularProgressIndicator(Modifier.padding(12.dp), color = HaiColors.Biolicht)
        if (list != null && list.isEmpty()) Text(tr("Niets gevonden", "Nothing found"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
        Column(Modifier.verticalScroll(rememberScrollState())) {
            list.orEmpty().take(15).forEach { r ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { chosen = r }.padding(6.dp)) {
                    Box(Modifier.width(48.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(6.dp)).background(HaiColors.Diep)) { NetImage(r.imageUrl, Modifier.fillMaxSize()) }
                    Column(Modifier.padding(start = 10.dp).weight(1f)) {
                        Text(listOfNotNull(r.name, r.productionYear?.let { "($it)" }).joinToString(" "), style = MaterialTheme.typography.titleSmall)
                        Text(r.searchProviderName.orEmpty(), style = mono(10), color = HaiColors.Nevel)
                        r.overview?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
    chosen?.let { r -> Confirm(tr("Koppelen aan ${r.name}?", "Match to ${r.name}?"), tr("Metadata en beelden worden vervangen door die van deze titel.", "Metadata and images are replaced with this title's."),
        tr("Koppelen", "Match"), onDismiss = { chosen = null }) { pick(r) } }
}

@Composable
private fun ImagePane(item: BaseItemDto, repo: AdminRepository, type: ImageType, pick: (String) -> Unit) {
    var images by remember(type) { mutableStateOf<List<RemoteImageInfo>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(type) { runCatching { repo.remoteImages(item.id, type) }.onSuccess { images = it }.onFailure { err = it.message ?: "?" } }
    val list = images
    when {
        err != null -> Text(err!!, color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall)
        list == null -> CircularProgressIndicator(Modifier.padding(12.dp), color = HaiColors.Biolicht)
        list.isEmpty() -> Text(tr("Geen beelden gevonden", "No images found"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
        else -> LazyVerticalGrid(GridCells.Fixed(if (type == ImageType.PRIMARY) 3 else 2), Modifier.heightIn(max = 440.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list) { img ->
                Column(Modifier.clickable { img.url?.let(pick) }) {
                    Box(Modifier.fillMaxWidth().aspectRatio(if (type == ImageType.PRIMARY) 2f / 3f else 16f / 9f).clip(RoundedCornerShape(8.dp)).background(HaiColors.Diep)) {
                        NetImage(img.thumbnailUrl ?: img.url, Modifier.fillMaxSize())
                    }
                    Text(listOfNotNull(img.providerName, img.language, img.width?.let { w -> img.height?.let { "${w}×$it" } }).joinToString(" · "),
                        style = mono(9), color = HaiColors.Nevel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// --- Gebruiker beheren ---------------------------------------------------------------------

/** Wachtwoord van 12 tekens zonder verwarrende letters (l/1, O/0). */
internal fun newPassword(): String {
    val chars = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789"
    val r = java.security.SecureRandom()
    return (1..12).map { chars[r.nextInt(chars.length)] }.joinToString("")
}

private val AGES = listOf(null to null, 6 to "6+", 9 to "9+", 12 to "12+", 16 to "16+", 18 to "18+")

@Composable
internal fun CreateUserDialog(repo: AdminRepository, onDismiss: () -> Unit, onCreated: (UserDto) -> Unit) {
    var name by remember { mutableStateOf("") }
    val password = remember { newPassword() }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var created by remember { mutableStateOf<UserDto?>(null) }
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() }, containerColor = HaiColors.Diep2,
        title = { Text(if (created == null) tr("Gebruiker toevoegen", "Add user") else tr("${created!!.name} aangemaakt", "${created!!.name} created")) },
        text = {
            Column {
                if (created == null) HaiTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Gebruikersnaam", "Username")) })
                Spacer(Modifier.height(10.dp))
                Text(tr("Tijdelijk wachtwoord (alleen nu zichtbaar):", "Temporary password (only shown now):"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(password, style = mono(16), color = HaiColors.Biolicht, modifier = Modifier.weight(1f))
                    IconButton(onClick = { clip.setText(AnnotatedString(password)) }) { Icon(Icons.Filled.ContentCopy, tr("Kopiëren", "Copy"), tint = HaiColors.Schuim) }
                }
                Text(tr("Geef het door en laat de gebruiker het daarna zelf veranderen. Standaard ziet een nieuwe gebruiker alle bibliotheken; pas dat hierna aan.",
                    "Pass it on and have them change it. A new user sees all libraries by default; adjust that next."), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                err?.let { Text(it, color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            if (created == null) TextButton(enabled = name.isNotBlank() && !busy, onClick = {
                busy = true; err = null
                scope.launch { runCatching { repo.createUser(name.trim(), password) }.onSuccess { created = it }.onFailure { err = tr("Mislukt: ", "Failed: ") + (it.message ?: "") }; busy = false }
            }) { Text(tr("Aanmaken", "Create")) }
            else TextButton(onClick = { onCreated(created!!) }) { Text(tr("Rechten instellen", "Set permissions")) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(if (created == null) tr("Annuleren", "Cancel") else tr("Klaar", "Done")) } },
    )
}

/** Bibliotheken, rechten, leeftijdsgrens en wachtwoord van één gebruiker. */
@Composable
internal fun UserManageDialog(user: UserDto, repo: AdminRepository, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    // Fresh copy from the server first: saving a stale policy would undo changes made elsewhere in the meantime
    var pol0 by remember { mutableStateOf(user.policy) }
    var pol by remember { mutableStateOf(user.policy) }
    var fresh by remember { mutableStateOf(false) }
    LaunchedEffect(user.id) { runCatching { repo.user(user.id) }.onSuccess { u -> pol0 = u.policy; pol = u.policy }; fresh = true }
    var libs by remember { mutableStateOf<List<VirtualFolderInfo>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var newPw by remember { mutableStateOf<String?>(null) }
    var askPw by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    LaunchedEffect(Unit) { runCatching { repo.libraries() }.onSuccess { libs = it } }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() }, containerColor = HaiColors.Diep2,
        title = { Text(tr("${user.name} beheren", "Manage ${user.name}")) },
        text = {
            val cur = pol ?: return@AlertDialog
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
                if (!fresh) Text(tr("Actuele gegevens ophalen…", "Fetching current settings…"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                Label(tr("BIBLIOTHEKEN", "LIBRARIES"))
                ToggleRow(tr("Alle bibliotheken", "All libraries"), cur.enableAllFolders) { pol = cur.copy(enableAllFolders = it) }
                if (!cur.enableAllFolders) libs.orEmpty().forEach { l ->
                    val id = l.itemId?.let { runCatching { UUID.fromString(it.replace(Regex("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})"), "$1-$2-$3-$4-$5")) }.getOrNull() }
                    if (id != null) Row(Modifier.fillMaxWidth().clickable {
                        val folders = cur.enabledFolders.orEmpty()
                        pol = cur.copy(enabledFolders = if (id in folders) folders - id else folders + id)
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(id in cur.enabledFolders.orEmpty(), null, colors = CheckboxDefaults.colors(checkedColor = HaiColors.Biolicht, checkmarkColor = HaiColors.Abyss))
                        Text(l.name.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Label(tr("RECHTEN", "PERMISSIONS"))
                ToggleRow(tr("Downloaden", "Downloading"), cur.enableContentDownloading) { pol = cur.copy(enableContentDownloading = it) }
                ToggleRow(tr("Video omzetten", "Video transcoding"), cur.enableVideoPlaybackTranscoding) { pol = cur.copy(enableVideoPlaybackTranscoding = it) }
                ToggleRow(tr("Audio omzetten", "Audio transcoding"), cur.enableAudioPlaybackTranscoding) { pol = cur.copy(enableAudioPlaybackTranscoding = it) }
                ToggleRow(tr("Kijken buiten het thuisnetwerk", "Watch outside the home network"), cur.enableRemoteAccess) { pol = cur.copy(enableRemoteAccess = it) }
                Label(tr("LEEFTIJDSGRENS", "AGE LIMIT"))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AGES.forEach { (age, label) -> SelectPill(label ?: tr("Geen", "None"), cur.maxParentalRating == age, { pol = cur.copy(maxParentalRating = age) }) }
                }
                Label(tr("WACHTWOORD", "PASSWORD"))
                if (newPw == null) PillButton(tr("Nieuw wachtwoord instellen", "Set new password"), { askPw = true }, style = PillStyle.Tonal)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(newPw!!, style = mono(16), color = HaiColors.Biolicht, modifier = Modifier.weight(1f))
                    IconButton(onClick = { clip.setText(AnnotatedString(newPw!!)) }) { Icon(Icons.Filled.ContentCopy, tr("Kopiëren", "Copy"), tint = HaiColors.Schuim) }
                }
                err?.let { Text(it, color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && fresh && pol != null && pol != pol0, onClick = {
                busy = true; err = null
                scope.launch { runCatching { repo.updatePolicy(user.id, pol!!) }.onSuccess { onSaved(tr("${user.name} bijgewerkt", "${user.name} updated")) }
                    .onFailure { err = tr("Mislukt: ", "Failed: ") + (it.message ?: "") }; busy = false }
            }) { Text(tr("Opslaan", "Save")) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(tr("Sluiten", "Close")) } },
    )
    if (askPw) Confirm(tr("Nieuw wachtwoord voor ${user.name}?", "New password for ${user.name}?"),
        tr("Het oude wachtwoord werkt daarna niet meer. Je ziet het nieuwe één keer; geef het door.", "The old password stops working. You see the new one once; pass it on."),
        tr("Instellen", "Set"), onDismiss = { askPw = false }) {
        val pw = newPassword(); busy = true
        scope.launch { runCatching { repo.setPassword(user.id, pw) }.onSuccess { newPw = pw }.onFailure { err = tr("Mislukt: ", "Failed: ") + (it.message ?: "") }; busy = false }
    }
}

@Composable
private fun ToggleRow(title: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedTrackColor = HaiColors.Biolicht, checkedThumbColor = HaiColors.Abyss))
    }
}

@Composable
internal fun AddUserButton(onClick: () -> Unit) {
    PillButton(tr("Gebruiker toevoegen", "Add user"), onClick, icon = Icons.Filled.PersonAdd, style = PillStyle.Accent)
}
