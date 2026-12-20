package nl.haidonovan.haimedia.player.osd

import nl.haidonovan.haimedia.i18n.tr

/**
 * Instelling "Vraag of je nog kijkt" (Ik → Afspelen). [episodes] = na zoveel afleveringen achter elkaar
 * zonder interactie; [timeLimitMs] = of na zoveel speeltijd zonder interactie (wat het eerst komt).
 */
enum class StillWatchingChoice(val key: String, val episodes: Int?, val timeLimitMs: Long?) {
    OFF("uit", null, null),
    AFTER_2("2", 2, 90 * 60_000L),
    AFTER_3("3", 3, 150 * 60_000L),
    AFTER_5("5", 5, 240 * 60_000L);

    val label: String get() = episodes?.let { tr("Na $it afleveringen", "After $it episodes") } ?: tr("Uit", "Off")

    /** Uitleg in het keuzescherm ("of na 2,5 uur zonder iets aan te raken"). */
    val detail: String? get() = timeLimitMs?.let { tr("of na ${hoursText(it)} uur afspelen zonder iets aan te raken", "or after ${hoursText(it)} hours of playback without touching anything") }

    companion object {
        val DEFAULT = AFTER_3
        fun fromKey(k: String?): StillWatchingChoice? = entries.firstOrNull { it.key == k }

        private fun hoursText(ms: Long): String {
            val tenths = (ms / 360_000L).toInt() // uren × 10
            return if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10},${tenths % 10}"
        }
    }
}

/**
 * "Ben je nog aan het kijken?": telt afleveringen en speeltijd sinds de laatste interactie
 * (aanraking, toets, zoeken, paneel, afspelen/pauze via melding of koptelefoon).
 *
 * De speler vraagt het alleen op een grens: op het moment dat hij automatisch de volgende aflevering
 * zou starten (einde aftellen bij de aftiteling, einde van het item, of automatisch overgeslagen
 * aftiteling). Pure logica, unit-getest; de activity voedt hem vanuit de ticker.
 */
class StillWatchingTracker(var choice: StillWatchingChoice = StillWatchingChoice.DEFAULT) {

    /** Afleveringen die tot het einde (of de aftiteling) zijn gekeken sinds de laatste interactie. */
    var episodes = 0
        private set

    /** Afgespeelde tijd sinds de laatste interactie (alleen terwijl er echt werd afgespeeld). */
    var playedMs = 0L
        private set

    /** De gebruiker deed iets: alles op nul. */
    fun onInteraction() {
        episodes = 0
        playedMs = 0L
    }

    /**
     * Er is [deltaMs] afgespeeld (ticker). Grote sprongen (app lag stil, klok verzet) tellen niet:
     * meer dan [MAX_TICK_MS] in één keer is geen ononderbroken kijken.
     */
    fun onPlayed(deltaMs: Long) {
        if (deltaMs in 1..MAX_TICK_MS) playedMs += deltaMs
    }

    /** Is de grens nu bereikt (zonder te tellen)? */
    fun limitReached(): Boolean {
        val n = choice.episodes ?: return false
        val t = choice.timeLimitMs
        return episodes >= n || (t != null && playedMs >= t)
    }

    /**
     * De speler staat op het punt zelf de volgende aflevering te starten. Telt de gekeken aflevering
     * en zegt of hij eerst moet vragen (true = pauzeren en vragen in plaats van doorgaan).
     */
    fun onAutoAdvance(): Boolean {
        episodes++
        return limitReached()
    }

    companion object {
        const val MAX_TICK_MS = 5_000L
        /** Zonder antwoord na zoveel tijd: scherm dimmen (blijft gepauzeerd). */
        const val DIM_AFTER_MS = 60_000L

        /** Moet de vraag-laag het scherm dimmen? [askedAtMs] = moment van vragen. */
        fun dimmed(nowMs: Long, askedAtMs: Long): Boolean = nowMs - askedAtMs >= DIM_AFTER_MS
    }
}
