package nl.haidonovan.haimedia.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId

/** Mededeling van de beheerder aan iedereen op de server. [sticky] = kijkers kunnen hem niet sluiten. [closed] alleen voor beheerders. */
data class Announcement(val id: String, val title: String, val text: String, val sticky: Boolean, val createdAt: OffsetDateTime?, val until: OffsetDateTime?, val closed: Int = 0)

/**
 * Eindpunten van de Hai Media-serverplugin (vanaf 0.1.43; ouder = 404):
 * - `GET /HaiMedia/Announcements` → wat deze gebruiker nu moet zien; `POST …/{id}/Close` sluit hem op al zijn apparaten
 * - beheerders: `GET …/All`, `POST` `{title,text,sticky,until}`, `DELETE …/{id}`
 */
class Announcements(private val jf: JellyfinRepository) {
    data class Overview(val users: Int, val items: List<Announcement>)
    /** [items] = null als de plugin ontbreekt of te oud is. */
    data class Mine(val items: List<Announcement>?)

    private suspend fun call(method: HttpMethod, path: String, body: JsonElement? = null): Pair<Int, String> = withContext(Dispatchers.IO) {
        val api = jf.api() ?: return@withContext 401 to ""
        try {
            val raw = api.request(method, "/HaiMedia/Announcements$path", emptyMap(), emptyMap(), body)
            raw.status to raw.body.decodeToString()
        } catch (e: InvalidStatusException) { e.status to "" }
    }

    /** null = nu niet op te halen (netwerk, niet ingelogd): laat staan wat er stond. */
    suspend fun mine(): Mine? = runCatching {
        val (status, body) = call(HttpMethod.GET, "")
        when (status) { in 200..299 -> Mine(parse(body).items); 404 -> Mine(null); else -> null }
    }.getOrNull()

    suspend fun close(id: String): Boolean = runCatching { call(HttpMethod.POST, "/$id/Close").first in 200..299 }.getOrDefault(false)

    /** null = plugin ontbreekt of is te oud, of de server antwoordt niet. */
    suspend fun all(): Overview? = runCatching { call(HttpMethod.GET, "/All").let { (s, b) -> if (s in 200..299) parse(b) else null } }.getOrNull()

    suspend fun post(title: String, text: String, sticky: Boolean, until: OffsetDateTime?): Boolean = runCatching {
        call(HttpMethod.POST, "", buildJsonObject {
            put("title", JsonPrimitive(title.trim())); put("text", JsonPrimitive(text.trim())); put("sticky", JsonPrimitive(sticky))
            put("until", until?.let { JsonPrimitive(it.toString()) } ?: JsonNull)
        }).first in 200..299
    }.getOrDefault(false)

    suspend fun remove(id: String): Boolean = runCatching { call(HttpMethod.DELETE, "/$id").first in 200..299 }.getOrDefault(false)

    companion object {
        const val MAX_TITLE = 80
        const val MAX_TEXT = 500

        fun parse(json: String): Overview {
            val o = JSONObject(json)
            val a = o.optJSONArray("items")
            fun date(e: JSONObject, k: String) = if (e.isNull(k)) null else runCatching { OffsetDateTime.parse(e.optString(k)) }.getOrNull()
            return Overview(o.optInt("users", 0), if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
                val e = a.optJSONObject(i) ?: return@mapNotNull null
                val id = e.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Announcement(id, e.optString("title"), e.optString("text"), e.optBoolean("sticky"), date(e, "createdAt"), date(e, "until"), e.optInt("closed"))
            })
        }

        /** "Tot en met" een dag: het einde van die dag, in de tijd van dit toestel. */
        fun endOf(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): OffsetDateTime = day.atTime(LocalTime.of(23, 59)).atZone(zone).toOffsetDateTime()
    }
}
