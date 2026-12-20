package nl.haidonovan.haimedia.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import coil3.request.ImageRequest
import coil3.request.crossfade
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID

/**
 * Bouwt Jellyfin-beeld-URL's direct (synchroon), zodat kaarten niet eerst op een suspend-call wachten.
 * Beeld-endpoints van Jellyfin hebben geen token nodig; de tag zorgt voor juiste caching.
 */
class ImageUrls(baseUrl: String) {
    private val base = baseUrl.trimEnd('/')

    fun item(id: UUID, type: ImageType, tag: String? = null, maxWidth: Int? = null, maxHeight: Int? = null, index: Int? = null): String =
        buildString {
            append(base).append("/Items/").append(id).append("/Images/").append(type.serialName)
            if (index != null) append('/').append(index)
            append("?quality=90")
            maxWidth?.let { append("&maxWidth=").append(it) }
            maxHeight?.let { append("&maxHeight=").append(it) }
            tag?.let { append("&tag=").append(it) }
        }

    /** Staande poster; afleveringen vallen terug op de serie-poster. */
    fun poster(item: BaseItemDto, maxHeight: Int = 450): String? {
        item.imageTags?.get(ImageType.PRIMARY)?.let { tag ->
            if (item.type != BaseItemKind.EPISODE) return item(item.id, ImageType.PRIMARY, tag, maxHeight = maxHeight)
        }
        val series = item.seriesId
        if (series != null && item.seriesPrimaryImageTag != null)
            return item(series, ImageType.PRIMARY, item.seriesPrimaryImageTag, maxHeight = maxHeight)
        return item.imageTags?.get(ImageType.PRIMARY)?.let { item(item.id, ImageType.PRIMARY, it, maxHeight = maxHeight) }
    }

    /** Breed (16:9) beeld: aflevering-still → thumb → backdrop → serie-thumb/backdrop. */
    fun wide(item: BaseItemDto, maxWidth: Int = 560): String? {
        val tags = item.imageTags.orEmpty()
        if (item.type == BaseItemKind.EPISODE && tags[ImageType.PRIMARY] != null)
            return item(item.id, ImageType.PRIMARY, tags[ImageType.PRIMARY], maxWidth = maxWidth)
        tags[ImageType.THUMB]?.let { return item(item.id, ImageType.THUMB, it, maxWidth = maxWidth) }
        item.backdropImageTags?.firstOrNull()?.let { return item(item.id, ImageType.BACKDROP, it, maxWidth = maxWidth, index = 0) }
        item.parentThumbItemId?.let { return item(it, ImageType.THUMB, item.parentThumbImageTag, maxWidth = maxWidth) }
        item.parentBackdropItemId?.let { id ->
            item.parentBackdropImageTags?.firstOrNull()?.let { return item(id, ImageType.BACKDROP, it, maxWidth = maxWidth, index = 0) }
        }
        tags[ImageType.PRIMARY]?.let { return item(item.id, ImageType.PRIMARY, it, maxWidth = maxWidth) }
        return null
    }

    /** Grote achtergrond voor banner/detail. */
    fun backdrop(item: BaseItemDto, maxWidth: Int = 1600): String? {
        item.backdropImageTags?.firstOrNull()?.let { return item(item.id, ImageType.BACKDROP, it, maxWidth = maxWidth, index = 0) }
        item.parentBackdropItemId?.let { id ->
            item.parentBackdropImageTags?.firstOrNull()?.let { return item(id, ImageType.BACKDROP, it, maxWidth = maxWidth, index = 0) }
        }
        return wide(item, maxWidth)
    }

    /** Hero-beeld voor stroomkaart én detail: zelfde URL, zodat de duik uit de cache komt en niet verspringt. */
    fun hero(item: BaseItemDto, tv: Boolean): String? = backdrop(item, if (tv) 1600 else 1280)

    /** Titellogo (transparante PNG), eigen of van de serie. */
    fun logo(item: BaseItemDto, maxWidth: Int = 800): String? {
        item.imageTags?.get(ImageType.LOGO)?.let { return item(item.id, ImageType.LOGO, it, maxWidth = maxWidth) }
        val parent = item.parentLogoItemId
        if (parent != null && item.parentLogoImageTag != null) return item(parent, ImageType.LOGO, item.parentLogoImageTag, maxWidth = maxWidth)
        return null
    }

    fun person(id: UUID, tag: String?, maxHeight: Int = 300): String? =
        tag?.let { item(id, ImageType.PRIMARY, it, maxHeight = maxHeight) }

    fun user(userId: String, tag: String?): String =
        "$base/Users/$userId/Images/Primary?quality=90&maxHeight=160" + (tag?.let { "&tag=$it" } ?: "")
}

val LocalImages = staticCompositionLocalOf { ImageUrls("http://localhost") }

/** AsyncImage met crossfade. */
@Composable
fun NetImage(
    url: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    /** URL van een beeld dat al in het geheugen staat (bv. de kaart waar de duik begon): meteen tonen tot dit beeld er is. */
    placeholderUrl: String? = null,
) {
    val ctx = LocalContext.current
    // Mislukt laden (netwerkhaperinkje) → nog twee keer proberen, na 1,5 en 3 s; anders bleef de kaart leeg
    var attempt by androidx.compose.runtime.remember(url) { androidx.compose.runtime.mutableIntStateOf(0) }
    val request = remember(url, attempt) {
        ImageRequest.Builder(ctx).data(url).crossfade(220)
            // Sleutel = alleen de URL (niet de maat), zodat een kaartbeeld op de detailpagina als placeholder herbruikbaar is
            .memoryCacheKey(if (attempt > 0) "$url#retry$attempt" else url)
            .apply { if (placeholderUrl != null) placeholderMemoryCacheKey(placeholderUrl) }
            .build()
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    AsyncImage(request, contentDescription, modifier, contentScale = contentScale, alignment = alignment,
        onError = {
            if (url != null && attempt < 2) scope.launch { kotlinx.coroutines.delay(1500L * (attempt + 1)); attempt++ }
        })
}
