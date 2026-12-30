package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.data.GroupedItems
import org.jellyfin.sdk.model.api.BaseItemDto

/** Rijen per soort (Films, Series, Afleveringen, Personen) voor Zoeken en Favorieten. */
fun LazyListScope.groupedRows(g: GroupedItems, nav: Nav) {
    val open: (BaseItemDto) -> Unit = { nav.open(it.id) }
    val play: (BaseItemDto) -> Unit = { nav.dive(it.id) }
    if (g.movies.isNotEmpty()) item(key = "movies") { MediaRow(tr("Films", "Movies"), g.movies, wide = false, onOpen = open, onPlay = play) }
    if (g.series.isNotEmpty()) item(key = "series") { MediaRow(tr("Series", "Shows"), g.series, wide = false, onOpen = open, onPlay = play) }
    if (g.episodes.isNotEmpty()) item(key = "episodes") { MediaRow(tr("Afleveringen", "Episodes"), g.episodes, wide = true, onOpen = open, onPlay = play) }
    if (g.other.isNotEmpty()) item(key = "other") { MediaRow(tr("Collecties en meer", "Collections and more"), g.other, wide = false, onOpen = open) }
    if (g.people.isNotEmpty()) item(key = "people") { PeopleRow(tr("Personen", "People"), g.people, nav) }
}

@Composable
fun PeopleRow(title: String, people: List<BaseItemDto>, nav: Nav) {
    val images = LocalImages.current
    Column(Modifier.padding(vertical = 10.dp)) {
        SectionHeader(title)
        LazyRow(contentPadding = PaddingValues(horizontal = if (LocalIsTv.current) 48.dp else 20.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(people.distinctBy { it.id }, key = { it.id }) { p ->
                PersonCard(p.name.orEmpty(), null, images.person(p.id, p.imageTags?.get(org.jellyfin.sdk.model.api.ImageType.PRIMARY)),
                    onClick = { nav.openPerson(p.id) })
            }
        }
    }
}
