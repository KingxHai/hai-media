package nl.haidonovan.haimedia.player.cast

import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.player.Quality
import java.net.URI
import java.net.URLEncoder

/**
 * Adressen voor de Chromecast (puur Kotlin, unit-getest).
 *
 * De Chromecast haalt de stream zelf op, zonder onze headers. Daarom staat het token als `api_key` in elk adres
 * (stream, HLS-playlist, ondertitel). Zulke adressen nooit loggen.
 */
object CastUrls {

    /** Direct play: het originele bestand, statisch (de Chromecast kan zelf zoeken met Range-verzoeken). */
    fun direct(
        base: String, itemId: String, mediaSourceId: String, container: String?, token: String,
        deviceId: String, playSessionId: String?, tag: String?,
    ): String = buildString {
        append(base.trimEnd('/')).append("/Videos/").append(itemId).append("/stream")
        container(container)?.let { append('.').append(it) }
        append("?static=true&mediaSourceId=").append(enc(mediaSourceId))
        append("&deviceId=").append(enc(deviceId))
        playSessionId?.let { append("&playSessionId=").append(enc(it)) }
        tag?.let { append("&tag=").append(enc(it)) }
        append("&api_key=").append(enc(token))
    }

    /** Transcode: de `TranscodingUrl` van de server, absoluut, met de kwaliteitslimieten en het token. */
    fun transcode(base: String, transcodingUrl: String, token: String, q: Quality): String =
        withApiKey(absolute(base, Quality.withLimits(transcodingUrl, q)), token)

    /** Ondertitel als WebVTT (de server zet tekstformaten om). [deliveryUrl] van de server gaat voor. */
    fun subtitle(base: String, deliveryUrl: String?, itemId: String, mediaSourceId: String, index: Int, token: String): String =
        withApiKey(absolute(base, deliveryUrl ?: "/Videos/$itemId/$mediaSourceId/Subtitles/$index/0/Stream.vtt"), token)

    fun absolute(base: String, path: String): String =
        if (path.startsWith("http://", true) || path.startsWith("https://", true)) path
        else base.trimEnd('/') + "/" + path.trimStart('/')

    /** Voegt `api_key` toe, tenzij er al een token in de query staat (`api_key` of `ApiKey`, hoofdletterongevoelig). */
    fun withApiKey(url: String, token: String): String {
        val query = url.substringAfter('?', "")
        val keys = query.split('&').map { it.substringBefore('=').lowercase() }
        if ("api_key" in keys || "apikey" in keys) return url
        return url + (if ('?' in url) "&" else "?") + "api_key=" + enc(token)
    }

    /** MIME-type voor de Chromecast. */
    fun mimeType(container: String?, isHls: Boolean): String = when {
        isHls -> "application/x-mpegURL"
        else -> when (container(container)) {
            "webm" -> "video/webm"
            "mkv", "matroska" -> "video/x-matroska"
            "mp3" -> "audio/mpeg"
            "m4a", "aac" -> "audio/mp4"
            else -> "video/mp4"
        }
    }

    /**
     * Eén containernaam uit wat de server meldt; ffprobe geeft soms een lijst ("mov,mp4,m4a,3gp,3g2,mj2").
     * mp4/webm gaan voor, anders de eerste.
     */
    fun container(raw: String?): String? {
        val parts = raw?.lowercase()?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        return when {
            parts.isEmpty() -> null
            "mp4" in parts -> "mp4"
            "webm" in parts -> "webm"
            else -> parts.first()
        }
    }

    enum class Reach { OK, LOOPBACK, EMULATOR_HOST }

    /**
     * Kan een Chromecast dit serveradres in principe bereiken? `localhost`/127.x/::1 wijzen op de telefoon zelf,
     * 10.0.2.2 is het emulator-adres van de pc. Een LAN-adres werkt alleen op hetzelfde netwerk (niet te controleren).
     */
    fun reach(serverUrl: String): Reach {
        val host = runCatching { URI(serverUrl.trim()).host }.getOrNull()?.lowercase()?.trim('[', ']') ?: return Reach.OK
        return when {
            host == "localhost" || host.endsWith(".localhost") || host == "::1" || host.startsWith("127.") -> Reach.LOOPBACK
            host == "10.0.2.2" -> Reach.EMULATOR_HOST
            else -> Reach.OK
        }
    }

    /** Privé-adres (thuisnetwerk): de Chromecast moet op hetzelfde netwerk zitten. */
    fun isPrivateLan(serverUrl: String): Boolean {
        val host = runCatching { URI(serverUrl.trim()).host }.getOrNull()?.lowercase() ?: return false
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true
        val p = host.split('.').mapNotNull { it.toIntOrNull() }
        if (p.size != 4) return false
        return p[0] == 10 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}

/** Uitleg voor de gebruiker als casten niet lukt (puur, unit-getest). */
object CastHints {
    /** Vóór het laden: dit serveradres kan een Chromecast nooit bereiken; null = proberen. */
    fun unreachable(serverUrl: String): String? = when (CastUrls.reach(serverUrl)) {
        CastUrls.Reach.LOOPBACK -> tr(
            "De Chromecast kan $serverUrl niet bereiken: dat adres wijst naar je telefoon zelf. Log in met het netwerkadres van je server (bv. 192.168.1.10:8096).",
            "The Chromecast can't reach $serverUrl: that address points to your phone itself. Sign in with your server's network address (e.g. 192.168.1.10:8096).",
        )
        CastUrls.Reach.EMULATOR_HOST -> tr(
            "De Chromecast kan $serverUrl niet bereiken (emulator-adres). Log in met het netwerkadres van je server.",
            "The Chromecast can't reach $serverUrl (emulator address). Sign in with your server's network address.",
        )
        CastUrls.Reach.OK -> null
    }

    /**
     * Uitleg bij een receiver-fout (MediaError.detailedErrorCode; puur, getest). 100–199 = de mediaspeler op de
     * Chromecast (formaat/decoder), 300–399 = netwerk/playlist/segment (server, proxy of Cloudflare weigert of is
     * onbereikbaar). null = geen code.
     */
    fun explain(code: Int?, transcoding: Boolean): String? = when (code) {
        null -> null
        in 100..199 -> if (transcoding) tr(
            "De Chromecast kon de omgezette video niet afspelen (code $code). Mogelijk ging het omzetten op de server mis (bv. 4K HDR naar 1080p).",
            "The Chromecast couldn't play the converted video (code $code). Converting on the server may have failed (e.g. 4K HDR to 1080p).",
        ) else tr(
            "De Chromecast speelt dit bestand niet af (code $code).",
            "The Chromecast can't play this file (code $code).",
        )
        in 300..399 -> tr(
            "De Chromecast kon (een deel van) de stream niet ophalen (code $code). De server, een proxy of Cloudflare weigerde het verzoek of was niet bereikbaar.",
            "The Chromecast couldn't fetch (part of) the stream (code $code). The server, a proxy or Cloudflare refused the request or couldn't be reached.",
        )
        else -> tr("Foutcode van de Chromecast: $code.", "Chromecast error code: $code.")
    }

    /** Na een mislukte poging: waarschijnlijk kan de tv de server niet bereiken. */
    fun loadFailed(serverUrl: String): String = if (CastUrls.isPrivateLan(serverUrl)) tr(
        "De Chromecast kon de video niet laden. Zit hij op hetzelfde netwerk als de server ($serverUrl)?",
        "The Chromecast couldn't load the video. Is it on the same network as the server ($serverUrl)?",
    ) else tr(
        "De Chromecast kon de video niet laden. Kan de tv $serverUrl bereiken?",
        "The Chromecast couldn't load the video. Can the TV reach $serverUrl?",
    )
}
