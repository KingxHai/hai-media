package nl.haidonovan.haimedia.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale

/**
 * Netflix Top 10 per land: de officiële wekelijkse cijfers (netflix.com/tudum/top10), klein gemaakt door
 * `docs/site/api/netflix-top10.php` op haimedia.nl (het bronbestand is 33 MB). Alleen de landcode gaat mee.
 */
data class Top10Entry(val rank: Int, val title: String, val season: String?, val weeks: Int)
data class Top10(val country: String, val name: String, val week: String, val films: List<Top10Entry>, val tv: List<Top10Entry>)

object NetflixTop10 {
    const val URL_BASE = "https://haimedia.nl/api/netflix-top10.php"

    fun parse(json: String): Top10? = runCatching {
        val o = JSONObject(json)
        fun list(key: String) = o.optJSONArray(key)?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                a.optJSONObject(i)?.let { e ->
                    Top10Entry(e.optInt("rank"), e.optString("title"), e.optString("season").takeIf { it.isNotBlank() && it != "null" }, e.optInt("weeks"))
                }
            }.filter { it.rank > 0 && it.title.isNotBlank() }.sortedBy { it.rank }
        }.orEmpty()
        Top10(o.optString("country"), o.optString("name"), o.optString("week"), list("films"), list("tv"))
    }.getOrNull()?.takeIf { it.films.isNotEmpty() || it.tv.isNotEmpty() }

    /** Land van de telefoon ("NL"); zonder land: Nederland (de thuismarkt van Hai Media). */
    fun phoneCountry(): String = Locale.getDefault().country.takeIf { it.length == 2 } ?: "NL"

    /** Ophalen voor [country]; land onbekend bij Netflix (404) → VS als terugval. */
    suspend fun fetch(country: String = phoneCountry()): Top10? = withContext(Dispatchers.IO) {
        get("$URL_BASE?country=$country")?.let(::parse) ?: if (country != "US") get("$URL_BASE?country=US")?.let(::parse) else null
    }

    private fun get(url: String): String? = runCatching {
        val c = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 8000; readTimeout = 15000 }
        try { if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null } finally { c.disconnect() }
    }.getOrNull()

    /** Titel vergelijkbaar maken: kleine letters, zonder accenten, leestekens en "the"-voorvoegsel. */
    fun norm(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT).replace("&", "and").replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        .removePrefix("the ")

    /**
     * Juiste Seerr-titel bij een Netflix-titel: zelfde soort (film/serie), liefst exact dezelfde naam; anders de eerste
     * van die soort waarvan de naam begint met of bevat wat Netflix noemt. Niets passends → null (rij slaat hem over).
     */
    fun pick(results: List<SeerrResult>, type: SeerrMediaType, title: String): SeerrResult? {
        val want = norm(title)
        val same = results.filter { it.type == type }
        return same.firstOrNull { norm(it.title) == want }
            ?: same.firstOrNull { val n = norm(it.title); n.startsWith(want) || want.startsWith(n) || n.contains(want) }
    }
}
