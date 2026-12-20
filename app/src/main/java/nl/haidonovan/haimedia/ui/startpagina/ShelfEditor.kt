package nl.haidonovan.haimedia.ui.startpagina

import nl.haidonovan.haimedia.i18n.dec
import nl.haidonovan.haimedia.i18n.plural
import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.data.Shelf
import nl.haidonovan.haimedia.data.ShelfFilter
import nl.haidonovan.haimedia.data.ShelfSort
import nl.haidonovan.haimedia.data.ShelfType
import nl.haidonovan.haimedia.data.WatchedChoice
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.MediaCard
import nl.haidonovan.haimedia.ui.PageTitle
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.SelectPill
import nl.haidonovan.haimedia.ui.SettingsCard
import nl.haidonovan.haimedia.ui.ShellData
import nl.haidonovan.haimedia.ui.home.homeLibraries
import nl.haidonovan.haimedia.ui.shimmer
import org.jellyfin.sdk.model.api.BaseItemDto

/** Voorproef in de editor: null = laden. */
private data class Preview(val items: List<BaseItemDto>, val total: Int?, val error: Boolean = false)

/**
 * Eigen rij maken of bewerken: naam + filter, met een voorproef van de eerste titels die meteen meeverandert.
 * Lege naam = de samenvatting van de filter.
 */
@Composable
fun ShelfEditor(repo: LibraryRepository, shell: ShellData, shelf: Shelf, isNew: Boolean, onSave: (Shelf) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf(shelf.name) }
    var f by remember { mutableStateOf(shelf.filter) }
    val libs = remember(shell.views) { homeLibraries(shell.views) }

    // Genres van de server binnen de gekozen bibliotheek/soort
    var genres by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(f.libraryId, f.type) {
        genres = runCatching { repo.genres(f.parentId, f.types) }.getOrDefault(emptyList())
    }

    var preview by remember { mutableStateOf<Preview?>(null) }
    LaunchedEffect(f) {
        preview = null
        delay(350) // rustig typen/tikken: niet bij elke tik een verzoek
        preview = runCatching { repo.shelfItems(f, 10).let { Preview(it.items, it.total.takeIf { _ -> !f.needsClientFilter }) } }
            .getOrElse { Preview(emptyList(), null, error = true) }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        PageTitle(if (isNew) tr("Nieuwe rij", "New row") else tr("Rij bewerken", "Edit row"))
        Column(Modifier.padding(horizontal = 20.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            nl.haidonovan.haimedia.ui.HaiTextField(
                value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                label = { Text(tr("Naam", "Name")) },
                placeholder = { Text(filterSummary(f, shell.views), maxLines = 1) },
                modifier = Modifier.fillMaxWidth(),
            )

            // Voorproef
            SettingsCard {
                val p = preview
                Text(
                    when {
                        p == null -> tr("Voorproef…", "Preview…")
                        p.error -> tr("Voorproef laden mislukt", "Couldn't load the preview")
                        p.items.isEmpty() -> tr("Niets gevonden met deze filter", "Nothing matches this filter")
                        p.total != null -> tr("Voorproef · ", "Preview · ") + plural(p.total, "titel", "titels", "title", "titles")
                        else -> tr("Voorproef", "Preview")
                    },
                    style = MaterialTheme.typography.labelLarge, color = HaiColors.Nevel,
                )
                Row(Modifier.horizontalScroll(rememberScrollState()).height(150.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (p == null) repeat(5) { Box(Modifier.width(76.dp).aspectRatio(2f / 3f).shimmer(RoundedCornerShape(12.dp))) }
                    else p.items.forEach { MediaCard(it, false, onOpen = {}, width = 76.dp) }
                }
            }

            Group(tr("Bibliotheek", "Library")) {
                SelectPill(tr("Alle", "All"), f.libraryId == null, { f = f.copy(libraryId = null, genres = emptyList()) })
                libs.forEach { lib ->
                    val id = lib.id.toString()
                    SelectPill(lib.name.orEmpty(), f.libraryId == id, { f = f.copy(libraryId = id, genres = emptyList()) })
                }
            }
            Group(tr("Soort", "Type")) {
                ShelfType.entries.forEach { t -> SelectPill(t.label, f.type == t, { f = f.copy(type = t) }) }
            }
            Group(tr("Genres", "Genres")) {
                val g = genres
                if (g == null) Text(tr("Laden…", "Loading…"), color = HaiColors.Nevel)
                else (f.genres.filter { it !in g } + g).forEach { name ->
                    val on = name in f.genres
                    SelectPill(name, on, { f = f.copy(genres = if (on) f.genres - name else f.genres + name) })
                }
            }
            Group(tr("Decennia", "Decades")) {
                ShelfFilter.DECADES.forEach { d ->
                    val on = d in f.decades
                    SelectPill(decadeLabel(d), on, { f = f.copy(decades = if (on) f.decades - d else (f.decades + d).sorted()) })
                }
            }
            Group(tr("Minimale beoordeling", "Minimum rating")) {
                SelectPill(tr("Geen", "Any"), f.minRating == null, { f = f.copy(minRating = null) })
                ShelfFilter.RATINGS.forEach { r -> SelectPill("★ ${dec(r)}+", f.minRating == r, { f = f.copy(minRating = r) }) }
            }
            Group(tr("Gezien", "Watched")) {
                WatchedChoice.entries.forEach { w -> SelectPill(w.label, f.watched == w, { f = f.copy(watched = w) }) }
            }
            Group(tr("Beeld", "Picture"), tr("HDR kan Jellyfin niet filteren; de app zoekt het zelf uit (alleen films).", "Jellyfin can't filter HDR; the app checks it itself (films only).")) {
                SelectPill("4K", f.uhd, { f = f.copy(uhd = !f.uhd) })
                SelectPill("HDR", f.hdr, { f = f.copy(hdr = !f.hdr) })
            }
            Group(tr("Maximale lengte", "Maximum length")) {
                SelectPill(tr("Geen", "Any"), f.maxMinutes == null, { f = f.copy(maxMinutes = null) })
                ShelfFilter.LENGTHS.forEach { m -> SelectPill("$m min", f.maxMinutes == m, { f = f.copy(maxMinutes = m) }) }
            }
            Group(tr("Sorteren", "Sort")) {
                ShelfSort.entries.forEach { s -> SelectPill(s.label, f.sort == s, { f = f.copy(sort = s) }) }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                PillButton(tr("Bewaren", "Save"), {
                    onSave(shelf.copy(name = name.trim().ifEmpty { filterSummary(f, shell.views).take(40) }, filter = f, enabled = true))
                }, icon = Icons.Filled.Check, style = PillStyle.Accent)
                PillButton(tr("Annuleren", "Cancel"), onCancel, style = PillStyle.Tonal)
            }
        }
    }
}

@Composable
private fun Group(title: String, hint: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}
