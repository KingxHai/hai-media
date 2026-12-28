package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.tr

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val Context.seerrStore by preferencesDataStore("seerr")

/**
 * Wat de UI over de koppeling moet weten. [baseUrl] null = geen Jellyseerr ingesteld (standaard: de app kent
 * niemands server). [showTab] = het tabblad Aanvragen tonen (Ik → Aanvragen).
 */
data class SeerrLink(val baseUrl: String?, val linked: Boolean, val displayName: String?, val showTab: Boolean = true) {
    val configured: Boolean get() = baseUrl != null
}

/**
 * Jellyseerr: aanvragen van nieuwe films en series.
 *
 * Inloggen gaat met de Jellyfin-gegevens (`POST /api/v1/auth/jellyfin`) en levert een sessiecookie `connect.sid` op.
 * Alleen die cookie wordt bewaard (DataStore "seerr"), **nooit het wachtwoord**. Bij een 401 wordt de cookie gewist
 * en vraagt de UI opnieuw om te koppelen.
 */
class SeerrRepository(context: Context) {
    private val ds = context.applicationContext.seerrStore
    /** Eigen scope: de stille koppeling na het inloggen moet doorlopen als het loginscherm verdwijnt. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private object Keys {
        val url = stringPreferencesKey("url")
        val cookie = stringPreferencesKey("cookie")
        val name = stringPreferencesKey("display_name")
        /** Jellyfin-server waar dit Seerr-adres bij hoort (andere server = adres en sessie weg). */
        val jellyfin = stringPreferencesKey("jellyfin")
        val showTab = booleanPreferencesKey("show_tab")
    }

    val link: Flow<SeerrLink> = ds.data.map { p ->
        SeerrLink(p[Keys.url], p[Keys.cookie] != null, p[Keys.name], p[Keys.showTab] ?: true)
    }

    private suspend fun baseUrl(): String? = ds.data.first().let { it[Keys.url] }
    private suspend fun cookie(): String? = ds.data.first()[Keys.cookie]

    /** Nieuw adres (leeg = geen Jellyseerr). Een ander adres verbreekt de koppeling. */
    suspend fun setBaseUrl(input: String?) {
        val url = Seerr.normalizeUrl(input)
        ds.edit {
            val old = it[Keys.url]
            if (old != url) { it.remove(Keys.cookie); it.remove(Keys.name) } // ander adres = andere sessie
            if (url == null) it.remove(Keys.url) else it[Keys.url] = url
        }
    }

    suspend fun setShowTab(show: Boolean) { ds.edit { it[Keys.showTab] = show } }

    /**
     * Na inloggen op een Jellyfin-server: hoort het bewaarde Seerr-adres bij een andere server, dan gaan adres en
     * sessie weg (die waren van iemand anders' server). Zelfde server = alles blijft.
     */
    suspend fun bindServer(jellyfinUrl: String) {
        val c = ds.data.first()
        val prev = c[Keys.jellyfin]
        val changed = prev != null && Seerr.host(prev) != Seerr.host(jellyfinUrl)
        val oldCookie = c[Keys.cookie]
        val oldBase = c[Keys.url]
        ds.edit {
            if (changed) { it.remove(Keys.url); it.remove(Keys.cookie); it.remove(Keys.name) }
            else if (prev == null && it[Keys.url] == null && oldBase != null) it[Keys.url] = oldBase // oude installatie vastzetten
            it[Keys.jellyfin] = jellyfinUrl
        }
        if (changed && oldCookie != null && oldBase != null) scope.launch {
            runCatching { call("POST", "/api/v1/auth/logout", body = "{}", cookie = oldCookie, base = oldBase) }
        }
    }

    /** Checkt of er op [input] een Jellyseerr/Overseerr draait; geeft het genormaliseerde adres terug of gooit een leesbare fout. */
    suspend fun checkServer(input: String): String = withContext(Dispatchers.IO) {
        val url = Seerr.normalizeUrl(input) ?: throw SeerrNotConfiguredException()
        val res = runCatching { call("GET", "/api/v1/settings/public", cookie = null, base = url) }.getOrElse {
            throw SeerrHttpException(0, tr("Kan ${Seerr.host(url) ?: url} niet bereiken.", "Can't reach ${Seerr.host(url) ?: url}."))
        }
        val ok = res.status == 200 && runCatching { Seerr.isSeerr(JSONObject(res.body)) }.getOrDefault(false)
        if (!ok) throw SeerrHttpException(res.status, tr("Op ${Seerr.host(url) ?: url} draait geen Jellyseerr of Overseerr.", "There's no Jellyseerr or Overseerr at ${Seerr.host(url) ?: url}."))
        url
    }

    /**
     * Automatisch zoeken: probeert de gangbare adressen naast de Jellyfin-server ([Seerr.guessUrls]) en geeft het
     * eerste terug waarvan Seerr zelf zegt dat hij bij deze Jellyfin hoort. Niets gevonden = null. Raakt niets aan.
     */
    suspend fun detect(jellyfinUrl: String): String? = withContext(Dispatchers.IO) {
        val cands = Seerr.guessUrls(jellyfinUrl)
        val results = cands.map { url ->
            async {
                runCatching {
                    val res = call("GET", "/api/v1/settings/public", cookie = null, base = url, timeoutMs = 4_000)
                    res.status == 200 && Seerr.belongsTo(JSONObject(res.body), jellyfinUrl)
                }.getOrDefault(false)
            }
        }.awaitAll()
        cands.zip(results).firstOrNull { it.second }?.first
    }

    suspend fun unlink() {
        clearCache()
        val c = cookie()
        val base = baseUrl()
        ds.edit {
            if (it[Keys.url] == null && base != null) it[Keys.url] = base // adres blijft, alleen de sessie gaat weg
            it.remove(Keys.cookie); it.remove(Keys.name)
        }
        // Server-sessie op de achtergrond afmelden; uitloggen in de app wacht daar niet op
        if (c != null && base != null) scope.launch { runCatching { call("POST", "/api/v1/auth/logout", body = "{}", cookie = c, base = base) } }
    }

    /** Inloggen met Jellyfin-gegevens; bewaart alleen de sessiecookie. */
    suspend fun login(username: String, password: String): SeerrUser = withContext(Dispatchers.IO) {
        val body = JSONObject().put("username", username).put("password", password).toString()
        val res = call("POST", "/api/v1/auth/jellyfin", body = body, cookie = null)
        if (res.status == 401 || res.status == 403) throw SeerrHttpException(res.status, tr("Gebruikersnaam of wachtwoord klopt niet (of geen toegang tot Jellyseerr)", "Wrong username or password (or no access to Jellyseerr)"))
        if (res.status !in 200..299) throw SeerrHttpException(res.status, Seerr.errorMessage(res.body))
        val sid = res.cookie ?: throw SeerrHttpException(res.status, tr("Jellyseerr gaf geen sessie terug", "Jellyseerr returned no session"))
        val user = Seerr.parseUser(res.body)
        ds.edit { it[Keys.cookie] = sid; it[Keys.name] = user.displayName }
        clearCache()
        user
    }

    /**
     * Na een geslaagde Jellyfin-login: stil ook Seerr koppelen met dezelfde gegevens. Alleen als Seerr met
     * Jellyfin-accounts werkt én naar dezelfde Jellyfin-host wijst ([Seerr.mayLinkSilently]). Fouten worden genegeerd;
     * dan staat er later "Koppel Jellyseerr".
     */
    fun linkSilently(jellyfinServerUrl: String, username: String, password: String) {
        scope.launch { linkSilentlyNow(jellyfinServerUrl, username, password) }
    }

    /**
     * Na elke geslaagde Jellyfin-login (wachtwoord, Quick Connect, demo): Seerr-gegevens van een andere server
     * opruimen ([bindServer]) en, als er een wachtwoord is, stil koppelen. Draait in de eigen scope (het
     * loginscherm verdwijnt meteen).
     */
    fun afterLogin(jellyfinServerUrl: String, username: String?, password: String?) {
        scope.launch {
            runCatching { bindServer(jellyfinServerUrl) }
            if (username != null && password != null) linkSilentlyNow(jellyfinServerUrl, username, password)
        }
    }

    private suspend fun linkSilentlyNow(jellyfinServerUrl: String, username: String, password: String) {
        run {
            runCatching {
                if (cookie() != null) return@runCatching
                if (baseUrl() == null) {
                    // Nog geen adres: kijk of er een Seerr naast deze Jellyfin staat die zegt erbij te horen
                    val found = detect(jellyfinServerUrl) ?: return@runCatching
                    ds.edit { it[Keys.url] = found }
                }
                val settings = call("GET", "/api/v1/settings/public", cookie = null)
                if (settings.status != 200 || !Seerr.mayLinkSilently(JSONObject(settings.body), jellyfinServerUrl)) return@runCatching
                login(username, password)
            }.onFailure { android.util.Log.i("HaiMedia", "Jellyseerr niet stil gekoppeld: ${it.javaClass.simpleName}") }
        }
    }

    suspend fun me(): SeerrUser = Seerr.parseUser(authed("GET", "/api/v1/auth/me"))

    /** Netflix Top 10 met Seerr-titels erbij (rang, titel). Gecachet in het geheugen (6 u); null = niet beschikbaar. */
    /** Per titel alle plekken (een serie kan met meerdere seizoenen in de lijst staan: From #4, #6, #7). */
    data class ResolvedTop10(val countryName: String, val week: String, val tv: List<Pair<List<Int>, SeerrResult>>, val films: List<Pair<List<Int>, SeerrResult>>)
    @Volatile private var top10Cache: Pair<Long, ResolvedTop10>? = null

    suspend fun netflixTop10(): ResolvedTop10? {
        top10Cache?.let { (at, v) -> if (System.currentTimeMillis() - at < 6 * 60 * MIN) return v }
        val top = NetflixTop10.fetch() ?: return null
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        suspend fun resolve(list: List<Top10Entry>, type: SeerrMediaType) = kotlinx.coroutines.coroutineScope {
            list.map { e ->
                async { gate.withPermit { runCatching { searchCached(e.title) }.getOrNull()?.let { NetflixTop10.pick(it, type, e.title) }?.let { e.rank to it } } }
            }.awaitAll().filterNotNull()
                .groupBy { it.second.key }.values.map { g -> g.map { it.first }.sorted() to g.first().second }.sortedBy { it.first.first() }
        }
        val v = ResolvedTop10(top.name, top.week, resolve(top.tv, SeerrMediaType.TV), resolve(top.films, SeerrMediaType.MOVIE))
        if (v.tv.isNotEmpty() || v.films.isNotEmpty()) top10Cache = System.currentTimeMillis() to v
        return v
    }

    /** Zoeken met de GET-cache (voor het opzoeken van bv. de Netflix Top 10; niet voor de zoekbalk). */
    suspend fun searchCached(query: String): List<SeerrResult> =
        Seerr.parseSearch(cachedGet("/api/v1/search?query=${Seerr.encodeQuery(query)}&page=1&language=${nl.haidonovan.haimedia.i18n.I18n.code}", 6 * 60 * MIN))

    suspend fun search(query: String): List<SeerrResult> =
        Seerr.parseSearch(authed("GET", "/api/v1/search?query=${Seerr.encodeQuery(query)}&page=1&language=${nl.haidonovan.haimedia.i18n.I18n.code}"))

    /** Ontdekken (lege zoekbalk): trending, populair, binnenkort. Eerste pagina (20 titels), Nederlands. */
    suspend fun discover(kind: SeerrDiscover): List<SeerrResult> =
        Seerr.parseDiscover(authed("GET", if (SeerrExplore.filtersByLanguage(kind.path)) "${kind.path}?page=1" else "${kind.path}?page=1&language=${nl.haidonovan.haimedia.i18n.I18n.code}"))

    suspend fun details(type: SeerrMediaType, tmdbId: Int): SeerrDetails =
        Seerr.parseDetails(authed("GET", "/api/v1/${type.api}/$tmdbId?language=${nl.haidonovan.haimedia.i18n.I18n.code}"), type)

    /**
     * Echte aanvraag. Let op: met auto-approve start dit op de server meteen downloads in Radarr/Sonarr.
     * Nooit aanroepen vanuit tests; de payload wordt getest via [Seerr.requestPayload].
     * Geeft de nieuwe status terug; gooit [SeerrHttpException] met een leesbare melding bij een fout.
     */
    suspend fun request(type: SeerrMediaType, tmdbId: Int, seasons: SeasonChoice): SeerrStatus = withContext(Dispatchers.IO) {
        val c = cookie() ?: throw SeerrAuthException()
        val res = call("POST", "/api/v1/request", body = Seerr.requestPayload(type, tmdbId, seasons), cookie = c)
        if (res.status == 401) { dropCookie(); throw SeerrAuthException() }
        // 202 = "No seasons available to request" (geen fout-status, maar ook geen aanvraag)
        if (res.status != 201 && res.status != 200) {
            val msg = Seerr.errorMessage(res.body)
            throw SeerrHttpException(res.status, Seerr.requestErrorText(res.status, msg))
        }
        Seerr.statusAfterRequest(res.body)
    }

    /**
     * Beheer: haal een titel uit Radarr/Sonarr (inclusief bestanden, zodat hij niet opnieuw gedownload wordt) en wis
     * daarna Jellyseerrs eigen gegevens ervan (dan staat hij niet meer op "beschikbaar" en is hij weer aan te vragen).
     * Vereist beheerrechten in Jellyseerr. Gooit nooit: de uitkomst staat in [SeerrRemoval].
     */
    suspend fun removeEverywhere(type: SeerrMediaType, tmdbId: Int): SeerrRemoval = withContext(Dispatchers.IO) {
        val c = cookie() ?: return@withContext SeerrRemoval(SeerrRemoval.Step.NOT_LINKED)
        val info = call("GET", "/api/v1/${type.api}/$tmdbId", cookie = c)
        if (info.status == 401) { dropCookie(); return@withContext SeerrRemoval(SeerrRemoval.Step.NOT_LINKED) }
        val id = Seerr.mediaRecordId(info.body) ?: return@withContext SeerrRemoval(SeerrRemoval.Step.NOT_TRACKED)
        val arr = call("DELETE", "/api/v1/media/$id/file", cookie = c)
        if (arr.status == 403) return@withContext SeerrRemoval(SeerrRemoval.Step.NO_RIGHTS)
        val fromArr = arr.status in 200..299
        val cleared = call("DELETE", "/api/v1/media/$id", cookie = c).status in 200..299
        for (k in cache.keys.toList()) if (k.contains("/$tmdbId")) cache.remove(k)
        SeerrRemoval(if (fromArr) SeerrRemoval.Step.REMOVED else SeerrRemoval.Step.NOT_IN_ARR, cleared, if (fromArr) null else Seerr.errorMessage(arr.body))
    }

    /** Meld een probleem met een beschikbare titel (Jellyseerr "issue"). Gooit [SeerrHttpException] met een leesbare melding. */
    suspend fun reportIssue(mediaId: Int, type: SeerrIssueType, message: String, season: Int) = withContext(Dispatchers.IO) {
        val c = cookie() ?: throw SeerrAuthException()
        val res = call("POST", "/api/v1/issue", body = Seerr.issuePayload(mediaId, type, message, season), cookie = c)
        if (res.status == 401) { dropCookie(); throw SeerrAuthException() }
        if (res.status == 403) throw SeerrHttpException(403, tr("Je account mag geen problemen melden", "Your account isn't allowed to report issues"))
        if (res.status !in 200..299) throw SeerrHttpException(res.status, Seerr.errorMessage(res.body))
    }

    /** Eigen aanvragen, nieuwste eerst. */
    suspend fun myRequests(userId: Int, take: Int = 30): List<SeerrRequest> =
        Seerr.parseRequests(authed("GET", "/api/v1/request?take=$take&skip=0&filter=all&sort=added&requestedBy=$userId"))

    /** Uitzenddatums van de afleveringen van een seizoen (null = nog onbekend). */
    suspend fun airDates(tmdbId: Int, season: Int): List<java.time.LocalDate?> =
        RequestStatus.parseAirDates(cachedGet("/api/v1/tv/$tmdbId/season/$season?language=$lang", ttlMs = 60 * MIN))

    // --- Ontdekken (rijen, tegels, titelpagina) ------------------------------------------------

    private val lang get() = nl.haidonovan.haimedia.i18n.I18n.code
    private fun today() = java.time.LocalDate.now().toString()

    /** Een lijstpagina (discover, genre, studio, zender, aanbevelingen). Gecachet. */
    suspend fun page(source: BrowseSource, page: Int = 1): SeerrPage {
        if (!source.paged) {
            val c = collection((source as BrowseSource.Collection).id)
            return SeerrPage(c.parts, 1, 1)
        }
        val p = SeerrExplore.parsePage(cachedGet(source.path(page, lang)))
        return p.copy(results = p.results.filter(source::keep))
    }

    /** Genres met achtergronden (genreslider); valt terug op de kale genrelijst. */
    suspend fun genres(type: SeerrMediaType): List<SeerrGenre> = SeerrExplore.distinctBackdrops(runCatching {
        SeerrExplore.parseGenres(cachedGet("/api/v1/discover/genreslider/${type.api}?language=$lang", ttlMs = DAY))
    }.getOrElse {
        if (it is kotlinx.coroutines.CancellationException || it is SeerrAuthException) throw it
        SeerrExplore.parseGenres(cachedGet("/api/v1/genres/${type.api}?language=$lang", ttlMs = DAY))
    })

    /** Volledige details voor de titelpagina (cast, trailer, aanbieders NL …). Kort gecachet: de status kan veranderen. */
    suspend fun title(type: SeerrMediaType, tmdbId: Int, fresh: Boolean = false): SeerrDetails {
        val path = "/api/v1/${type.api}/$tmdbId?language=$lang"
        if (fresh) cache.remove(path)
        return Seerr.parseDetails(cachedGet(path, ttlMs = 5 * MIN), type)
    }

    /** RT/IMDb; leeg als Seerr niets heeft (of de route niet kent). */
    suspend fun ratings(type: SeerrMediaType, tmdbId: Int): SeerrRatings {
        val paths = if (type == SeerrMediaType.MOVIE) listOf("/api/v1/movie/$tmdbId/ratingscombined", "/api/v1/movie/$tmdbId/ratings")
            else listOf("/api/v1/tv/$tmdbId/ratings")
        for (p in paths) {
            val r = runCatching { SeerrExplore.parseRatings(cachedGet(p, ttlMs = DAY)) }
            r.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException || it is SeerrAuthException) throw it }
            r.getOrNull()?.takeIf { !it.isEmpty }?.let { return it }
        }
        return SeerrRatings()
    }

    /** "Meer zoals dit": aanbevelingen, anders vergelijkbaar. */
    suspend fun moreLike(type: SeerrMediaType, tmdbId: Int): List<SeerrResult> {
        val rec = runCatching { page(BrowseSource.Recommendations(type, tmdbId)).results }.getOrDefault(emptyList())
        if (rec.isNotEmpty()) return rec
        return runCatching { SeerrExplore.parsePage(cachedGet("/api/v1/${type.api}/$tmdbId/similar?page=1&language=$lang")).results }.getOrDefault(emptyList())
    }

    suspend fun collection(id: Int): SeerrCollection =
        SeerrExplore.parseCollection(cachedGet("/api/v1/collection/$id?language=$lang"), today())

    /** Collectie-id van een film (of null); lang gecachet, want dat verandert niet. */
    suspend fun movieCollectionId(tmdbId: Int): Int? =
        SeerrExplore.collectionId(cachedGet("/api/v1/movie/$tmdbId?language=$lang", ttlMs = 5 * MIN))

    /** Ingelogde Seerr-gebruiker (rechten), gecachet zolang de koppeling blijft. */
    @Volatile private var meCache: SeerrUser? = null
    suspend fun meCached(): SeerrUser = meCache ?: me().also { meCache = it }

    /** Status na een aanvraag in deze sessie (sleutel = [SeerrResult.key]), zodat rijen en pagina's meteen kloppen. */
    val statusOverrides = kotlinx.coroutines.flow.MutableStateFlow<Map<String, SeerrStatus>>(emptyMap())
    fun setStatus(key: String, status: SeerrStatus) { statusOverrides.value = statusOverrides.value + (key to status) }

    // Eenvoudige geheugencache voor GET's: tabbladwissels en terug-navigatie laden niet alles opnieuw.
    private class Cached(val body: String, val at: Long)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Cached>()
    private companion object { const val MIN = 60_000L; const val DAY = 24 * 60 * MIN }

    /** Leeg de cache (na koppelen/ontkoppelen of "vernieuwen"). */
    fun clearCache() { cache.clear(); meCache = null }

    private suspend fun cachedGet(path: String, ttlMs: Long = 30 * MIN): String {
        val now = System.currentTimeMillis()
        cache[path]?.takeIf { now - it.at < ttlMs }?.let { return it.body }
        val body = authed("GET", path)
        cache[path] = Cached(body, now)
        return body
    }

    // --- HTTP -----------------------------------------------------------------------------

    private suspend fun dropCookie() = ds.edit { it.remove(Keys.cookie) }

    /** GET/POST met de sessiecookie; 401 = cookie weg + [SeerrAuthException]. */
    private suspend fun authed(method: String, path: String): String = withContext(Dispatchers.IO) {
        val c = cookie() ?: throw SeerrAuthException()
        val res = call(method, path, cookie = c)
        if (res.status == 401 || res.status == 403 && path.startsWith("/api/v1/auth/me")) { dropCookie(); throw SeerrAuthException() }
        if (res.status !in 200..299) throw SeerrHttpException(res.status, Seerr.errorMessage(res.body))
        res.body
    }

    private class Res(val status: Int, val body: String, val cookie: String?)

    private suspend fun call(
        method: String, path: String, body: String? = null, cookie: String?,
        base: String? = null, timeoutMs: Int = 10_000,
    ): Res = withContext(Dispatchers.IO) {
        val root = base ?: baseUrl() ?: throw SeerrNotConfiguredException()
        val c = (URL(root + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs * 2
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            if (cookie != null) setRequestProperty("Cookie", cookie)
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) c.outputStream.use { it.write(body.toByteArray()) }
            val status = c.responseCode
            val text = (if (status < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val sid = c.headerFields.entries.filter { it.key.equals("Set-Cookie", ignoreCase = true) }
                .flatMap { it.value }.map { it.substringBefore(';').trim() }
                .firstOrNull { it.startsWith("connect.sid=") }
            Res(status, text, sid)
        } finally {
            c.disconnect()
        }
    }
}

/** Outcome of [SeerrRepository.removeEverywhere]. */
data class SeerrRemoval(val step: Step, val cleared: Boolean = false, val detail: String? = null) {
    enum class Step { REMOVED, NOT_IN_ARR, NOT_TRACKED, NO_RIGHTS, NOT_LINKED }

    /** Short line for the user after a delete. */
    val text: String get() = when (step) {
        Step.REMOVED -> nl.haidonovan.haimedia.i18n.tr("Ook uit Radarr/Sonarr gehaald", "Also removed from Radarr/Sonarr")
        Step.NOT_IN_ARR -> nl.haidonovan.haimedia.i18n.tr("Niet gevonden in Radarr/Sonarr", "Not found in Radarr/Sonarr") + (detail?.let { " ($it)" } ?: "")
        Step.NOT_TRACKED -> nl.haidonovan.haimedia.i18n.tr("Jellyseerr kent deze titel niet: kijk zelf in Radarr/Sonarr", "Jellyseerr doesn't know this title: check Radarr/Sonarr yourself")
        Step.NO_RIGHTS -> nl.haidonovan.haimedia.i18n.tr("Je Jellyseerr-account mag dit niet (beheerrechten nodig)", "Your Jellyseerr account isn't allowed to (needs manage rights)")
        Step.NOT_LINKED -> nl.haidonovan.haimedia.i18n.tr("Jellyseerr niet gekoppeld: kijk zelf in Radarr/Sonarr", "Jellyseerr not linked: check Radarr/Sonarr yourself")
    }
}
