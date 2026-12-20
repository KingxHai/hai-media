package nl.haidonovan.haimedia

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import nl.haidonovan.haimedia.player.PlayerActivity
import nl.haidonovan.haimedia.data.LibraryRepository
import nl.haidonovan.haimedia.ui.HaiApp
import nl.haidonovan.haimedia.ui.HaiMediaTheme
import nl.haidonovan.haimedia.ui.LoginScreen
import java.util.UUID

class MainActivity : ComponentActivity() {
    private val library by lazy { (application as HaiMediaApp).let { LibraryRepository(it.jellyfin, it.session) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // altijd lichte statusbalk-iconen: de app is donker
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        val app = application as HaiMediaApp
        if (intent?.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false) == true) nl.haidonovan.haimedia.download.Downloads.openRequest.value = true
        nl.haidonovan.haimedia.ui.seerr.RequestWatch.handleIntent(intent)
        setContent {
            HaiMediaTheme {
                // "loading" tot DataStore gelezen is, daarna sessie of null
                val session by app.session.session.collectAsState(initial = Loading)
                when (session) {
                    Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    null -> LoginScreen(app.jellyfin)
                    else -> HaiApp(app.jellyfin, library, session!!, onPlay = ::play)
                }
                // Alleen in het kanaal "direct": in-app updater (kijkt bij elke start + updatedialoog). Play: niets.
                nl.haidonovan.haimedia.channel.Channel.AppOverlay()
            }
        }
    }

    /** Afspelen; [audio]/[subtitle] = Jellyfin-streamindex (null = automatisch, subtitle -1 = uit). */
    private fun play(id: UUID, startMs: Long, audio: Int?, subtitle: Int?) {
        startActivity(Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_ITEM_ID, id.toString())
            putExtra(PlayerActivity.EXTRA_START_MS, startMs)
            audio?.let { putExtra(PlayerActivity.EXTRA_AUDIO_INDEX, it) }
            subtitle?.let { putExtra(PlayerActivity.EXTRA_SUBTITLE_INDEX, it) }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) nl.haidonovan.haimedia.download.Downloads.openRequest.value = true
        nl.haidonovan.haimedia.ui.seerr.RequestWatch.handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        // Terug op de voorgrond: server bereikbaar? (offline-banner, voortgang synchroniseren) en downloads bijwerken
        nl.haidonovan.haimedia.download.Connectivity.check()
        nl.haidonovan.haimedia.download.Downloads.startPolling()
        // Google Play version: once, after a few real viewing sessions, ask for a rating (see ReviewPrompt)
        nl.haidonovan.haimedia.channel.ReviewPrompt.maybeAsk(this, packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK))
    }

    companion object {
        /** Open het Downloads-scherm (tik op een downloadmelding). */
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"
        /** Markeert "nog niet geladen" (anders dan null = niet ingelogd). */
        private val Loading = nl.haidonovan.haimedia.data.Session("", "", "", "")
    }
}
