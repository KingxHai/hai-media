package nl.haidonovan.haimedia.download

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Lijst van downloads als één JSON-bestand in `filesDir` (geen Room nodig: tientallen items, zelden geschreven).
 * Lezen uit het geheugen via [entries]; elke wijziging schrijft het bestand atomair opnieuw.
 */
class DownloadStore(context: Context) {
    private val file = File(context.filesDir, "downloads.json")
    private val lock = Any()
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<DownloadEntry>> = _entries

    private fun load(): List<DownloadEntry> =
        runCatching { if (file.isFile) DownloadEntry.listFromJson(file.readText()) else emptyList() }.getOrDefault(emptyList())

    fun get(itemId: String): DownloadEntry? = _entries.value.firstOrNull { it.itemId == itemId }

    fun all(): List<DownloadEntry> = _entries.value

    /** Voegt toe of vervangt (op itemId). */
    fun put(entry: DownloadEntry) = mutate { list -> list.filterNot { it.itemId == entry.itemId } + entry }

    /** Werkt één entry bij; niets als hij (inmiddels) weg is. */
    fun update(itemId: String, change: (DownloadEntry) -> DownloadEntry) =
        mutate { list -> list.map { if (it.itemId == itemId) change(it) else it } }

    fun remove(itemId: String) = mutate { list -> list.filterNot { it.itemId == itemId } }

    private fun mutate(change: (List<DownloadEntry>) -> List<DownloadEntry>) = synchronized(lock) {
        val next = change(_entries.value)
        if (next == _entries.value) return@synchronized
        _entries.value = next
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(DownloadEntry.listToJson(next))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }.onFailure { android.util.Log.w("HaiMedia", "downloads.json schrijven mislukt", it) }
    }
}
