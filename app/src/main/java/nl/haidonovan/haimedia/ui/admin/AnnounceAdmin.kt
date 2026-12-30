package nl.haidonovan.haimedia.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.HaiMediaApp
import nl.haidonovan.haimedia.data.Announcement
import nl.haidonovan.haimedia.data.Announcements
import nl.haidonovan.haimedia.i18n.I18n
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.HaiTextField
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.SettingsSwitchRow
import nl.haidonovan.haimedia.ui.announce.AnnounceCard
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private fun day(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("d MMMM", I18n.locale))

/** Beheer → Gebruikers: een mededeling voor iedereen plaatsen of weghalen (Hai Media-plugin vanaf 0.1.43). */
@Composable
internal fun AnnounceAdmin() {
    val repo = (LocalContext.current.applicationContext as HaiMediaApp).announcements
    val scope = rememberCoroutineScope()
    var o by remember { mutableStateOf<Announcements.Overview?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var writing by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Announcement?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(reload) { o = repo.all(); loaded = true }
    if (!loaded) return
    Label(tr("MEDEDELINGEN", "ANNOUNCEMENTS"))
    val list = o
    if (list == null) {
        Text(tr("Een bericht voor iedereen plaatsen kan met de Hai Media-plugin vanaf versie 0.1.43 op je server.", "Posting a message to everyone needs the Hai Media plugin, version 0.1.43 or newer, on your server."),
            style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
        return
    }
    if (writing) WriteDialog(repo, onDismiss = { writing = false }, onDone = { writing = false; reload++ })
    removing?.let { a ->
        Confirm(tr("Mededeling weghalen?", "Remove announcement?"), tr("Hij verdwijnt bij iedereen.", "It disappears for everyone."), tr("Weghalen", "Remove"), onDismiss = { removing = null }) {
            scope.launch { failed = !repo.remove(a.id); reload++ }
        }
    }
    PillButton(tr("Mededeling plaatsen", "Post announcement"), { writing = true }, icon = Icons.Filled.Campaign, style = PillStyle.Tonal)
    if (failed) Text(tr("Weghalen mislukt", "Couldn't remove it"), color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall)
    list.items.forEach { a ->
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (a.title.isNotBlank()) Text(a.title, style = MaterialTheme.typography.titleSmall)
                    if (a.text.isNotBlank()) Text(a.text, style = MaterialTheme.typography.bodyMedium, color = HaiColors.Schuim)
                    fun local(t: java.time.OffsetDateTime) = day(t.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate())
                    Text(listOfNotNull(
                        a.createdAt?.let { tr("geplaatst ${local(it)}", "posted ${local(it)}") },
                        a.until?.let { tr("t/m ${local(it)}", "until ${local(it)}") },
                        if (a.sticky) tr("blijft staan", "stays") else tr("gesloten door ${a.closed} van ${list.users}", "closed by ${a.closed} of ${list.users}"),
                    ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                }
                IconButton(onClick = { removing = a }) { Icon(Icons.Filled.DeleteOutline, tr("Mededeling weghalen", "Remove announcement"), tint = HaiColors.Nevel) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun WriteDialog(repo: Announcements, onDismiss: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    var title by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var sticky by rememberSaveable { mutableStateOf(false) }
    var untilDay by rememberSaveable { mutableStateOf<Long?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val until = untilDay?.let { LocalDate.ofEpochDay(it) }
    if (picking) {
        val state = rememberDatePickerState(initialSelectedDateMillis = (until ?: today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() })
        DatePickerDialog(onDismissRequest = { picking = false },
            confirmButton = { TextButton(onClick = { state.selectedDateMillis?.let { untilDay = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay() }; picking = false }) { Text(tr("Kiezen", "Choose")) } },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(tr("Annuleren", "Cancel")) } }) { DatePicker(state) }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = HaiColors.Diep2,
        // Een tik ernaast mag niet wissen wat je al typte
        properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = title.isBlank() && text.isBlank()),
        title = { Text(tr("Mededeling voor iedereen", "Announcement for everyone")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HaiTextField(title, { title = it.take(Announcements.MAX_TITLE) }, Modifier.fillMaxWidth(), label = { Text(tr("Titel", "Title")) }, singleLine = true)
                HaiTextField(text, { text = it.take(Announcements.MAX_TEXT) }, Modifier.fillMaxWidth().heightIn(min = 110.dp), label = { Text(tr("Tekst", "Text")) }, singleLine = false)
                Text(tr("Tonen tot en met", "Show until"), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val quick = listOf(null to tr("Geen einde", "No end"), today to tr("Vandaag", "Today"), today.plusDays(1) to tr("Morgen", "Tomorrow"), today.plusDays(7) to tr("Een week", "A week"))
                    quick.forEach { (d, label) -> PillButton(label, { untilDay = d?.toEpochDay() }, style = if (until == d) PillStyle.Accent else PillStyle.Tonal) }
                    val other = until != null && quick.none { it.first == until }
                    PillButton(if (other) day(until!!) else tr("Andere dag", "Another day"), { picking = true }, style = if (other) PillStyle.Accent else PillStyle.Tonal)
                }
                SettingsSwitchRow(tr("Laten staan", "Keep it there"), tr("Kijkers kunnen hem niet wegklikken.", "Viewers can't close it."), sticky) { sticky = it }
                if (title.isNotBlank() || text.isNotBlank()) {
                    Text(tr("Zo ziet iedereen hem", "What everyone sees"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 2.dp))
                    AnnounceCard(Announcement("", title.trim(), text.trim(), sticky, null, null), onClose = null)
                }
                if (failed) Text(tr("Plaatsen mislukt. Probeer het opnieuw.", "Couldn't post it. Try again."), color = HaiColors.Koraal, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = (title.isNotBlank() || text.isNotBlank()) && !busy, onClick = {
                busy = true; failed = false
                scope.launch { val ok = repo.post(title, text, sticky, until?.let { Announcements.endOf(it) }); busy = false; if (ok) onDone() else failed = true }
            }) { Text(tr("Plaatsen", "Post")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annuleren", "Cancel")) } },
    )
}
