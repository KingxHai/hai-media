package nl.haidonovan.haimedia.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nl.haidonovan.haimedia.player.PlaybackPrefs
import nl.haidonovan.haimedia.player.SeriesTracks
import org.jellyfin.sdk.api.client.extensions.displayPreferenceApi
import java.util.UUID

/**
 * Formaat van de seriekeuze op de server, gedeeld met de webplugin (Hai Media for Web):
 * DisplayPreferences van de gebruiker, id [PREF_ID], client [CLIENT],
 * `CustomPrefs[<serie-id zonder streepjes>] = "a=<taal>;s=<taal|off>"` (een deel mag ontbreken = automatisch).
 */
object SeriesTracksCodec {
    const val PREF_ID = "haimedia-series-tracks"
    const val CLIENT = "haimedia"

    fun remoteKey(seriesKey: String): String = seriesKey.replace("-", "").lowercase()

    /** "1aaa4ebf…" (32 hex) → "1aaa4ebf-7907-…" zoals de app lokaal sleutelt; null als het geen id is. */
    fun localKey(remoteKey: String): String? {
        val k = remoteKey.replace("-", "").lowercase()
        if (k.length != 32 || k.any { it !in '0'..'9' && it !in 'a'..'f' }) return null
        return "${k.substring(0, 8)}-${k.substring(8, 12)}-${k.substring(12, 16)}-${k.substring(16, 20)}-${k.substring(20)}"
    }

    fun encode(t: SeriesTracks): String? = listOfNotNull(
        t.audio?.takeIf { it.isNotBlank() }?.let { "a=$it" },
        t.subtitle?.takeIf { it.isNotBlank() }?.let { "s=$it" },
    ).joinToString(";").ifEmpty { null }

    fun decode(value: String?): SeriesTracks {
        var audio: String? = null
        var subtitle: String? = null
        value.orEmpty().split(';').forEach { part ->
            val k = part.substringBefore('=').trim()
            val v = part.substringAfter('=', "").trim().takeIf { it.isNotEmpty() }
            when (k) { "a" -> audio = v; "s" -> subtitle = v }
        }
        return SeriesTracks(audio, subtitle)
    }

    /** CustomPrefs met de keuze voor één serie gezet (of weggehaald bij automatisch); de rest blijft staan. */
    fun withChoice(prefs: Map<String, String?>, seriesKey: String, tracks: SeriesTracks): Map<String, String?> {
        val out = prefs.toMutableMap()
        val v = encode(tracks)
        if (v == null) out.remove(remoteKey(seriesKey)) else out[remoteKey(seriesKey)] = v
        return out
    }

    /** Alle seriekeuzes op de server, met lokale sleutels. */
    fun all(prefs: Map<String, String?>): Map<String, SeriesTracks> =
        prefs.mapNotNull { (k, v) -> localKey(k)?.let { it to decode(v) } }.toMap()
}

/**
 * Houdt [PlaybackPrefs.seriesTracks] gelijk met de server, zodat de app en de webpagina dezelfde keuze gebruiken.
 * De lokale kopie blijft de cache (en werkt offline); wijzigingen die nog niet op de server staan, staan in
 * `PlaybackPrefs.pendingSeriesTracks` en gaan eerst mee bij de volgende sync.
 */
object SeriesTracksSync {
    private const val TAG = "SeriesTracksSync"

    private lateinit var appContext: Context
    private lateinit var jellyfin: JellyfinRepository
    private lateinit var session: SessionStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    @Volatile private var lastPull = 0L
    @Volatile private var lastUser: String? = null

    fun init(context: Context, jellyfin: JellyfinRepository, session: SessionStore) {
        appContext = context.applicationContext
        this.jellyfin = jellyfin
        this.session = session
    }

    private val ready get() = ::appContext.isInitialized

    /** Na een lokale wijziging (detailpagina, speler): op de achtergrond naar de server. */
    fun pushLater() {
        if (!ready) return
        scope.launch { runCatching { sync(force = true) }.onFailure { Log.w(TAG, "Sync na wijziging mislukt", it) } }
    }

    /**
     * Voor detailpagina en afspelen: haalt de serverkeuzes op als de laatste keer ouder is dan [maxAgeMs];
     * wacht maximaal [timeoutMs] (offline speelt hij gewoon met de lokale kopie).
     */
    suspend fun refresh(timeoutMs: Long = 1500, maxAgeMs: Long = 60_000) {
        if (!ready) return
        withTimeoutOrNull(timeoutMs) { runCatching { sync(force = false, maxAgeMs) }.onFailure { Log.w(TAG, "Ophalen mislukt", it) } }
    }

    private suspend fun sync(force: Boolean, maxAgeMs: Long = 0) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val s = session.current() ?: return@withLock
            if (s.userId != lastUser) { lastUser = s.userId; lastPull = 0L }
            val prefs = PlaybackPrefs(appContext)
            val pending = prefs.pendingSeriesTracks()
            if (!force && pending.isEmpty() && System.currentTimeMillis() - lastPull < maxAgeMs) return@withLock
            val api = jellyfin.api() ?: return@withLock
            val userId = UUID.fromString(SeriesTracksCodec.localKey(s.userId) ?: s.userId)
            val dto = api.displayPreferenceApi.getDisplayPreferences(SeriesTracksCodec.PREF_ID, userId, SeriesTracksCodec.CLIENT).content
            var remote: Map<String, String?> = dto.customPrefs
            // 1. eigen wijzigingen eerst naar de server
            if (pending.isNotEmpty()) {
                val sent = pending.associateWith { prefs.seriesTracks(it) }
                sent.forEach { (key, t) -> remote = SeriesTracksCodec.withChoice(remote, key, t) }
                api.displayPreferenceApi.updateDisplayPreferences(SeriesTracksCodec.PREF_ID, userId, SeriesTracksCodec.CLIENT,
                    dto.copy(id = dto.id ?: SeriesTracksCodec.PREF_ID, customPrefs = remote, client = SeriesTracksCodec.CLIENT))
                // alleen wat ongewijzigd is als verstuurd markeren (een keuze tijdens de sync gaat de volgende keer mee)
                prefs.clearPendingSeriesTracks(sent.filter { (key, t) -> prefs.seriesTracks(key) == t }.keys)
            }
            // 2. dan de serverstand lokaal overnemen (ook gewist = automatisch)
            prefs.replaceSeriesTracks(SeriesTracksCodec.all(remote))
            lastPull = System.currentTimeMillis()
        }
    }
}
