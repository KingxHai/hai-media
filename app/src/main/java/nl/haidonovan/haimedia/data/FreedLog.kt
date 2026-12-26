package nl.haidonovan.haimedia.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

private val Context.freedStore by preferencesDataStore("freed")

/** Eén verwijderde titel of seizoen; [bytes] = 0 als de grootte onbekend was. */
data class Freed(val name: String, val bytes: Long, val at: Long)

/** Alles wat met deze app is opgeruimd: [bytes] en [count] tellen door, [items] zijn de laatste (nieuwste eerst). */
data class FreedTotal(val bytes: Long = 0, val count: Int = 0, val items: List<Freed> = emptyList()) {
    operator fun plus(f: Freed) = FreedTotal(bytes + f.bytes.coerceAtLeast(0), count + 1, (listOf(f) + items).take(KEEP))

    fun toJson(): String = JsonObject(mapOf(
        "bytes" to JsonPrimitive(bytes), "count" to JsonPrimitive(count),
        "items" to JsonArray(items.map { JsonObject(mapOf("name" to JsonPrimitive(it.name), "bytes" to JsonPrimitive(it.bytes), "at" to JsonPrimitive(it.at))) }),
    )).toString()

    companion object {
        const val KEEP = 100
        fun parse(s: String?): FreedTotal = runCatching {
            val o = Json.parseToJsonElement(s!!).jsonObject
            fun JsonObject.long(k: String) = this[k]?.jsonPrimitive?.longOrNull ?: 0L
            FreedTotal(o.long("bytes"), o.long("count").toInt(), o["items"]?.jsonArray.orEmpty().map { it.jsonObject }.map { Freed(it["name"]?.jsonPrimitive?.content.orEmpty(), it.long("bytes"), it.long("at")) })
        }.getOrDefault(FreedTotal())
    }
}

/** Bewaard op dit toestel; Jellyfin zelf weet na het verwijderen niet meer hoe groot iets was. */
class FreedLog(private val ctx: Context) {
    private val key = stringPreferencesKey("total")
    val total: Flow<FreedTotal> = ctx.freedStore.data.map { FreedTotal.parse(it[key]) }
    suspend fun add(name: String, bytes: Long) {
        ctx.freedStore.edit { it[key] = (FreedTotal.parse(it[key]) + Freed(name, bytes, System.currentTimeMillis())).toJson() }
    }
}
