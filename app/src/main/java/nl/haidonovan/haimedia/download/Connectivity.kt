package nl.haidonovan.haimedia.download

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.SessionStore
import java.net.HttpURLConnection
import java.net.URL

/**
 * Is de Jellyfin-server bereikbaar? Gecontroleerd bij app-start, terug op de voorgrond en als het netwerk
 * verandert (`/System/Info/Public`, 12 s; bij mislukken nog twee pogingen (na 2 en 5 s), zodat een trage
 * verbinding of een server die net wakker wordt niet meteen als offline telt). Offline → de app toont een rustige banner met een route naar Downloads.
 */
object Connectivity {
    private const val TIMEOUT_MS = 12_000
    private val RETRY_DELAYS_MS = longArrayOf(2_000L, 5_000L)
    private val _offline = MutableStateFlow(false)
    /** true = geen netwerk of server onbereikbaar. */
    val offline: StateFlow<Boolean> = _offline
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var session: SessionStore
    private var onOnline: () -> Unit = {}
    private var job: Job? = null

    fun init(context: Context, session: SessionStore, onOnline: () -> Unit) {
        this.session = session
        this.onOnline = onOnline
        runCatching {
            context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { check(delayMs = 1500) }
                override fun onLost(network: Network) { check(delayMs = 2000) }
            })
        }.onFailure { Log.w("HaiMedia", "Netwerk volgen mislukt", it) }
        check()
    }

    /** Opnieuw controleren (app-start, voorgrond, netwerkwissel). */
    fun check(delayMs: Long = 0) {
        job?.cancel()
        job = scope.launch {
            if (delayMs > 0) delay(delayMs)
            val server = session.current()?.serverUrl ?: run { _offline.value = false; return@launch }
            // Pas offline na drie mislukte pogingen verspreid over ~7 s: een directe fout (netwerkwissel, net terug
            // uit de achtergrond/na een update) telt dan niet meteen. Al offline → één poging; online gaat direct.
            var ok = reachable(server)
            if (!ok && !_offline.value) for (wait in RETRY_DELAYS_MS) { delay(wait); if (reachable(server)) { ok = true; break } }
            val was = _offline.value
            _offline.value = !ok
            if (ok) onOnline()
            if (was != !ok) Log.i("HaiMedia", if (ok) "Server weer bereikbaar" else "Offline: server onbereikbaar")
        }
    }

    private fun reachable(server: String): Boolean = runCatching {
        val c = URL(server.trimEnd('/') + "/System/Info/Public").openConnection() as HttpURLConnection
        c.connectTimeout = TIMEOUT_MS
        c.readTimeout = TIMEOUT_MS
        try {
            val code = c.responseCode
            if (code !in 200..499) Log.w("HaiMedia", "Server-check: HTTP $code")
            code in 200..499
        } finally { c.disconnect() }
    }.onFailure { Log.w("HaiMedia", "Server-check mislukt: ${it.javaClass.simpleName}: ${it.message}") }.getOrDefault(false)
}
