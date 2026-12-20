package nl.haidonovan.haimedia.ui.diepte

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.LocalImages
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * "Het beeld is het licht": één accentkleur per titel, eenmalig berekend uit een klein
 * backdrop-plaatje (androidx.palette) en per item-id bewaard. Altijd ≥ 4.5:1 op Abyss;
 * grauwe of te donkere kleuren vallen terug op Biolicht.
 */
object AccentCache {
    private val cache = ConcurrentHashMap<UUID, Color>()
    private val limit = Semaphore(2) // niet te veel tegelijk decoderen (zwakke TV-boxen)

    fun peek(id: UUID): Color? = cache[id]

    suspend fun get(context: android.content.Context, id: UUID, url: String?): Color {
        cache[id]?.let { return it }
        if (url == null) return HaiColors.Biolicht.also { cache[id] = it }
        val color = limit.withPermit {
            cache[id] ?: withContext(Dispatchers.Default) {
                runCatching {
                    val req = ImageRequest.Builder(context).data(url).size(64).allowHardware(false).build()
                    val res = SingletonImageLoader.get(context).execute(req)
                    (res as? SuccessResult)?.image?.toBitmap()?.let(::extract)
                }.getOrNull() ?: HaiColors.Biolicht
            }
        }
        cache[id] = color
        return color
    }

    private fun extract(bmp: Bitmap): Color {
        val small = if (bmp.config == Bitmap.Config.HARDWARE) bmp.copy(Bitmap.Config.ARGB_8888, false) else bmp
        val p = Palette.from(small).maximumColorCount(12).generate()
        val swatch = p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch
            ?: return HaiColors.Biolicht
        return clampAccent(swatch.rgb)
    }

    /** Verzadiging ≥ 0.25 en contrast ≥ 4.5:1 op Abyss, anders Biolicht. */
    fun clampAccent(argb: Int): Color {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        if (hsl[1] < 0.25f) return HaiColors.Biolicht
        hsl[1] = hsl[1].coerceAtMost(0.85f)
        val abyss = HaiColors.Abyss.toArgb()
        var c = ColorUtils.HSLToColor(hsl)
        var guard = 0
        while (ColorUtils.calculateContrast(c, abyss) < 4.5 && guard++ < 20) {
            hsl[2] = (hsl[2] + 0.04f).coerceAtMost(0.92f)
            c = ColorUtils.HSLToColor(hsl)
        }
        return if (ColorUtils.calculateContrast(c, abyss) >= 4.5) Color(c) else HaiColors.Biolicht
    }
}

/** Accentkleur van een item (Biolicht tot hij berekend is). */
@Composable
fun rememberAccent(item: BaseItemDto?): Color {
    if (item == null) return HaiColors.Biolicht
    val ctx = LocalContext.current
    val images = LocalImages.current
    var color by remember(item.id) { mutableStateOf(AccentCache.peek(item.id) ?: HaiColors.Biolicht) }
    LaunchedEffect(item.id) {
        if (AccentCache.peek(item.id) == null) color = AccentCache.get(ctx, item.id, images.backdrop(item, 160))
    }
    return color
}

/** Inhoudskleur onder een detailpagina: Abyss met een zweem van het accent. */
fun contentTint(accent: Color, amount: Float = 0.10f): Color = Color(ColorUtils.blendARGB(HaiColors.Abyss.toArgb(), accent.toArgb(), amount))
