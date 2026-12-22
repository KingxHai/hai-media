package nl.haidonovan.haimedia.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Leest `GET /HaiMedia/Config` van de Hai Media-plugin (`{"features":{"originalAudio":true,…}}`). */
object PluginFeatures {
    /** Start de server films en series in de oorspronkelijke taal? Oudere plugins kennen dit niet = false. */
    fun originalAudio(json: String): Boolean = runCatching {
        val features = (Json.parseToJsonElement(json) as? JsonObject)?.get("features") as? JsonObject
        (features?.get("originalAudio") as? JsonPrimitive)?.content == "true"
    }.getOrDefault(false)
}
