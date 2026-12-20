package nl.haidonovan.haimedia.player.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import nl.haidonovan.haimedia.data.PlayerMeta
import nl.haidonovan.haimedia.player.Quality
import nl.haidonovan.haimedia.player.SubtitleSettings
import nl.haidonovan.haimedia.player.SyncOffsets
import nl.haidonovan.haimedia.player.osd.Segment
import nl.haidonovan.haimedia.player.osd.SegmentKind
import nl.haidonovan.haimedia.player.osd.SignalPath
import java.util.UUID

/** Zijpanelen van de speler. */
enum class Panel { AUDIO, SUBTITLES, SUBTITLE_STYLE, SUBTITLE_SYNC, QUALITY, SPEED, CHAPTERS, MORE, STATS }

enum class ScrubSource { DRAG, BAR, TV }

/** Lopende scrub (draaiknop zichtbaar). */
data class Scrub(val source: ScrubSource, val startMs: Long, val targetMs: Long, val stepLabel: String? = null)

/** Grote, korte feedback na dubbeltikken/D-pad-zoeken ("+30 s"). */
data class SeekFeedback(val side: Int, val totalMs: Long, val id: Long)

enum class LevelKind { BRIGHTNESS, VOLUME }
data class LevelFeedback(val kind: LevelKind, val value: Float)

data class TrackOption(val index: Int?, val label: String, val detail: String? = null)

/**
 * Alle UI-toestand van de speler als Compose-state. De activity schrijft (ticker, events),
 * de Compose-OSD leest en roept [PlayerActions] aan.
 */
class PlayerUiState(val isTv: Boolean) {
    // --- Afspelen (ticker, ~4×/s) ---
    var positionMs by mutableLongStateOf(0L)
    /** Verste positie die deze sessie gespeeld is (trickplay daarvoor is geen spoiler). */
    var furthestMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var bufferedMs by mutableLongStateOf(0L)
    var isPlaying by mutableStateOf(false)
    var isBuffering by mutableStateOf(true)
    var speed by mutableFloatStateOf(1f)
    /** Klok voor "eindigt om" (per seconde bijgewerkt). */
    var nowMs by mutableLongStateOf(System.currentTimeMillis())
    var videoAspect by mutableFloatStateOf(16f / 9f)

    // --- Item ---
    var title by mutableStateOf("")
    var meta by mutableStateOf<PlayerMeta?>(null)
    var signal by mutableStateOf<SignalPath.SignalInput?>(null)
    var statsText by mutableStateOf("")

    // --- Lagen ---
    var osdVisible by mutableStateOf(true)
    var panel by mutableStateOf<Panel?>(null)
    var onderWater by mutableStateOf(false)
    var infoCard by mutableStateOf(false)
    var locked by mutableStateOf(false)
    /** Schermrichting vast (true) of meedraaien met de telefoon (false). */
    var rotationLocked by mutableStateOf(false)
    var lockHint by mutableStateOf(false)
    var inPip by mutableStateOf(false)
    /** Telt op bij elke interactie; de OSD verbergt zich na een tijdje stilte. */
    var interaction by mutableIntStateOf(0)

    // --- Scrubben / feedback ---
    var scrub by mutableStateOf<Scrub?>(null)
    var trickFrame by mutableStateOf<ImageBitmap?>(null)
    var seekFeedback by mutableStateOf<SeekFeedback?>(null)
    var level by mutableStateOf<LevelFeedback?>(null)
    var toast by mutableStateOf<String?>(null)
    var zoom by mutableStateOf(false)
    /** TV: de waterlijn heeft focus (links/rechts = zoeken). */
    var scrubberFocused by mutableStateOf(false)

    // --- Segmenten / volgende ---
    var skipSegment by mutableStateOf<Segment?>(null)
    var upNextStartedAt by mutableStateOf<Long?>(null)
    var upNextDismissed by mutableStateOf(false)
    /** "Ben je nog aan het kijken?" staat in beeld sinds dit moment (null = niet). */
    var stillWatchingAskedAt by mutableStateOf<Long?>(null)

    // --- Sporen / instellingen ---
    var audioTracks by mutableStateOf<List<TrackOption>>(emptyList())
    var subtitleTracks by mutableStateOf<List<TrackOption>>(emptyList())
    var currentAudio by mutableStateOf<Int?>(null)
    var currentSubtitle by mutableStateOf<Int?>(null)
    var sync by mutableStateOf(SyncOffsets())
    var autoSkip by mutableStateOf<Set<SegmentKind>>(emptySet())
    var autoPlayNext by mutableStateOf(true)
    var sleepEndsAt by mutableStateOf<Long?>(null)
    var sleepAfterItem by mutableStateOf(false)

    // --- Kwaliteit / ondertitelstijl ---
    /** Kwaliteit van het lopende plan; null = geen Jellyfin-item (lokaal bestand). */
    var quality by mutableStateOf<Quality?>(null)
    /** Standen die bij deze bron passen (hoger dan de bron valt weg; Origineel altijd). */
    var qualityChoices by mutableStateOf<List<Quality>>(emptyList())
    /** Korte bronomschrijving voor het kwaliteitspaneel ("1080p · 8,2 Mbit/s"). */
    var sourceLabel by mutableStateOf<String?>(null)
    var subtitleStyle by mutableStateOf(SubtitleSettings())

    // --- Engine ---
    /** Engine-keuze voor deze sessie (⋯ → Speler); start met de standaard uit Ik → Afspelen. */
    var engineChoice by mutableStateOf(nl.haidonovan.haimedia.player.EngineChoice.DEFAULT)
    /** Engine die nu speelt; null = nog niets. */
    var engine by mutableStateOf<nl.haidonovan.haimedia.player.PlayerEngine?>(null)

    // --- Chromecast ---
    /** Cast kan op dit toestel (Play-services aanwezig): cast-knop tonen. */
    var castAvailable by mutableStateOf(false)
    /** Naam van de Chromecast waarnaar nu gecast wordt; null = lokaal afspelen. */
    var castDevice by mutableStateOf<String?>(null)

    val chapterStarts: List<Long> get() = meta?.chapterStarts.orEmpty()
    val segments: List<Segment> get() = meta?.segments.orEmpty()
    val hasNext: Boolean get() = meta?.nextEpisode != null

    /** Positie die de UI toont: tijdens scrubben het doel. */
    val shownPositionMs: Long get() = scrub?.targetMs ?: positionMs

    fun poke() { interaction++ }

    /** Iets open dat de gewone bediening afdekt. */
    val anyLayer: Boolean get() = panel != null || onderWater || infoCard

    fun closeTopLayer(): Boolean {
        when {
            panel != null -> panel = null
            onderWater -> onderWater = false
            infoCard -> infoCard = false
            osdVisible -> osdVisible = false
            else -> return false
        }
        poke()
        return true
    }
}

/** Wat de OSD aan de activity vraagt. */
interface PlayerActions {
    fun togglePlay()
    fun seekTo(ms: Long)
    fun seekBy(deltaMs: Long)
    fun skipSegment()
    /** "Ja, verder kijken": volgende aflevering (of verder spelen) en de teller op nul. */
    fun stillWatchingContinue()
    /** "Stoppen": speler sluiten. */
    fun stillWatchingStop()
    fun playNext()
    fun playEpisode(id: UUID)
    fun selectAudio(index: Int)
    fun selectSubtitle(index: Int?)
    /** Andere kwaliteit voor deze sessie: nieuwe PlaybackInfo, zelfde positie en sporen. */
    fun selectQuality(q: Quality)
    /** Ondertitelstijl (grootte/kleur/achtergrond); live toegepast en bewaard. */
    fun setSubtitleStyle(s: SubtitleSettings)
    /** Speler-engine voor deze sessie (Automatisch / Media3 / mpv); herstart op dezelfde positie. */
    fun selectEngine(choice: nl.haidonovan.haimedia.player.EngineChoice)
    fun setSpeed(speed: Float)
    fun setSync(offsets: SyncOffsets)
    /** Exact playback position now (not the ~0.5 s polled [PlayerUiState.positionMs]); for tap-to-sync. */
    fun exactPositionMs(): Long
    fun setSleep(minutes: Int?, afterItem: Boolean = false)
    fun setAutoSkip(kind: SegmentKind, enabled: Boolean)
    fun setAutoPlayNext(enabled: Boolean)
    fun setZoom(zoom: Boolean)
    fun enterPip()
    fun toggleRotationLock()
    fun close()
    /** Helderheid/volume aanpassen met een fractie (−1..1); geeft het nieuwe niveau 0..1. */
    fun adjustLevel(kind: LevelKind, delta: Float): Float
    fun currentLevel(kind: LevelKind): Float
    val scrubber: ScrubController
    fun loadDebugSegments()
    /** Debug: doet alsof Media3 een decoderfout geeft (test de terugval naar mpv). */
    fun simulateDecoderError()
}
