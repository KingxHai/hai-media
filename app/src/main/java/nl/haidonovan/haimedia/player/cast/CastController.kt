package nl.haidonovan.haimedia.player.cast

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import nl.haidonovan.haimedia.data.PlaybackPlan

/**
 * De Chromecast als Media3-[Player] ([RemoteCastPlayer]) plus de sessie-events voor de speler.
 *
 * - [Listener.onCastStarted]: er is een cast-sessie (gebruiker koos een toestel, of er liep er al een).
 * - [Listener.onCastEnded]: sessie weg (gestopt via de knop, tv uit, netwerk weg).
 * - [Listener.onCastFailed]: de Chromecast kon de stream niet laden of afspelen (status IDLE/ERROR).
 * - [Listener.onCastFinished]: het item is op de Chromecast tot het einde gespeeld.
 *
 * Alleen aanmaken als [CastSupport.init] true gaf. Alles op de hoofdthread.
 */
@OptIn(UnstableApi::class)
class CastController private constructor(
    private val context: Context,
    val player: RemoteCastPlayer,
    private val listener: Listener,
) {
    interface Listener {
        fun onCastStarted(deviceName: String?)
        fun onCastEnded()
        /** [errorCode] = MediaError.detailedErrorCode van de receiver (null als die niets meldde). */
        fun onCastFailed(errorCode: Int?, reason: String?)
        fun onCastFinished()
    }

    private var client: RemoteMediaClient? = null
    /** contentId van het item dat wij het laatst laadden (om oude statusmeldingen te negeren). */
    private var loadedId: String? = null
    private var wantedTracks: LongArray = LongArray(0)
    private var tracksChecked = false
    private var reported = false

    val isCasting: Boolean get() = runCatching { player.isCastSessionAvailable }.getOrDefault(false)
    val deviceName: String? get() = CastSupport.deviceName(context)

    private val availability = object : SessionAvailabilityListener {
        override fun onCastSessionAvailable() {
            attachClient()
            listener.onCastStarted(deviceName)
        }
        override fun onCastSessionUnavailable() {
            detachClient()
            loadedId = null
            listener.onCastEnded()
        }
    }

    /** Laatste fout van de receiver (komt vóór of na de IDLE/ERROR-status). */
    private var lastErrorCode: Int? = null
    private var lastErrorReason: String? = null

    private val statusCallback = object : RemoteMediaClient.Callback() {
        override fun onStatusUpdated() = checkStatus()
        override fun onMediaError(error: com.google.android.gms.cast.MediaError) {
            lastErrorCode = error.detailedErrorCode
            lastErrorReason = error.reason
            Log.w(TAG, "Chromecast-fout: type=${error.type} code=${error.detailedErrorCode} reason=${error.reason}")
        }
    }

    init {
        player.setSessionAvailabilityListener(availability)
        if (isCasting) attachClient()
    }

    /** Start een item op de Chromecast vanaf [startMs]. */
    fun load(plan: PlaybackPlan, mimeType: String, title: String?, subtitle: String?, artwork: Uri?, startMs: Long) {
        val subs = plan.externalSubtitles.map { s ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(s.url))
                .setMimeType(s.mimeType)
                .setLanguage(s.language)
                .setLabel(s.label)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
        }
        val id = "${plan.itemId}#${plan.playSessionId ?: System.nanoTime()}"
        val md = MediaMetadata.Builder()
            .setTitle(title)
            .setDisplayTitle(title)
            .setSubtitle(subtitle)
            .setArtist(subtitle ?: "Hai Media")
            .apply { if (artwork != null) setArtworkUri(artwork) }
            .build()
        val item = MediaItem.Builder()
            .setUri(plan.url)
            .setMediaId(id)
            .setMimeType(mimeType)
            .setSubtitleConfigurations(subs)
            .setMediaMetadata(md)
            .build()
        loadedId = id
        wantedTracks = LongArray(subs.size) { CastItemConverter.TRACK_ID_BASE + it }
        tracksChecked = false
        reported = false
        lastErrorCode = null; lastErrorReason = null
        player.setMediaItem(item, startMs)
        player.prepare()
        player.playWhenReady = true
    }

    /** Stopt het afspelen op de Chromecast (sessie blijft). */
    fun stopPlayback() {
        loadedId = null
        runCatching { player.stop() }
    }

    /** Sessie beëindigen: de tv stopt ook. [onCastEnded] volgt niet meer (listener eerst los). */
    fun release(endSession: Boolean) {
        runCatching { player.setSessionAvailabilityListener(null) }
        detachClient()
        if (endSession && isCasting) {
            runCatching { player.stop() }
            CastSupport.endSession(context)
        }
        runCatching { player.release() }
    }

    private fun attachClient() {
        val c = CastSupport.remoteMediaClient(context) ?: return
        if (c === client) return
        detachClient()
        client = c
        runCatching { c.registerCallback(statusCallback) }
    }

    private fun detachClient() {
        client?.let { c -> runCatching { c.unregisterCallback(statusCallback) } }
        client = null
    }

    private fun checkStatus() {
        val c = client ?: return
        val status = c.mediaStatus ?: return
        val id = loadedId ?: return
        if (status.mediaInfo?.contentId != id) return
        when (status.playerState) {
            MediaStatus.PLAYER_STATE_IDLE -> when (status.idleReason) {
                MediaStatus.IDLE_REASON_ERROR -> if (!reported) {
                    reported = true
                    Log.w(TAG, "Chromecast: laden/afspelen mislukt")
                    listener.onCastFailed(lastErrorCode, lastErrorReason)
                }
                MediaStatus.IDLE_REASON_FINISHED -> if (!reported) {
                    reported = true
                    listener.onCastFinished()
                }
            }
            MediaStatus.PLAYER_STATE_PLAYING, MediaStatus.PLAYER_STATE_PAUSED, MediaStatus.PLAYER_STATE_BUFFERING -> {
                // De gekozen ondertitel aanzetten als de receiver hem niet zelf actief maakte.
                if (!tracksChecked) {
                    tracksChecked = true
                    val active = status.activeTrackIds ?: LongArray(0)
                    if (!active.contentEquals(wantedTracks)) runCatching { c.setActiveMediaTracks(wantedTracks) }
                }
            }
        }
    }

    companion object {
        private const val TAG = "HaiMedia"

        /** null als Cast hier niet kan (geen Play-services, of de cast-speler start niet). */
        fun create(context: Context, listener: Listener): CastController? {
            if (!CastSupport.init(context)) return null
            return runCatching {
                val p = RemoteCastPlayer.Builder(context)
                    .setMediaItemConverter(CastItemConverter())
                    .setSeekBackIncrementMs(10_000)
                    .setSeekForwardIncrementMs(10_000)
                    .build()
                CastController(context, p, listener)
            }.onFailure { Log.w(TAG, "Cast-speler starten mislukt", it) }.getOrNull()
        }
    }
}
