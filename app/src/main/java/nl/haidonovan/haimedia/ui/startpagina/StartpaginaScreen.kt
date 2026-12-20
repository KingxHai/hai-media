package nl.haidonovan.haimedia.ui.startpagina

import nl.haidonovan.haimedia.i18n.dec
import nl.haidonovan.haimedia.i18n.tr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import nl.haidonovan.haimedia.data.HomeConfig
import nl.haidonovan.haimedia.data.HomeConfigStore
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.data.Shelf
import nl.haidonovan.haimedia.data.ShelfFilter
import nl.haidonovan.haimedia.data.ShelfKind
import nl.haidonovan.haimedia.data.ShelfSuggestions
import nl.haidonovan.haimedia.data.ShelfType
import nl.haidonovan.haimedia.data.WatchedChoice
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.Nav
import nl.haidonovan.haimedia.ui.PageTitle
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.SelectPill
import nl.haidonovan.haimedia.ui.SettingsCard
import nl.haidonovan.haimedia.ui.ShellData
import nl.haidonovan.haimedia.ui.logboek.LogPeriod
import nl.haidonovan.haimedia.ui.logboek.Logboek
import nl.haidonovan.haimedia.ui.logboek.toLogEntry
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.LocalDate

/**
 * Ik → Startpagina: rijen aan/uit en in volgorde (sleepgreep, plus omhoog/omlaag-knoppen voor toegankelijkheid),
 * eigen rijen maken/bewerken, suggesties met één tik. Elke wijziging gaat meteen naar de home en het account.
 */
@Composable
fun StartpaginaScreen(repo: LibraryRepository, shell: ShellData, nav: Nav) {
    val context = LocalContext.current
    val store = remember { HomeConfigStore.get(context, repo) }
    val config by store.config.collectAsState()
    val problem by store.syncProblem.collectAsState()
    LaunchedEffect(Unit) { store.sync(force = true) }

    var editing by remember { mutableStateOf<Shelf?>(null) }
    editing?.let { shelf ->
        BackHandler { editing = null }
        ShelfEditor(repo, shell, shelf, isNew = config.shelf(shelf.id) == null,
            onSave = { store.save(config.upsert(it)); editing = null },
            onCancel = { editing = null })
        return
    }

    // Top-genres uit het logboek (voor genre-suggesties); één keer per bezoek
    var topGenres by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        runCatching {
            val h = repo.watchHistory(batch = 500, cap = 1000)
            Logboek.stats((h.played + h.resumable).mapNotNull { it.toLogEntry() }, LogPeriod.ALL, LocalDate.now(), top = 4).topGenres.map { it.name }
        }.onSuccess { topGenres = it }
    }
    var confirmReset by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        PageTitle(tr("Startpagina", "Home page"))
        Column(Modifier.padding(horizontal = 20.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(tr("Kies welke rijen op Home staan en in welke volgorde. Sleep aan de greep of gebruik de pijltjes. Bewaard in je Jellyfin-account: op elk toestel hetzelfde.",
                "Choose which rows are on Home and in what order. Drag the handle or use the arrows. Saved in your Jellyfin account: the same on every device."),
                style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel)
            problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = HaiColors.Koraal) }
            SettingsCard {
                ShelfList(config, shell.views,
                    onChange = { store.save(it) },
                    onEdit = { editing = it })
            }
            PillButton(tr("Eigen rij maken", "Create a row"), {
                editing = Shelf(HomeConfig.newId(), ShelfKind.CUSTOM, true, "", ShelfFilter(watched = WatchedChoice.UNWATCHED))
            }, icon = Icons.Filled.Add, style = PillStyle.Accent)

            val suggestions = ShelfSuggestions.notIn(config, ShelfSuggestions.ready() + topGenres.map(ShelfSuggestions::genre) + ShelfSuggestions.recommendations)
            if (suggestions.isNotEmpty()) {
                Text(tr("Suggesties", "Suggestions"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
                Text(tr("Tik om toe te voegen; daarna kun je hem bewerken of verplaatsen.", "Tap to add; you can edit or move it afterwards."),
                    style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestions.forEach { s ->
                        SelectPill(s.listTitle, false, { store.save(config.upsert(s)) }, leading = Icons.Filled.Add,
                            modifier = Modifier.semantics { contentDescription = tr("Rij ${s.listTitle} toevoegen", "Add row ${s.listTitle}") })
                    }
                }
            }
            PillButton(tr("Standaard herstellen", "Restore default"), { confirmReset = true }, icon = Icons.Filled.Restore, style = PillStyle.Tonal,
                modifier = Modifier.padding(top = 8.dp))
        }
    }
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(tr("Standaard herstellen?", "Restore default?")) },
        text = { Text(tr("Alleen de vier vaste rijen blijven over; je eigen rijen verdwijnen.", "Only the four fixed rows remain; your own rows are removed.")) },
        confirmButton = { TextButton({ store.save(HomeConfig.DEFAULT); confirmReset = false }) { Text(tr("Herstellen", "Restore")) } },
        dismissButton = { TextButton({ confirmReset = false }) { Text(tr("Annuleren", "Cancel")) } },
    )
}

/**
 * Lijst met sleepgrepen. Tijdens het slepen wisselt de rij van plek zodra hij over de helft van de buur is;
 * pas bij loslaten wordt bewaard (één keer naar de server).
 */
@Composable
private fun ShelfList(config: HomeConfig, views: List<BaseItemDto>, onChange: (HomeConfig) -> Unit, onEdit: (Shelf) -> Unit) {
    val haptic = LocalHapticFeedback.current
    var working by remember { mutableStateOf<HomeConfig?>(null) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<String, Int>() }
    val shown = working ?: config
    val last = shown.shelves.lastIndex
    Column {
        shown.shelves.forEachIndexed { index, shelf ->
            key(shelf.id) {
                val dragging = dragId == shelf.id
                Row(
                    Modifier.fillMaxWidth()
                        .onSizeChanged { heights[shelf.id] = it.height }
                        .zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) dragOffset else 0f; alpha = if (dragging) 0.92f else 1f }
                        .clip(MaterialTheme.shapes.medium)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.DragIndicator, tr("Sleep om te verplaatsen", "Drag to move"),
                        tint = if (dragging) HaiColors.Biolicht else HaiColors.Nevel,
                        modifier = Modifier.size(40.dp).padding(8.dp).pointerInput(shelf.id) {
                            detectDragGestures(
                                onDragStart = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    working = config; dragId = shelf.id; dragOffset = 0f
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    val w = working ?: return@detectDragGestures
                                    dragOffset += amount.y
                                    val i = w.shelves.indexOfFirst { it.id == shelf.id }
                                    val next = w.shelves.getOrNull(i + 1)
                                    val prev = w.shelves.getOrNull(i - 1)
                                    if (dragOffset > 0 && next != null) {
                                        val h = heights[next.id] ?: return@detectDragGestures
                                        if (dragOffset > h / 2f) { working = w.move(i, i + 1); dragOffset -= h }
                                    } else if (dragOffset < 0 && prev != null) {
                                        val h = heights[prev.id] ?: return@detectDragGestures
                                        if (-dragOffset > h / 2f) { working = w.move(i, i - 1); dragOffset += h }
                                    }
                                },
                                onDragEnd = {
                                    working?.let { if (it.shelves != config.shelves) onChange(it) }
                                    working = null; dragId = null; dragOffset = 0f
                                },
                                onDragCancel = { working = null; dragId = null; dragOffset = 0f },
                            )
                        },
                    )
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(shelf.listTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (shelf.enabled) HaiColors.Schuim else HaiColors.Nevel)
                        Text(shelfSubtitle(shelf, views), style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton({ onChange(shown.moveUp(shelf.id)) }, enabled = index > 0, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.KeyboardArrowUp, tr("${shelf.listTitle} omhoog", "Move ${shelf.listTitle} up"))
                    }
                    IconButton({ onChange(shown.moveDown(shelf.id)) }, enabled = index < last, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.KeyboardArrowDown, tr("${shelf.listTitle} omlaag", "Move ${shelf.listTitle} down"))
                    }
                    if (shelf.kind == ShelfKind.CUSTOM) IconButton({ onEdit(shelf) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.Edit, tr("${shelf.listTitle} bewerken", "Edit ${shelf.listTitle}"))
                    }
                    if (!shelf.kind.fixed) IconButton({ onChange(shown.remove(shelf.id)) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.Delete, tr("${shelf.listTitle} verwijderen", "Remove ${shelf.listTitle}"))
                    }
                    Switch(shelf.enabled, { onChange(shown.toggle(shelf.id, it)) },
                        modifier = Modifier.semantics { contentDescription = tr("${shelf.listTitle} tonen", "Show ${shelf.listTitle}") })
                }
            }
        }
    }
}

private fun shelfSubtitle(shelf: Shelf, views: List<BaseItemDto>): String = when (shelf.kind) {
    ShelfKind.VOOR_JOU -> tr("Grote kaart: aanbevolen en ontdekken", "Big card: recommended and discover")
    ShelfKind.VERDER -> tr("Half gekeken films en afleveringen", "Half-watched films and episodes")
    ShelfKind.VOLGENDE -> tr("Eerstvolgende aflevering per serie", "Next episode for each show")
    ShelfKind.NIEUW -> tr("Nieuwste titels, met filterchips", "Newest titles, with filter chips")
    ShelfKind.MORE_LIKE -> tr("Lijkt op de film die je het laatst zag", "Similar to the film you watched last")
    ShelfKind.WITH_ACTOR -> tr("Onbekeken titels met de acteur die je vaak ziet", "Unwatched titles with the actor you watch most")
    ShelfKind.CUSTOM -> filterSummary(shelf.filter, views)
}

/** "jaren 90" / "1990s". */
fun decadeLabel(d: Int): String = tr("jaren ${(d % 100).toString().padStart(2, '0')}", "${d}s")

/** Korte samenvatting van een filter: "Films · Actie · jaren 90 · ★ 7+ · onbekeken · 4K · max. 90 min · Nieuwste". */
fun filterSummary(f: ShelfFilter, views: List<BaseItemDto>): String = listOfNotNull(
    f.libraryId?.let { id -> views.firstOrNull { it.id.toString() == id }?.name ?: tr("Bibliotheek", "Library") },
    f.type.takeIf { it != ShelfType.ALL }?.label,
    f.genres.takeIf { it.isNotEmpty() }?.joinToString(", "),
    f.decades.takeIf { it.isNotEmpty() }?.sorted()?.joinToString(", ") { decadeLabel(it) },
    f.minRating?.let { "★ ${dec(it)}+" },
    f.watched.takeIf { it != WatchedChoice.ALL }?.label?.lowercase(),
    "4K".takeIf { f.uhd },
    "HDR".takeIf { f.hdr },
    f.maxMinutes?.let { tr("max. $it min", "max $it min") },
    f.sort.label,
).joinToString(" · ")
