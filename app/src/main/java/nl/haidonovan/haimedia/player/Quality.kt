package nl.haidonovan.haimedia.player

import nl.haidonovan.haimedia.i18n.tr

import kotlin.math.abs
import kotlin.math.ln

/**
 * Kwaliteit in plaats van een kale bitrate: elke stand is een resolutie plus een bijpassende
 * maximale bitrate. "Origineel" = geen limiet (direct afspelen waar mogelijk).
 * Puur Kotlin (unit-getest); de speler en de instellingen gebruiken dezelfde lijst.
 *
 * Bitrates zijn ruim gekozen voor H.264 bij transcoden (de server encodeert meestal naar H.264):
 * 4K ≈ 60, 1440p ≈ 25, 1080p hoog ≈ 20, 1080p ≈ 10, 720p ≈ 5, 480p ≈ 2 Mbit/s (360p is weggehaald in 0.11.11; wie hem had, krijgt 480p).
 */
enum class Quality(
    /** Opslagsleutel in DataStore (nooit wijzigen). */
    val key: String,
    private val baseLabel: String,
    /** bits/s; `null` = geen limiet. */
    val maxBitrate: Int?,
    /** Max beeldhoogte; `null` = geen limiet. */
    val maxHeight: Int?,
    /** Max beeldbreedte (16:9 bij [maxHeight]); `null` = geen limiet. */
    val maxWidth: Int?,
) {
    ORIGINAL("origineel", "Origineel", null, null, null),   // label vertaald in [label]
    UHD("2160p", "4K", 60_000_000, 2160, 3840),
    QHD("1440p", "1440p", 25_000_000, 1440, 2560),
    FHD_HIGH("1080p_hoog", "1080p · hoog", 20_000_000, 1080, 1920),
    FHD("1080p", "1080p", 10_000_000, 1080, 1920),
    HD("720p", "720p", 5_000_000, 720, 1280),
    SD("480p", "480p", 2_000_000, 480, 854);

    /** Naam in de app-taal ("Origineel"/"Original", "1080p · hoog"/"1080p · high"). */
    val label: String get() = when (this) {
        ORIGINAL -> tr("Origineel", "Original")
        FHD_HIGH -> tr("1080p · hoog", "1080p · high")
        else -> baseLabel
    }

    /** Kleine tweede regel: "10 Mbit/s" of uitleg bij Origineel. */
    val detail: String get() = detail(showData = false)

    /** Met [showData] (alleen op mobiele data): "10 Mbit/s · ≈ 4,5 GB per uur". */
    fun detail(showData: Boolean): String = maxBitrate?.let { if (showData) "${mbit(it)} · ≈ ${gbPerHour(it)} ${tr("per uur", "per hour")}" else mbit(it) }
        ?: tr("geen limiet · direct waar mogelijk", "no limit · direct where possible")

    /** Voor in het signaalpad/afspeelinfo: "1080p · 10 Mbit/s" of "Origineel". */
    val fullLabel: String get() = maxBitrate?.let { "$label · ${mbit(it)}" } ?: label

    companion object {
        /** Standaard (geen voorkeur ingesteld). */
        val DEFAULT = ORIGINAL

        fun fromKey(key: String?): Quality? = if (key == "360p") SD else entries.firstOrNull { it.key == key }

        /**
         * Migratie van de oude instelling "Maximale bitrate": de dichtstbijzijnde stand (logaritmisch,
         * want 8 → 10 Mbit/s voelt dichterbij dan 8 → 4). Bij gelijke afstand de lagere stand, zodat de
         * oude limiet niet onverwacht omhoog gaat. `null`/0 = geen limiet = Origineel.
         */
        fun fromBitrate(bps: Int?): Quality {
            if (bps == null || bps <= 0) return ORIGINAL
            val limited = entries.filter { it.maxBitrate != null }
            return limited.minWith(
                compareBy<Quality> { abs(ln(it.maxBitrate!!.toDouble() / bps)) }.thenBy { it.maxBitrate!! }
            )
        }

        /**
         * Resolutieniveau van de bron (hoogte van de klasse waar hij in valt), ook voor "scope"-films
         * als 1920×800 (= 1080p) en 3840×1600 (= 4K).
         */
        fun sourceTier(width: Int?, height: Int?): Int? {
            val w = width ?: 0
            val h = height ?: 0
            if (w <= 0 && h <= 0) return null
            return when {
                w >= 3200 || h >= 2000 -> 2160
                w >= 2400 || h >= 1300 -> 1440
                w >= 1800 || h >= 1000 -> 1080
                w >= 1200 || h >= 700 -> 720
                w >= 800 || h >= 460 -> 480
                else -> 360
            }
        }

        /**
         * Standen die zinvol zijn voor deze bron: alles hoger dan de bron valt weg (op 1080p heeft 4K
         * geen zin), Origineel blijft altijd. Onbekende bron = alles tonen.
         */
        fun choicesFor(width: Int?, height: Int?): List<Quality> {
            val tier = sourceTier(width, height) ?: return entries.toList()
            return entries.filter { it == ORIGINAL || it.maxHeight!! <= tier }
        }

        /**
         * Beperkt deze stand de bron echt (te hoge resolutie of bitrate)? Dan zet de server om vanwege
         * de gekozen kwaliteit.
         */
        fun limits(q: Quality, width: Int?, height: Int?, bitrate: Int?): Boolean {
            if (q == ORIGINAL) return false
            val tier = sourceTier(width, height)
            if (tier != null && tier > q.maxHeight!!) return true
            return bitrate != null && bitrate > q.maxBitrate!!
        }

        /** Standaardkwaliteit voor het huidige netwerk (mobiele data of thuis/wifi/ethernet). */
        fun forNetwork(wifi: Quality, mobile: Quality, onMobileData: Boolean): Quality = if (onMobileData) mobile else wifi

        /**
         * Zekerheid voor de resolutielimiet: de server neemt Width/Height uit het DeviceProfile over in de
         * transcode-URL (`MaxWidth`/`MaxHeight`); staat het er niet in, dan voegen we het toe.
         */
        fun withLimits(transcodingUrl: String, q: Quality): String {
            if (q.maxHeight == null) return transcodingUrl
            val query = transcodingUrl.substringAfter('?', "").lowercase()
            val keys = query.split('&').map { it.substringBefore('=') }.toSet()
            val sb = StringBuilder(transcodingUrl)
            var sep = if ('?' in transcodingUrl) "&" else "?"
            if ("maxheight" !in keys) { sb.append(sep).append("MaxHeight=").append(q.maxHeight); sep = "&" }
            if ("maxwidth" !in keys) sb.append(sep).append("MaxWidth=").append(q.maxWidth)
            return sb.toString()
        }

        fun mbit(bps: Int): String {
            val m = bps / 1_000_000.0
            return String.format(nl.haidonovan.haimedia.i18n.I18n.locale, if (m % 1.0 == 0.0) "%.0f Mbit/s" else "%.1f Mbit/s", m)
        }

        /** Dataverbruik bij volle bitrate: 10 Mbit/s → "4,5 GB", 1 Mbit/s → "450 MB". */
        fun gbPerHour(bps: Int): String {
            val gb = bps * 3600.0 / 8 / 1_000_000_000
            val loc = nl.haidonovan.haimedia.i18n.I18n.locale
            return when {
                gb < 1 -> String.format(loc, "%.0f MB", gb * 1000)
                gb < 10 && Math.round(gb * 10) % 10 != 0L -> String.format(loc, "%.1f GB", gb)
                else -> String.format(loc, "%.0f GB", gb)
            }
        }

        /** Standaard op mobiele data als er nog niets is ingesteld (Origineel kan een databundel leegtrekken). */
        val MOBILE_DEFAULT = FHD
    }
}
