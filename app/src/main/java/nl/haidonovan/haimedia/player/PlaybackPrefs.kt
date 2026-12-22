package nl.haidonovan.haimedia.player

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import nl.haidonovan.haimedia.player.osd.SegmentKind
import nl.haidonovan.haimedia.player.osd.StillWatchingChoice

private val Context.playbackDataStore by preferencesDataStore("playback")

/**
 * Afspeelinstellingen (DataStore "playback"). Goedkoop om aan te maken: elke instantie deelt
 * dezelfde DataStore, dus `PlaybackPrefs(context)` mag overal gebruikt worden.
 *
 * Publieke API (voor het instellingenscherm):
 * - `settings: Flow<PlaybackSettings>` — alle waarden, live (voor Compose: `collectAsState`).
 * - `suspend fun current(): PlaybackSettings` — eenmalig lezen.
 * - `suspend fun setQuality(mobile: Boolean, q: Quality)` — standaardkwaliteit voor thuis (wifi/ethernet)
 *   of mobiele data (zie [Quality]); standaard beide Origineel. De speler kiest per start via
 *   ConnectivityManager welke geldt; in de speler kun je per sessie een andere kiezen.
 *   De oude instelling "max_bitrate" wordt bij het lezen omgezet naar de dichtstbijzijnde stand
 *   (voor beide netwerken) en verdwijnt zodra je een kwaliteit kiest.
 * - `suspend fun setPassthrough(enabled: Boolean)` — audio-passthrough (AC3/E-AC3/DTS/TrueHD via HDMI)
 *   aan/uit. Standaard aan; alleen actief als het apparaat het echt ondersteunt.
 * - `suspend fun setPreferOriginalLanguage(enabled: Boolean)` — bij geen serverinstelling eerst het
 *   audiospoor in de originele taal kiezen (en geen ondertitels als die al in je eigen taal is).
 *   Standaard uit.
 *
 * - `suspend fun setAutoSkip(kind: SegmentKind, enabled: Boolean)` — segment automatisch overslaan
 *   (intro/recap/aftiteling/…); standaard alles uit (dan alleen de knop).
 * - `suspend fun setAutoPlayNext(enabled: Boolean)` — volgende aflevering na aftellen; standaard aan.
 * - `suspend fun setEngine(choice: EngineChoice)` — standaard speler-engine (Automatisch/Media3/mpv);
 *   in de speler per sessie te wijzigen (⋯ → Speler).
 * - `suspend fun setStillWatching(choice: StillWatchingChoice)` — "Ben je nog aan het kijken?" na 2/3/5
 *   afleveringen (of 1,5/2,5/4 uur) zonder interactie, of Uit; standaard na 3.
 * - `suspend fun setBuffer(choice: BufferChoice)` — buffer Automatisch/Normaal/Groot (zie [BufferPolicy]);
 *   standaard Automatisch = Groot op wifi, Normaal op mobiele data.
 * - `suspend fun setDv7To81(enabled: Boolean)` — Dolby Vision 7 → 8.1 omzetten ([DolbyVisionP7]); standaard aan,
 *   alleen zinvol (en in Instellingen zichtbaar) op apparaten met een DV-decoder voor profiel 8 en niet 7.
 * - `suspend fun sync(key: String)` / `setSync(key, SyncOffsets)` — audio-vertraging en
 *   ondertitel-verschuiving per serie (key = serie-id, of item-id bij films).
 *
 * Wijzigingen gelden vanaf het volgende afspelen (het DeviceProfile wordt per start opgebouwd).
 */
class PlaybackPrefs(context: Context) {
    private val store = context.applicationContext.playbackDataStore

    private object Keys {
        /** Oud (0.2/0.3): alleen nog gelezen voor de migratie naar [qualityWifi]/[qualityMobile]. */
        val legacyMaxBitrate = intPreferencesKey("max_bitrate")
        val qualityWifi = stringPreferencesKey("quality_wifi")
        val qualityMobile = stringPreferencesKey("quality_mobile")
        val passthrough = booleanPreferencesKey("audio_passthrough")
        val preferOriginal = booleanPreferencesKey("prefer_original_language")
        val background = booleanPreferencesKey("background_audio")
        val detailedSignal = booleanPreferencesKey("detailed_signal")
        val autoSkip = stringSetPreferencesKey("auto_skip_segments")
        val autoPlayNext = booleanPreferencesKey("auto_play_next")
        val engine = stringPreferencesKey("engine")
        val stillWatching = stringPreferencesKey("still_watching")
        val buffer = stringPreferencesKey("buffer")
        val dv7To81 = booleanPreferencesKey("dv7_to_81")
        fun audioDelay(key: String) = intPreferencesKey("audio_delay_$key")
        fun subtitleOffset(key: String) = intPreferencesKey("subtitle_offset_$key")
        val rotationLock = intPreferencesKey("rotation_lock")
        fun trackAudio(key: String) = stringPreferencesKey("track_audio_$key")
        fun trackSubtitle(key: String) = stringPreferencesKey("track_subtitle_$key")
        /** Seriekeuzes die nog naar de server moeten (zie SeriesTracksSync). */
        val tracksPending = stringSetPreferencesKey("track_sync_pending")
        /** false = nog nooit gesynct: dan gaan alle bestaande lokale keuzes eenmalig mee naar de server. */
        val tracksMigrated = booleanPreferencesKey("track_sync_migrated")
        const val AUDIO_PREFIX = "track_audio_"
        const val SUBTITLE_PREFIX = "track_subtitle_"
    }

    val settings: Flow<PlaybackSettings> = store.data.map { p ->
        PlaybackSettings(
            qualityWifi = Quality.fromKey(p[Keys.qualityWifi]) ?: migrated(p[Keys.legacyMaxBitrate]),
            qualityMobile = Quality.fromKey(p[Keys.qualityMobile]) ?: p[Keys.legacyMaxBitrate]?.let { migrated(it) } ?: Quality.MOBILE_DEFAULT,
            passthrough = p[Keys.passthrough] ?: true,
            preferOriginalLanguage = p[Keys.preferOriginal] ?: false,
            backgroundAudio = p[Keys.background] ?: true,
            detailedSignal = p[Keys.detailedSignal] ?: false,
            autoSkip = p[Keys.autoSkip].orEmpty().mapNotNull { SegmentKind.fromKey(it) }.toSet(),
            autoPlayNext = p[Keys.autoPlayNext] ?: true,
            engine = EngineChoice.fromKey(p[Keys.engine]) ?: EngineChoice.DEFAULT,
            stillWatching = StillWatchingChoice.fromKey(p[Keys.stillWatching]) ?: StillWatchingChoice.DEFAULT,
            buffer = BufferChoice.fromKey(p[Keys.buffer]) ?: BufferChoice.DEFAULT,
            dv7To81 = p[Keys.dv7To81] ?: true,
        )
        // De speler (PlayerFactory, DeviceCapabilityProbe) leest dit procesbreed; elke start leest eerst de instellingen.
    }.onEach { DolbyVisionP7.userEnabled = it.dv7To81 }

    suspend fun current(): PlaybackSettings = settings.first()

    private fun migrated(legacyBps: Int?): Quality =
        if (legacyBps == null) Quality.DEFAULT else Quality.fromBitrate(legacyBps)

    suspend fun setQuality(mobile: Boolean, q: Quality) {
        store.edit {
            // Eerst de gemigreerde waarde van het andere netwerk vastleggen, dan pas de oude sleutel weg.
            val legacy = it[Keys.legacyMaxBitrate]
            if (legacy != null) {
                if (it[Keys.qualityWifi] == null) it[Keys.qualityWifi] = migrated(legacy).key
                if (it[Keys.qualityMobile] == null) it[Keys.qualityMobile] = migrated(legacy).key
                it.remove(Keys.legacyMaxBitrate)
            }
            it[if (mobile) Keys.qualityMobile else Keys.qualityWifi] = q.key
        }
    }

    suspend fun setPassthrough(enabled: Boolean) {
        store.edit { it[Keys.passthrough] = enabled }
    }

    /** Uitgebreide technische info in de speler (codecs, decoder, audio-uitvoer) i.p.v. alleen kwaliteit + direct/omgezet. */
    suspend fun setDetailedSignal(enabled: Boolean) { store.edit { it[Keys.detailedSignal] = enabled } }

    /** Geluid laten doorspelen als je de app verlaat zonder beeld-in-beeld (scherm uit speelt altijd door). */
    suspend fun setBackgroundAudio(enabled: Boolean) { store.edit { it[Keys.background] = enabled } }

    suspend fun setPreferOriginalLanguage(enabled: Boolean) {
        store.edit { it[Keys.preferOriginal] = enabled }
    }

    suspend fun setAutoSkip(kind: SegmentKind, enabled: Boolean) {
        store.edit {
            val cur = it[Keys.autoSkip].orEmpty()
            it[Keys.autoSkip] = if (enabled) cur + kind.key else cur - kind.key
        }
    }

    suspend fun setAutoPlayNext(enabled: Boolean) {
        store.edit { it[Keys.autoPlayNext] = enabled }
    }

    suspend fun setEngine(choice: EngineChoice) {
        store.edit { it[Keys.engine] = choice.key }
    }

    suspend fun setStillWatching(choice: StillWatchingChoice) {
        store.edit { it[Keys.stillWatching] = choice.key }
    }

    suspend fun setBuffer(choice: BufferChoice) {
        store.edit { it[Keys.buffer] = choice.key }
    }

    /** Dolby Vision profiel 7 in de app omzetten naar 8.1 ([DolbyVisionP7]); standaard aan. */
    suspend fun setDv7To81(enabled: Boolean) {
        DolbyVisionP7.userEnabled = enabled
        store.edit { it[Keys.dv7To81] = enabled }
    }

    /** Sync-verschuivingen voor een serie (of film); 0/0 als nooit ingesteld. */
    suspend fun sync(key: String): SyncOffsets {
        val p = store.data.first()
        return SyncOffsets(p[Keys.audioDelay(key)] ?: 0, p[Keys.subtitleOffset(key)] ?: 0)
    }

    suspend fun setSync(key: String, offsets: SyncOffsets) {
        store.edit {
            if (offsets.audioDelayMs == 0) it.remove(Keys.audioDelay(key)) else it[Keys.audioDelay(key)] = offsets.audioDelayMs
            if (offsets.subtitleOffsetMs == 0) it.remove(Keys.subtitleOffset(key)) else it[Keys.subtitleOffset(key)] = offsets.subtitleOffsetMs
        }
    }

    /**
     * Schermrichting in de speler: null = meedraaien (beide liggende kanten), anders de vastgezette
     * `ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE` / `REVERSE_LANDSCAPE`.
     */
    suspend fun rotationLock(): Int? = store.data.first()[Keys.rotationLock]
    suspend fun setRotationLock(orientation: Int?) {
        store.edit { if (orientation == null) it.remove(Keys.rotationLock) else it[Keys.rotationLock] = orientation }
    }

    /** Audio-/ondertiteltaal voor een hele serie (key = serie-id). */
    fun seriesTracksFlow(key: String): Flow<SeriesTracks> = store.data.map { SeriesTracks(it[Keys.trackAudio(key)], it[Keys.trackSubtitle(key)]) }
    suspend fun seriesTracks(key: String): SeriesTracks = seriesTracksFlow(key).first()

    /** null = automatisch (taalvoorkeuren). Gaat ook naar de server (gedeeld met de webpagina). */
    suspend fun setSeriesAudio(key: String, language: String?) {
        store.edit {
            if (language.isNullOrBlank()) it.remove(Keys.trackAudio(key)) else it[Keys.trackAudio(key)] = language
            it[Keys.tracksPending] = it[Keys.tracksPending].orEmpty() + key
        }
        nl.haidonovan.haimedia.data.SeriesTracksSync.pushLater()
    }

    /** null = automatisch, [SeriesTracks.OFF] = uit, anders taalcode. Gaat ook naar de server. */
    suspend fun setSeriesSubtitle(key: String, value: String?) {
        store.edit {
            if (value.isNullOrBlank()) it.remove(Keys.trackSubtitle(key)) else it[Keys.trackSubtitle(key)] = value
            it[Keys.tracksPending] = it[Keys.tracksPending].orEmpty() + key
        }
        nl.haidonovan.haimedia.data.SeriesTracksSync.pushLater()
    }

    /** Series waarvan de keuze nog naar de server moet (bij de eerste sync: alle lokaal bewaarde). */
    suspend fun pendingSeriesTracks(): Set<String> {
        val p = store.data.first()
        val pending = p[Keys.tracksPending].orEmpty()
        if (p[Keys.tracksMigrated] == true) return pending
        return pending + p.asMap().keys.mapNotNull { k ->
            when {
                k.name.startsWith(Keys.AUDIO_PREFIX) -> k.name.removePrefix(Keys.AUDIO_PREFIX)
                k.name.startsWith(Keys.SUBTITLE_PREFIX) -> k.name.removePrefix(Keys.SUBTITLE_PREFIX)
                else -> null
            }
        }
    }

    suspend fun clearPendingSeriesTracks(keys: Set<String>) {
        store.edit {
            it[Keys.tracksPending] = it[Keys.tracksPending].orEmpty() - keys
            it[Keys.tracksMigrated] = true
        }
    }

    /** Neemt de serverstand over: alle seriekeuzes worden [remote] (behalve series met een nog niet verstuurde wijziging). */
    suspend fun replaceSeriesTracks(remote: Map<String, SeriesTracks>) {
        store.edit { p ->
            val pending = p[Keys.tracksPending].orEmpty()
            p.asMap().keys.filter { it.name.startsWith(Keys.AUDIO_PREFIX) || it.name.startsWith(Keys.SUBTITLE_PREFIX) }.forEach { k ->
                val series = k.name.removePrefix(Keys.AUDIO_PREFIX).removePrefix(Keys.SUBTITLE_PREFIX)
                if (series !in pending) p.remove(k)
            }
            remote.forEach { (key, t) ->
                if (key in pending) return@forEach
                t.audio?.let { p[Keys.trackAudio(key)] = it }
                t.subtitle?.let { p[Keys.trackSubtitle(key)] = it }
            }
        }
    }
}

data class PlaybackSettings(
    /** Standaardkwaliteit thuis (wifi/ethernet). */
    val qualityWifi: Quality = Quality.DEFAULT,
    /** Standaardkwaliteit op mobiele data. */
    val qualityMobile: Quality = Quality.DEFAULT,
    val passthrough: Boolean = true,
    val preferOriginalLanguage: Boolean = false,
    /** Doorspelen op de achtergrond (alleen geluid) als je de app verlaat. */
    val backgroundAudio: Boolean = true,
    /** Uitgebreide afspeelinfo in de speler. */
    val detailedSignal: Boolean = false,
    /** Segmentsoorten die automatisch worden overgeslagen. */
    val autoSkip: Set<SegmentKind> = emptySet(),
    val autoPlayNext: Boolean = true,
    /** Standaard speler-engine (Automatisch = Media3, mpv als Media3 het niet direct kan). */
    val engine: EngineChoice = EngineChoice.DEFAULT,
    /** "Ben je nog aan het kijken?": na hoeveel afleveringen/uren zonder interactie vragen. */
    val stillWatching: StillWatchingChoice = StillWatchingChoice.DEFAULT,
    /** Buffergrootte (Automatisch = Groot op wifi, Normaal op mobiele data); zie [BufferPolicy]. */
    val buffer: BufferChoice = BufferChoice.DEFAULT,
    /** Dolby Vision profiel 7 omzetten naar 8.1 (als het apparaat P8 maar geen P7 kan). */
    val dv7To81: Boolean = true,
) {
    /**
     * Bitratelimiet van de thuis-standaard (bits/s, `null` = geen). Voor schattingen buiten de speler
     * (signaalpad op de detailpagina); de speler zelf gebruikt [Quality] per netwerk.
     */
    val maxBitrate: Int? get() = qualityWifi.maxBitrate
}

/**
 * Sync per serie. [audioDelayMs] > 0 = geluid later; [subtitleOffsetMs] > 0 = ondertitels later.
 */
data class SyncOffsets(val audioDelayMs: Int = 0, val subtitleOffsetMs: Int = 0)

/**
 * Gekozen sporen voor een serie, als taal (streamnummers verschillen per aflevering).
 * audio null = automatisch; subtitle null = automatisch, [OFF] = uit, anders een taalcode.
 */
data class SeriesTracks(val audio: String? = null, val subtitle: String? = null) {
    /** De taalvoorkeuren met de seriekeuze erover. */
    fun applyTo(base: LanguagePrefs): LanguagePrefs {
        var l = base
        audio?.let { l = l.copy(audioLanguage = it, preferOriginalLanguage = false, serverAudioIndex = null) }
        when (subtitle) {
            null -> Unit
            OFF -> l = l.copy(subtitleMode = org.jellyfin.sdk.model.api.SubtitlePlaybackMode.NONE)
            else -> l = l.copy(subtitleLanguage = subtitle, subtitleMode = org.jellyfin.sdk.model.api.SubtitlePlaybackMode.ALWAYS)
        }
        return l
    }

    companion object { const val OFF = "off" }
}
