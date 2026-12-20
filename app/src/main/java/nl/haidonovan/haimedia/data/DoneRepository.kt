package nl.haidonovan.haimedia.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

/**
 * "Klaar mee / mag weg": kijkers markeren een film of serie als klaar, de beheerder ziet welke titels weg mogen.
 * Eindpunten van de Hai Media-serverplugin (zelfde adres en login als Jellyfin):
 * - `GET /HaiMedia/Done/Mine` → `{"items":["<32 hex>", …]}` (404 = plugin of functie uit)
 * - `POST /HaiMedia/Done/{id}` met `{"done":true|false}`
 * - `GET /HaiMedia/Done` (beheerders) → [Overview]
 * - `DELETE /HaiMedia/Done/{id}` (beheerders) → alle markeringen van die titel weg
 */
object Done {
    data class Mark(val userId: String, val userName: String, val markedAt: OffsetDateTime?)

    data class Entry(val itemId: UUID, val name: String, val year: Int?, val isSeries: Boolean, val marks: List<Mark>) {
        /** Nieuwste markering in lokale tijd (voor "3 dagen geleden"). */
        val newest: LocalDateTime? get() = marks.mapNotNull { it.markedAt }.maxOrNull()
            ?.atZoneSameInstant(ZoneId.systemDefault())?.toLocalDateTime()
        val names: List<String> get() = marks.map { it.userName }.filter { it.isNotBlank() }.distinct()
    }

    /** [users] = aantal kijkers op de server (voor "2 van 3 kijkers"). */
    data class Overview(val users: Int, val items: List<Entry>)

    /** Jellyfin-id zonder streepjes (32 hex) → UUID; ook met streepjes. null als het geen id is. */
    fun toUuid(raw: String?): UUID? {
        val s = raw?.trim()?.replace("-", "") ?: return null
        if (s.length != 32 || !s.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
        return runCatching {
            UUID.fromString("${s.substring(0, 8)}-${s.substring(8, 12)}-${s.substring(12, 16)}-${s.substring(16, 20)}-${s.substring(20)}")
        }.getOrNull()
    }

    /** UUID → 32 hex zonder streepjes, zoals de plugin hem verwacht. */
    fun hex(id: UUID): String = id.toString().replace("-", "").lowercase()

    /** `{"items":[…]}` → de eigen markeringen. Onleesbare ids vallen weg. */
    fun parseMine(json: String): Set<UUID> {
        val a = JSONObject(json).optJSONArray("items") ?: return emptySet()
        return (0 until a.length()).mapNotNull { toUuid(a.optString(it, null)) }.toSet()
    }

    /** Het beheerdersoverzicht; volgorde van de server (meest gemarkeerd eerst) blijft staan. */
    fun parseList(json: String): Overview {
        val o = JSONObject(json)
        val arr = o.optJSONArray("items")
        val items = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
            val e = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = toUuid(e.optString("itemId", null)) ?: return@mapNotNull null
            val ma = e.optJSONArray("marks")
            val marks = if (ma == null) emptyList() else (0 until ma.length()).mapNotNull { j ->
                val m = ma.optJSONObject(j) ?: return@mapNotNull null
                Mark(m.optString("userId", ""), m.optString("userName", ""),
                    m.optString("markedAt", "").takeIf { it.isNotBlank() }?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() })
            }
            Entry(id, e.optString("name", ""), e.optInt("year", 0).takeIf { it > 0 },
                e.optString("type", "").equals("Series", ignoreCase = true), marks)
        }
        return Overview(o.optInt("users", 0), items)
    }
}

/**
 * Netwerkkant van [Done]. De eigen markeringen worden per sessie (server + login) één keer opgehaald en in
 * [marks] bijgehouden, zodat detailpagina's niet steeds opnieuw vragen.
 */
class DoneRepository(private val jf: JellyfinRepository) {

    private suspend fun api(): ApiClient? = jf.api()

    private suspend fun call(method: HttpMethod, path: String, body: kotlinx.serialization.json.JsonElement? = null): Pair<Int, String> =
        withContext(Dispatchers.IO) {
            val api = api() ?: return@withContext 401 to ""
            try {
                val raw = api.request(method, path, emptyMap(), emptyMap(), body)
                raw.status to raw.body.decodeToString()
            } catch (e: InvalidStatusException) { e.status to "" }
        }

    /**
     * Eigen markeringen (gecachet per sessie). null = functie niet beschikbaar (plugin ontbreekt, staat uit of de
     * server antwoordt niet).
     */
    suspend fun mine(force: Boolean = false): Set<UUID>? = lock.withLock {
        val api = api() ?: return@withLock null
        val key = "${api.baseUrl}|${api.accessToken.hashCode()}"
        if (!force && cacheKey == key && loaded) return@withLock state.value
        val r = runCatching { call(HttpMethod.GET, "/HaiMedia/Done/Mine") }.getOrNull()
        val result = when {
            r == null -> return@withLock if (cacheKey == key) state.value else null   // network: try again later
            r.first in 200..299 -> runCatching { Done.parseMine(r.second) }.getOrNull()
            else -> null   // 404 = no plugin / feature off, 403 = no user session
        }
        cacheKey = key; loaded = true; state.value = result
        result
    }

    /** Markering zetten of weghalen. Geeft true als de server het opnam; [marks] volgt meteen. */
    suspend fun set(id: UUID, done: Boolean): Boolean {
        val body = kotlinx.serialization.json.buildJsonObject { put("done", kotlinx.serialization.json.JsonPrimitive(done)) }
        val ok = runCatching { call(HttpMethod.POST, "/HaiMedia/Done/${Done.hex(id)}", body).first in 200..299 }.getOrDefault(false)
        if (ok) state.value = state.value?.let { if (done) it + id else it - id }
        mine(force = true)
        return ok
    }

    /** Beheerdersoverzicht; null = niet beschikbaar (geen plugin, geen beheerder of fout). */
    suspend fun list(): Done.Overview? = runCatching {
        val (status, body) = call(HttpMethod.GET, "/HaiMedia/Done")
        if (status in 200..299) Done.parseList(body) else null
    }.getOrNull()

    /** Alle markeringen van een titel weghalen (beheerders). */
    suspend fun clear(id: UUID): Boolean =
        runCatching { call(HttpMethod.DELETE, "/HaiMedia/Done/${Done.hex(id)}").first in 200..299 }.getOrDefault(false)

    val marks: StateFlow<Set<UUID>?> get() = state

    private companion object {
        // one cache for the whole app run; the key changes with another server or login
        val lock = Mutex()
        val state = MutableStateFlow<Set<UUID>?>(null)
        var cacheKey: String? = null
        var loaded = false
    }
}
