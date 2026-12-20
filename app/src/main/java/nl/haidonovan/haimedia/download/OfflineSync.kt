package nl.haidonovan.haimedia.download

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import nl.haidonovan.haimedia.data.JellyfinRepository
import nl.haidonovan.haimedia.data.SessionStore
import org.jellyfin.sdk.api.client.extensions.userDataApi
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Kijkvoortgang die nog naar de server moet (offline gekeken, of het stop-rapport kwam niet aan). */
data class PendingProgress(
    val itemId: String,
    val serverUrl: String,
    val userId: String,
    val positionMs: Long,
    val played: Boolean,
    /** Wanneer je stopte met kijken (epoch ms). */
    val at: Long,
)

/** Pure regels voor de synchronisatie (unit-getest). */
object SyncRules {
    /** Vanaf hier telt het als gezien (zelfde orde als de standaard van Jellyfin, 90 %). */
    const val PLAYED_FRACTION = 0.9

    fun isPlayed(positionMs: Long, durationMs: Long?): Boolean =
        durationMs != null && durationMs > 0 && positionMs >= durationMs * PLAYED_FRACTION

    /**
     * Mag de lokale voortgang naar de server? Alleen als die nieuwer is dan wat de server heeft:
     * keek je ondertussen op een ander apparaat verder (server `lastPlayedDate` later), dan wint de server.
     */
    fun shouldSend(localAt: Long, serverLastPlayed: Long?): Boolean = serverLastPlayed == null || localAt > serverLastPlayed

    /** Van dezelfde item alleen de laatste meting bewaren. */
    fun merge(queue: List<PendingProgress>, next: PendingProgress): List<PendingProgress> =
        queue.filterNot { it.itemId == next.itemId && it.serverUrl == next.serverUrl && it.userId == next.userId } + next

    /** Jellyfin-tijden zijn UTC zonder zone. */
    fun toEpochMs(t: LocalDateTime?): Long? = t?.toInstant(ZoneOffset.UTC)?.toEpochMilli()
    fun toUtc(epochMs: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), ZoneOffset.UTC)
}

/**
 * Wachtrij in `filesDir/offline-sync.json`. [sync] stuurt alles naar de server zodra die bereikbaar is
 * (app-start, terug op de voorgrond, netwerk terug) via `POST /UserItems/{id}/UserData` met positie,
 * gezien en `lastPlayedDate`, maar nooit over nieuwere voortgang van de server heen.
 */
class OfflineSync(context: Context, private val jellyfin: JellyfinRepository, private val session: SessionStore) {
    private val file = File(context.filesDir, "offline-sync.json")
    private val mutex = Mutex()

    private fun read(): List<PendingProgress> = runCatching {
        if (!file.isFile) return emptyList()
        val a = JSONArray(file.readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            PendingProgress(o.getString("itemId"), o.getString("serverUrl"), o.getString("userId"),
                o.getLong("positionMs"), o.getBoolean("played"), o.getLong("at"))
        }
    }.getOrDefault(emptyList())

    private fun write(list: List<PendingProgress>) = runCatching {
        file.writeText(JSONArray().apply {
            list.forEach { p ->
                put(JSONObject().apply {
                    put("itemId", p.itemId); put("serverUrl", p.serverUrl); put("userId", p.userId)
                    put("positionMs", p.positionMs); put("played", p.played); put("at", p.at)
                })
            }
        }.toString())
    }

    suspend fun pending(): Int = mutex.withLock { read().size }

    /** Onthoud voortgang van een (lokaal) afgespeeld item. */
    suspend fun record(itemId: UUID, positionMs: Long, durationMs: Long?) = withContext(Dispatchers.IO) {
        val s = session.current() ?: return@withContext
        val played = SyncRules.isPlayed(positionMs, durationMs)
        val p = PendingProgress(itemId.toString(), s.serverUrl, s.userId, if (played) 0 else positionMs, played, System.currentTimeMillis())
        mutex.withLock { write(SyncRules.merge(read(), p)) }
    }

    /** Stuurt de wachtrij voor de huidige sessie. Geeft het aantal verstuurde items; netwerkfouten blijven staan. */
    suspend fun sync(): Int = withContext(Dispatchers.IO) {
        val s = session.current() ?: return@withContext 0
        val api = jellyfin.api() ?: return@withContext 0
        val userId = UUID.fromString(s.userId)
        mutex.withLock {
            var sent = 0
            val left = read().filter { p ->
                if (p.serverUrl != s.serverUrl || p.userId != s.userId) return@filter true   // ander account: laten staan
                val id = runCatching { UUID.fromString(p.itemId) }.getOrNull() ?: return@filter false
                try {
                    val server = api.userDataApi.getItemUserData(itemId = id, userId = userId).content
                    if (SyncRules.shouldSend(p.at, SyncRules.toEpochMs(server.lastPlayedDate))) {
                        api.userDataApi.updateItemUserData(
                            itemId = id, userId = userId,
                            data = UpdateUserItemDataDto(
                                playbackPositionTicks = p.positionMs * 10_000,
                                played = p.played,
                                lastPlayedDate = SyncRules.toUtc(p.at),
                            ),
                        )
                        sent++
                    }
                    false
                } catch (e: org.jellyfin.sdk.api.client.exception.InvalidStatusException) {
                    // 404 = item bestaat niet meer: weggooien; andere fouten later opnieuw
                    e.status != 404
                } catch (t: Throwable) {
                    if (t is kotlinx.coroutines.CancellationException) throw t
                    Log.i("HaiMedia", "Voortgang synchroniseren: later opnieuw (${t.javaClass.simpleName})")
                    true
                }
            }
            write(left)
            if (sent > 0) Log.i("HaiMedia", "Offline voortgang gesynchroniseerd: $sent")
            sent
        }
    }
}
