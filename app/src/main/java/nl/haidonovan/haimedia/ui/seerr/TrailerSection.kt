package nl.haidonovan.haimedia.ui.seerr

import nl.haidonovan.haimedia.i18n.tr

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.FullscreenListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import nl.haidonovan.haimedia.data.SeerrExplore
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.LocalIsTv
import nl.haidonovan.haimedia.ui.NetImage
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.focusRing

private enum class TrailerMode { THUMB, PLAYER, FAILED }

/**
 * Trailer op de titelpagina: eerst een 16:9-kaart met het YouTube-plaatje en een afspeelknop (geen WebView tot je
 * tikt: scheelt data en geheugen), daarna de officiële YouTube IFrame-speler (android-youtube-player) in de kaart.
 * Volledig scherm via de knop van de speler (liggend; terug = klein). Kan de video niet ingesloten spelen
 * (uploader staat het niet toe, fout 101/150) of gaat er iets anders mis, dan alleen "Bekijk op YouTube".
 * Er staat altijd een klein "Bekijk op YouTube"-linkje onder. Op tv alleen die knop (geen WebView met D-pad).
 */
@Composable
fun TrailerSection(youtubeKey: String, title: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val tv = LocalIsTv.current
    var mode by remember(youtubeKey) { mutableStateOf(TrailerMode.THUMB) }
    val openYoutube = { openYoutube(ctx, youtubeKey) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!tv) {
            val shape = RoundedCornerShape(18.dp)
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(HaiColors.Diep2)) {
                when (mode) {
                    TrailerMode.THUMB -> TrailerThumb(youtubeKey, title) { mode = TrailerMode.PLAYER }
                    TrailerMode.PLAYER -> TrailerPlayer(youtubeKey, onError = { mode = TrailerMode.FAILED })
                    TrailerMode.FAILED -> TrailerFailed(youtubeKey, openYoutube)
                }
            }
        }
        if (tv || mode != TrailerMode.FAILED) PillButton(
            tr("Bekijk op YouTube", "Watch on YouTube"), openYoutube,
            icon = Icons.AutoMirrored.Filled.OpenInNew, style = if (tv) PillStyle.Accent else PillStyle.Tonal,
        )
    }
}

@Composable
private fun TrailerThumb(key: String, title: String, onPlay: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxSize().focusRing(interaction, RoundedCornerShape(18.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onPlay)
            .semantics { contentDescription = tr("Trailer van $title afspelen", "Play trailer for $title") },
        contentAlignment = Alignment.Center,
    ) {
        NetImage(SeerrExplore.youtubeThumb(key), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, HaiColors.Abyss.copy(alpha = 0.55f)))))
        Box(Modifier.size(64.dp).background(HaiColors.Biolicht, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(38.dp), tint = HaiColors.Abyss)
        }
        Text(tr("TRAILER", "TRAILER"), style = MaterialTheme.typography.labelSmall, color = HaiColors.Schuim,
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp))
    }
}

@Composable
private fun TrailerFailed(key: String, onOpen: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        NetImage(SeerrExplore.youtubeThumb(key), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(HaiColors.Abyss.copy(alpha = 0.72f)))
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(16.dp)) {
            Text(tr("Deze trailer speelt alleen op YouTube.", "This trailer only plays on YouTube."),
                style = MaterialTheme.typography.bodyMedium, color = HaiColors.Schuim)
            PillButton(tr("Bekijk op YouTube", "Watch on YouTube"), onOpen, icon = Icons.AutoMirrored.Filled.OpenInNew, style = PillStyle.Accent)
        }
    }
}

/**
 * De speler zelf. Gekoppeld aan de lifecycle (pauzeert als de app naar de achtergrond gaat) en vrijgegeven zodra
 * de kaart verdwijnt (andere pagina, terug). Volledig scherm: de speler geeft een eigen view; die gaat in een dialoog
 * over het hele scherm, liggend.
 */
@Composable
private fun TrailerPlayer(key: String, onError: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var fullscreen by remember { mutableStateOf<Pair<View, () -> Unit>?>(null) }
    val ctx = LocalContext.current
    val view = remember(key) {
        YouTubePlayerView(ctx).apply {
            enableAutomaticInitialization = false
            val options = IFramePlayerOptions.Builder(ctx).controls(1).fullscreen(1).rel(0).ivLoadPolicy(3).build()
            initialize(object : AbstractYouTubePlayerListener() {
                override fun onReady(youTubePlayer: YouTubePlayer) { youTubePlayer.loadVideo(key, 0f) }
                override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) { onError() }
            }, true, options)
            addFullscreenListener(object : FullscreenListener {
                override fun onEnterFullscreen(fullscreenView: View, exitFullscreen: () -> Unit) { fullscreen = fullscreenView to exitFullscreen }
                override fun onExitFullscreen() { fullscreen = null }
            })
        }
    }
    DisposableEffect(view, lifecycle) {
        lifecycle.addObserver(view)
        onDispose {
            lifecycle.removeObserver(view)
            view.release()
        }
    }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())

    fullscreen?.let { (fsView, exit) -> FullscreenTrailer(fsView, exit) }
}

@Composable
private fun FullscreenTrailer(fsView: View, exit: () -> Unit) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(Unit) {
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { activity?.requestedOrientation = before ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    Dialog(onDismissRequest = exit, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.let {
                it.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                WindowCompat.setDecorFitsSystemWindows(it, false)
                WindowInsetsControllerCompat(it, it.decorView).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
            onDispose { }
        }
        AndroidView(
            factory = { c ->
                FrameLayout(c).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    (fsView.parent as? ViewGroup)?.removeView(fsView)
                    addView(fsView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            },
            onRelease = { it.removeAllViews() },
            modifier = Modifier.fillMaxSize().background(Color.Black),
        )
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

/** YouTube-app als die er is, anders de browser. */
fun openYoutube(ctx: Context, key: String) {
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SeerrExplore.youtubeUrl(key))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        android.widget.Toast.makeText(ctx, tr("Kan YouTube niet openen", "Can't open YouTube"), android.widget.Toast.LENGTH_SHORT).show()
    }
}
