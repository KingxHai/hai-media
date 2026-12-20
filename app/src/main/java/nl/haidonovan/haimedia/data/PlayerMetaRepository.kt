package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.tr

import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import nl.haidonovan.haimedia.player.osd.Geometry
import nl.haidonovan.haimedia.player.osd.Segment
import nl.haidonovan.haimedia.player.osd.SegmentKind
import nl.haidonovan.haimedia.player.osd.SegmentLogic
import nl.haidonovan.haimedia.player.osd.TrickplaySpec
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentApi
import org.jellyfin.sdk.api.client.extensions.showApi
import org.jellyfin.sdk.api.client.extensions.trickPlayApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaSegmentType
import java.util.UUID

data class ChapterMark(val index: Int, val name: String, val startMs: Long, val imageUrl: String?)

data class EpisodeCard(
    val id: UUID,
    val title: String,
    /** "S1 E3" */
    val label: String,
    val imageUrl: String?,
    val runtimeMs: Long?,
    val playedFraction: Float,
    val isCurrent: Boolean,
    /** Helemaal gezien (UserData.played) — voor "Geen spoilers". */
    val played: Boolean = false,
    /** Afleveringsnummer ("Aflevering N" als de titel verborgen is). */
    val index: Int? = null,
)

data class CastCard(val name: String, val role: String?, val imageUrl: String?)

/** Alles rond het item dat de speler-UI toont (los van de afspeelbeslissing in [PlaybackPlan]). */
data class PlayerMeta(
    val itemId: UUID,
    val title: String,
    /** Bv. "S2 E4 · Woe's Hollow"; null bij films. */
    val subtitle: String?,
    val isEpisode: Boolean,
    /** Sleutel voor sync-voorkeuren: serie-id, of het item zelf. */
    val syncKey: String,
    val runtimeMs: Long?,
    val chapters: List<ChapterMark>,
    val segments: List<Segment>,
    val trickplay: TrickplaySpec?,
    val nextEpisode: EpisodeCard?,
    val episodes: List<EpisodeCard>,
    val cast: List<CastCard>,
    /** Het item zelf is al gezien (dan geen spoilers te verbergen in trickplay/hoofdstukken). */
    val played: Boolean = false,
) {
    val chapterStarts: List<Long> get() = chapters.map { it.startMs }

    companion object {
        fun empty(id: UUID) = PlayerMeta(id, "", null, false, id.toString(), null, emptyList(), emptyList(), null, null, emptyList(), emptyList())
    }
}

/**
 * Extra gegevens voor de speler: hoofdstukken, media-segmenten (`mediaSegmentApi`), trickplay
 * (`trickPlayApi`, tegelbladen), afleveringen van het seizoen, volgende aflevering en cast.
 * Alles faalt zacht: ontbreekt iets, dan toont de speler het gewoon niet.
 */
class PlayerMetaRepository(private val jellyfin: JellyfinRepository) {

    private suspend fun api() = jellyfin.api() ?: error(tr("Niet ingelogd", "Not signed in"))

    suspend fun load(itemId: UUID, mediaSourceId: String?): PlayerMeta = withContext(Dispatchers.IO) {
        val api = api()
        val base = api.baseUrl!!.trimEnd('/')
        val item = api.libraryApi.getItem(itemId = itemId).content
        coroutineScope {
            val segs = async { segments(itemId) }
            val eps = async { if (item.type == BaseItemKind.EPISODE) episodes(item, base) else emptyList() }
            val episodes = eps.await()
            val idx = episodes.indexOfFirst { it.isCurrent }
            PlayerMeta(
                itemId = itemId,
                title = (if (item.type == BaseItemKind.EPISODE) item.seriesName else null) ?: item.name.orEmpty(),
                subtitle = if (item.type == BaseItemKind.EPISODE) episodeLabel(item)?.let { l -> item.name?.let { "$l · $it" } ?: l } else item.productionYear?.toString(),
                isEpisode = item.type == BaseItemKind.EPISODE,
                syncKey = (item.seriesId ?: item.id).toString(),
                runtimeMs = item.runTimeTicks?.div(10_000),
                chapters = item.chapters.orEmpty().mapIndexed { i, c ->
                    ChapterMark(
                        index = i,
                        name = c.name?.takeIf { it.isNotBlank() } ?: tr("Hoofdstuk ${i + 1}", "Chapter ${i + 1}"),
                        startMs = c.startPositionTicks / 10_000,
                        imageUrl = c.imageTag?.let { "$base/Items/$itemId/Images/Chapter/$i?maxWidth=360&tag=$it" },
                    )
                },
                segments = segs.await(),
                trickplay = trickplay(item, mediaSourceId),
                nextEpisode = if (idx >= 0) episodes.getOrNull(idx + 1) else null,
                episodes = episodes,
                played = item.userData?.played == true,
                cast = item.people.orEmpty().take(30).map { p ->
                    CastCard(
                        name = p.name.orEmpty(),
                        role = p.role?.takeIf { it.isNotBlank() } ?: p.type.serialName,
                        imageUrl = p.primaryImageTag?.let { "$base/Items/${p.id}/Images/Primary?maxHeight=240&tag=$it" },
                    )
                },
            )
        }
    }

    private fun episodeLabel(item: BaseItemDto): String? {
        val s = item.parentIndexNumber
        val e = item.indexNumber ?: return null
        return if (s != null) "S$s E$e" else "E$e"
    }

    private suspend fun segments(itemId: UUID): List<Segment> = runCatching {
        api().mediaSegmentApi.getItemSegments(itemId = itemId).content.items.mapNotNull { s ->
            val kind = when (s.type) {
                MediaSegmentType.INTRO -> SegmentKind.INTRO
                MediaSegmentType.RECAP -> SegmentKind.RECAP
                MediaSegmentType.OUTRO -> SegmentKind.OUTRO
                MediaSegmentType.PREVIEW -> SegmentKind.PREVIEW
                MediaSegmentType.COMMERCIAL -> SegmentKind.COMMERCIAL
                else -> null
            } ?: return@mapNotNull null
            Segment(kind, s.startTicks / 10_000, s.endTicks / 10_000)
        }.let(SegmentLogic::clean)
    }.onFailure { Log.w(TAG, "Segmenten ophalen mislukt", it) }.getOrDefault(emptyList())

    /** Afleveringen van hetzelfde seizoen (Onder water), plus de volgende (ook over seizoensgrens). */
    private suspend fun episodes(item: BaseItemDto, base: String): List<EpisodeCard> = runCatching {
        val seriesId = item.seriesId ?: return emptyList()
        val all = api().showApi.getEpisodes(seriesId = seriesId, fields = listOf(ItemFields.OVERVIEW)).content.items
        val idx = all.indexOfFirst { it.id == item.id }
        // Hele seizoen + de eerste van het volgende seizoen (voor "volgende aflevering").
        val season = all.filter { it.seasonId == item.seasonId }
        val nextOutside = all.getOrNull(idx + 1)?.takeIf { it.seasonId != item.seasonId }
        (season + listOfNotNull(nextOutside)).map { e ->
            EpisodeCard(
                id = e.id,
                title = e.name.orEmpty(),
                label = episodeLabel(e) ?: "",
                imageUrl = e.imageTags?.get(ImageType.PRIMARY)?.let { "$base/Items/${e.id}/Images/Primary?maxWidth=400&tag=$it" },
                runtimeMs = e.runTimeTicks?.div(10_000),
                playedFraction = ((e.userData?.playedPercentage ?: 0.0) / 100.0).toFloat(),
                isCurrent = e.id == item.id,
                played = e.userData?.played == true,
                index = e.indexNumber,
            )
        }
    }.onFailure { Log.w(TAG, "Afleveringen ophalen mislukt", it) }.getOrDefault(emptyList())

    private fun trickplay(item: BaseItemDto, mediaSourceId: String?): TrickplaySpec? {
        val all = item.trickplay ?: return null
        val perSource = (mediaSourceId?.let { all[it] } ?: all.values.firstOrNull()) ?: return null
        val width = Geometry.pickTrickplayWidth(perSource.keys.mapNotNull { it.toIntOrNull() }) ?: return null
        val t = perSource[width.toString()] ?: return null
        return TrickplaySpec(t.width, t.height, t.tileWidth, t.tileHeight, t.thumbnailCount, t.interval)
    }

    // --- Trickplay-tegels -------------------------------------------------------------------

    private val tiles = object : LruCache<String, ByteArray>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }

    /** Eén trickplay-plaatje (uitgesneden uit het tegelblad), of null. */
    suspend fun trickplayFrame(itemId: UUID, mediaSourceId: String?, spec: TrickplaySpec, positionMs: Long): Bitmap? =
        withContext(Dispatchers.IO) {
            val cell = Geometry.trickplayCell(spec, positionMs) ?: return@withContext null
            val key = "$itemId/${spec.width}/${cell.tileIndex}"
            val bytes = tiles.get(key) ?: runCatching {
                api().trickPlayApi.getTrickplayTileImage(itemId, spec.width, cell.tileIndex, mediaSourceId?.let(::dashedUuid)).content
            }.onFailure { Log.w(TAG, "Trickplay-tegel mislukt", it) }.getOrNull()?.also { tiles.put(key, it) }
            ?: return@withContext null
            runCatching {
                @Suppress("DEPRECATION")
                val dec = BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false) ?: return@runCatching null
                try {
                    val r = Rect(cell.left, cell.top, cell.left + cell.width, cell.top + cell.height)
                    r.intersect(0, 0, dec.width, dec.height)
                    dec.decodeRegion(r, null)
                } finally { dec.recycle() }
            }.getOrNull()
        }

    private fun dashedUuid(s: String): UUID? = runCatching {
        if (s.length == 32) UUID.fromString("${s.substring(0, 8)}-${s.substring(8, 12)}-${s.substring(12, 16)}-${s.substring(16, 20)}-${s.substring(20)}")
        else UUID.fromString(s)
    }.getOrNull()

    companion object {
        private const val TAG = "HaiMedia"
    }
}
