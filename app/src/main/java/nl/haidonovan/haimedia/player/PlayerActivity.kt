package nl.haidonovan.haimedia.player

import nl.haidonovan.haimedia.i18n.tr

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.content.pm.ActivityInfo
import android.provider.Settings
import android.util.Log
import android.util.Rational
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.session.MediaSession
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import nl.haidonovan.haimedia.HaiMediaApp
import nl.haidonovan.haimedia.R
import nl.haidonovan.haimedia.data.ChapterMark
import nl.haidonovan.haimedia.data.PlaybackPlan
import nl.haidonovan.haimedia.data.PlaybackRepository
import nl.haidonovan.haimedia.data.PlayerMetaRepository
import nl.haidonovan.haimedia.data.StreamDecision
import nl.haidonovan.haimedia.player.cast.CastController
import nl.haidonovan.haimedia.player.cast.CastHints
import nl.haidonovan.haimedia.player.cast.CastRepository
import nl.haidonovan.haimedia.player.cast.CastSupport
import nl.haidonovan.haimedia.player.mpv.MpvPlayer
import nl.haidonovan.haimedia.player.osd.Detent
import nl.haidonovan.haimedia.player.osd.Geometry
import nl.haidonovan.haimedia.player.osd.Segment
import nl.haidonovan.haimedia.player.osd.SegmentKind
import nl.haidonovan.haimedia.player.osd.SegmentLogic
import nl.haidonovan.haimedia.player.osd.SkipController
import nl.haidonovan.haimedia.player.osd.SkipDecision
import nl.haidonovan.haimedia.player.osd.UpNext
import nl.haidonovan.haimedia.player.osd.StillWatchingTracker
import nl.haidonovan.haimedia.player.ui.LevelKind
import nl.haidonovan.haimedia.player.ui.Panel
import nl.haidonovan.haimedia.player.ui.PlayerActions
import nl.haidonovan.haimedia.player.ui.PlayerFocus
import nl.haidonovan.haimedia.player.ui.PlayerScreen
import nl.haidonovan.haimedia.player.ui.PlayerUiState
import nl.haidonovan.haimedia.player.ui.ScrubController
import nl.haidonovan.haimedia.player.ui.SeekFeedback
import nl.haidonovan.haimedia.player.ui.TrackOption
import nl.haidonovan.haimedia.ui.HaiMediaTheme
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Speler in Diepte-stijl (0.3): eigen Compose-OSD over een Media3 [PlayerView] (alleen oppervlak +
 * ondertitels/libass, `useController = false`).
 *
 * Afspeelflow: DeviceProfile → PlaybackInfo → direct play / direct stream / transcode (HLS), spoorkeuze
 * via Jellyfin, libass voor ASS/SSA, rapportage met PlaySessionId.
 *
 * Twee engines (0.6): Media3 (standaard) en libmpv ([MpvPlayer], ook een Media3-[Player]). Welke het wordt
 * beslist [PlaybackRepository.resolve] met [EngineChooser]; het plan zegt welke ([PlaybackPlan.engine]).
 * Terugval bij een Media3-fout tijdens afspelen: eerst mpv met direct play op dezelfde positie, dan pas de
 * transcode. Faalt mpv, dan transcode via Media3. Beide engines draaien op dezelfde [PlayerView]
 * (oppervlak, beeldverhouding, Vullen) en dezelfde MediaSession.
 *
 * Intent-contract (stabiel): `item_id` (String UUID), `start_ms` (Long).
 * Optioneel: `audio_index`, `subtitle_index` (Int, Jellyfin-streamindex; -1 = uit), `media_source_id` (String).
 * Zonder `item_id` speelt hij `intent.data` af (Openen met… vanuit een andere app).
 *
 * TV (D-pad-contract van Google): OK = afspelen/pauzeren, links/rechts = ±10 s zonder de afspeelstand
 * te wijzigen, vasthouden = draaiknop, omhoog = infokaart, omlaag = Onder water, Terug = eerst panelen,
 * dan de OSD, dan de speler. Telefoon: MX-gebaren (zie player/ui/Gestures.kt) en beeld-in-beeld.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_ITEM_ID = "item_id"
        const val EXTRA_START_MS = "start_ms"
        /** Hoeveel de ondertitels omhoog gaan als de bediening zichtbaar is (tijdbalk + knoppenrij). */
        private const val SUBTITLE_LIFT_DP = 96f
        const val EXTRA_AUDIO_INDEX = "audio_index"
        const val EXTRA_SUBTITLE_INDEX = "subtitle_index"
        const val EXTRA_MEDIA_SOURCE_ID = "media_source_id"
        private const val TAG = "HaiMedia"
        /** Media3-id's voor losse ondertitels: 1000 + Jellyfin-index (libass wil id's ≥ 128). */
        private const val EXT_SUB_ID_BASE = 1000
        private const val SEEK_STEP_MS = 10_000L
        private const val ACTION_PIP = "nl.haidonovan.haimedia.PIP"
        private const val PIP_CMD = "cmd"
        private const val PIP_BACK = 1
        private const val PIP_TOGGLE = 2
        private const val PIP_FORWARD = 3
    }

    private val app get() = application as HaiMediaApp
    private val playback by lazy { PlaybackRepository(this, app.jellyfin, app.session) }
    private val metaRepo by lazy { PlayerMetaRepository(app.jellyfin) }
    private val prefs by lazy { PlaybackPrefs(this) }
    private val subtitlePrefs by lazy { SubtitlePrefs(this) }
    private val isTv by lazy {
        packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            (resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    }
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }

    /** Engine 1 (Media3) als die speelt. */
    private var engine: PlayerFactory.Engine? = null
    /** Engine 2 (libmpv) als die speelt. Nooit allebei tegelijk. */
    private var mpv: MpvPlayer? = null
    private val exo: ExoPlayer? get() = engine?.player
    /** De speler die nu speelt (Chromecast, Media3 of mpv), via de gewone Player-interface. */
    private val player: Player? get() = castPlayer ?: engine?.player ?: mpv
    private lateinit var view: PlayerView
    private var session: MediaSession? = null
    /** Op de achtergrond doorgespeeld (video-spoor tijdelijk uit). */
    private var backgrounded = false

    private lateinit var state: PlayerUiState
    private val focus = PlayerFocus()
    private lateinit var scrubber: ScrubController
    private val skip = SkipController()
    /** "Ben je nog aan het kijken?": afleveringen/speeltijd sinds de laatste interactie. */
    private val stillWatching = StillWatchingTracker()
    private var lastPlayTickMs = 0L

    private var plan: PlaybackPlan? = null
    /** Huidige Jellyfin-keuze (kan bij direct play afwijken van plan.audioIndex na wisselen). */
    private var currentAudio: Int? = null
    private var currentSubtitle: Int? = null
    /** Sporen van dit plan zijn al in Media3 gezet. */
    private var tracksApplied = false
    private var fallbackTried = false
    /** Na een Media3-fout is mpv al geprobeerd (per item). */
    private var mpvTried = false
    /** Media3 faalde bij dit item: bij een herstart (kwaliteit, spoor) niet opnieuw Media3 kiezen. */
    private var media3Failed = false
    /** Engine-keuze voor deze sessie (⋯ → Speler); null = standaard uit de instellingen. */
    private var sessionEngine: EngineChoice? = null
    private var switching = false
    private var swallowKeyUp = -1
    /** In de speler gekozen kwaliteit; geldt voor deze sessie (ook volgende afleveringen). null = standaard. */
    private var sessionQuality: Quality? = null

    private var progressJob: Job? = null
    private var tickerJob: Job? = null
    private var metaJob: Job? = null
    private var rt = RuntimeStats()
    /** Bufferdoel van de huidige speler (voor Afspeelinfo). */
    private var bufferTarget: BufferTarget? = null
    private var volumeFrac = -1f
    /** Speelt nu een download (lokaal bestand, zonder PlaybackInfo); null = stream van de server. */
    private var offline: nl.haidonovan.haimedia.download.DownloadEntry? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()
        state = PlayerUiState(isTv)
        lifecycleScope.launch {
            androidx.compose.runtime.snapshotFlow { state.osdVisible && !state.locked }.collect { liftSubtitles(it) }
        }
        if (!isTv) lifecycleScope.launch { applyRotation(runCatching { prefs.rotationLock() }.getOrNull()) }
        scrubber = ScrubController(
            state,
            position = { player?.currentPosition ?: state.positionMs },
            seek = { ms -> player?.seekTo(ms) },
            haptic = ::haptic,
            preview = ::preview,
        )
        view = PlayerView(this).apply {
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            // Geen zwarte sluiter: mpv meldt het eerste beeld anders dan ExoPlayer (achtergrond is al zwart).
            setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
            isFocusable = false
            isFocusableInTouchMode = false
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updatePip() }
        }
        view.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
            ?.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> keepSubtitlesOnScreen() }

        val actions = Actions()
        setContent {
            HaiMediaTheme {
                PlayerScreen(state, actions, focus) { m -> AndroidView(factory = { view }, modifier = m) }
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (state.stillWatchingAskedAt != null) { finish(); return }
                if (state.scrub != null) { scrubber.end(commit = false); return }
                if (!state.closeTopLayer()) finish()
            }
        })
        ContextCompat.registerReceiver(this, pipReceiver, IntentFilter(ACTION_PIP), ContextCompat.RECEIVER_NOT_EXPORTED)
        lifecycleScope.launch {
            prefs.settings.collect { s ->
                state.autoSkip = s.autoSkip
                state.autoPlayNext = s.autoPlayNext
                skip.autoSkip = s.autoSkip
                stillWatching.choice = s.stillWatching
            }
        }
        lifecycleScope.launch {
            subtitlePrefs.settings.collect { s ->
                state.subtitleStyle = s
                applySubtitleStyle(s)
            }
        }
        startTicker()
        setupCast()
        start(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Tik op de mediamelding (of terug uit beeld-in-beeld): geen nieuw item, gewoon doorgaan
        if (intent.getStringExtra(EXTRA_ITEM_ID) == null && intent.data == null) return
        sessionQuality = null
        sessionEngine = null
        stillWatching.onInteraction()
        stopSession()
        releasePlayer()
        start(intent)
    }

    // --- Starten -------------------------------------------------------------------------

    private fun resetItemState() {
        skip.reset()
        state.meta = null
        state.signal = null
        state.statsText = ""
        state.skipSegment = null
        state.upNextStartedAt = null
        state.upNextDismissed = false
        state.stillWatchingAskedAt = null
        state.scrub = null
        state.trickFrame = null
        state.panel = null
        state.onderWater = false
        state.infoCard = false
        state.osdVisible = true
        state.positionMs = 0
        state.furthestMs = 0
        state.durationMs = 0
        state.isBuffering = true
        state.audioTracks = emptyList()
        state.subtitleTracks = emptyList()
        state.quality = null
        state.qualityChoices = emptyList()
        state.sourceLabel = null
        if (state.sleepAfterItem) state.sleepAfterItem = false
    }

    private fun start(intent: Intent) = lifecycleScope.launch {
        val jellyfinId = intent.getStringExtra(EXTRA_ITEM_ID)?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        val startMs = intent.getLongExtra(EXTRA_START_MS, 0L)
        fallbackTried = false
        mpvTried = false
        media3Failed = false
        plan = null
        offline = null
        resetItemState()
        if (sessionEngine == null) sessionEngine = prefs.current().engine
        state.engineChoice = sessionEngine ?: EngineChoice.DEFAULT

        if (jellyfinId == null) {
            // Geopend vanuit een andere app (bestand of link)
            val uri = intent.data ?: run { finish(); return@launch }
            if (casting) { leaveCastMode(); toast(tr("Casten kan alleen bij items van een server", "Casting only works for items from a server")) }
            state.title = uri.lastPathSegment?.substringAfterLast('/') ?: "Video"
            ensureEngine(PlayerEngine.MEDIA3, emptyMap(), passthrough = prefs.current().passthrough)
            player?.apply { setMediaItem(MediaItem.fromUri(uri), startMs); prepare(); playWhenReady = true }
            return@launch
        }
        if (casting) {
            castItem(jellyfinId, startMs, intent.extraInt(EXTRA_AUDIO_INDEX), intent.extraInt(EXTRA_SUBTITLE_INDEX), intent.getStringExtra(EXTRA_MEDIA_SOURCE_ID))
            return@launch
        }

        // Gedownload? Dan het lokale bestand (ook online: scheelt data). Voortgang gaat gewoon naar de server.
        if (startLocal(jellyfinId, startMs, intent)) return@launch

        val resolved = runCatching {
            playback.resolve(
                itemId = jellyfinId,
                startMs = startMs,
                audioIndex = intent.extraInt(EXTRA_AUDIO_INDEX),
                subtitleIndex = intent.extraInt(EXTRA_SUBTITLE_INDEX),
                mediaSourceId = intent.getStringExtra(EXTRA_MEDIA_SOURCE_ID),
                quality = sessionQuality,
                engine = sessionEngine,
            )
        }.getOrElse {
            Log.w(TAG, "PlaybackInfo mislukt", it)
            Toast.makeText(this@PlayerActivity, tr("Afspelen mislukt: ${it.message}", "Playback failed: ${it.message}"), Toast.LENGTH_LONG).show()
            finish(); return@launch
        }
        play(resolved, startMs)
        startProgressReporting()
        loadMeta(jellyfinId, resolved.mediaSourceId)
    }

    private fun loadMeta(id: UUID, mediaSourceId: String) {
        metaJob?.cancel()
        metaJob = lifecycleScope.launch {
            val meta = runCatching { metaRepo.load(id, mediaSourceId) }
                .onFailure { Log.w(TAG, "Spelerinfo ophalen mislukt", it) }
                .getOrNull() ?: return@launch
            state.meta = meta
            state.title = meta.title
            applyNotificationMetadata(meta)
            applySync(prefs.sync(meta.syncKey))
        }
    }

    private fun Intent.extraInt(key: String): Int? = if (hasExtra(key)) getIntExtra(key, -1) else null

    /**
     * Zorgt dat de juiste engine klaarstaat. Bij een wissel wordt de oude speler vrijgegeven en krijgen
     * PlayerView en de MediaSession de nieuwe (zelfde melding, zelfde oppervlak).
     */
    private fun ensureEngine(kind: PlayerEngine, headers: Map<String, String>, passthrough: Boolean, buffer: BufferRequest? = null) {
        val current = if (engine != null) PlayerEngine.MEDIA3 else if (mpv != null) PlayerEngine.MPV else null
        // Media3 altijd vers (headers/passthrough/buffer horen bij de speler); mpv hergebruiken als dat al speelt.
        if (current == PlayerEngine.MPV && kind == PlayerEngine.MPV) {
            buffer?.let { b -> mpv?.let { m -> PlayerFactory.mpvBuffer(this, b.large, b.bitrate).also { bufferTarget = it; m.setBuffer(it) } } }
            return
        }
        releasePlayer()
        bufferTarget = null
        val media3Buffer = buffer?.let { PlayerFactory.media3Buffer(it.large, it.bitrate) }
        val p: Player = when (kind) {
            PlayerEngine.MEDIA3 -> PlayerFactory.create(this, headers, passthrough, view.subtitleView, buffer = media3Buffer).also { e ->
                bufferTarget = media3Buffer
                engine = e
                e.player.addAnalyticsListener(analytics)
            }.player
            PlayerEngine.MPV -> runCatching { MpvPlayer(this, headers) }
                .onFailure { Log.e(TAG, "libmpv starten mislukt; terug naar Media3", it) }
                .getOrNull()?.also { m ->
                    mpv = m
                    m.onFileLoaded = ::applyInitialMpvTracks
                    buffer?.let { b -> PlayerFactory.mpvBuffer(this, b.large, b.bitrate).also { bufferTarget = it; m.setBuffer(it) } }
                }
                // mpv start niet (kapotte native lib?): Media3; de fout daarna leidt naar de transcode-terugval.
                ?: PlayerFactory.create(this, headers, passthrough, view.subtitleView, buffer = media3Buffer).also { e ->
                    bufferTarget = media3Buffer
                    engine = e
                    e.player.addAnalyticsListener(analytics)
                    mpvTried = true
                    media3Failed = false
                }.player
        }
        state.engine = if (mpv != null) PlayerEngine.MPV else PlayerEngine.MEDIA3
        // mpv tekent ondertitels zelf in het beeld. De SubtitleView (met de libass-overlay van Media3) moet dan
        // weg: anders blijft de laatste ASS-regel van de vorige Media3-speler na een wissel in beeld staan.
        view.subtitleView?.let { sv ->
            if (mpv != null) { sv.setCues(null); sv.visibility = android.view.View.GONE }
            else sv.visibility = android.view.View.VISIBLE
        }
        view.player = p
        p.addListener(playerListener)
        p.setPlaybackSpeed(state.speed)
        applySync(state.sync)
        applySubtitleStyle(state.subtitleStyle)
        liftSubtitles(state.osdVisible && !state.locked)
        attachSession(p)
    }

    private fun attachSession(p: Player) {
        // MediaSession: koptelefoonknoppen, Bluetooth, Assistent
        val s = session
        if (s == null) {
            session = runCatching {
                MediaSession.Builder(this, UserCommandPlayer(p, ::onExternalCommand))
                    // Melding/vergrendelscherm: ⟲10 · afspelen/pauze · 10⟳ (geen vorige/volgende)
                    .setMediaButtonPreferences(listOf(
                        androidx.media3.session.CommandButton.Builder(androidx.media3.session.CommandButton.ICON_SKIP_BACK_10)
                            .setPlayerCommand(androidx.media3.common.Player.COMMAND_SEEK_BACK).setDisplayName(tr("10 s terug", "Back 10 s"))
                            .setSlots(androidx.media3.session.CommandButton.SLOT_BACK).build(),
                        androidx.media3.session.CommandButton.Builder(androidx.media3.session.CommandButton.ICON_SKIP_FORWARD_10)
                            .setPlayerCommand(androidx.media3.common.Player.COMMAND_SEEK_FORWARD).setDisplayName(tr("10 s vooruit", "Forward 10 s"))
                            .setSlots(androidx.media3.session.CommandButton.SLOT_FORWARD).build(),
                    ))
                    .setSessionActivity(
                        PendingIntent.getActivity(
                            this, 0,
                            Intent(this, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        )
                    )
                    .build()
            }.onFailure { Log.w(TAG, "MediaSession mislukt", it) }.getOrNull()
            session?.let { PlaybackService.attach(applicationContext, it) }
        } else {
            s.player = UserCommandPlayer(p, ::onExternalCommand)
        }
    }

    /** Titel, aflevering en beeld voor de mediamelding en het vergrendelscherm (zonder het afspelen te onderbreken). */
    private fun applyNotificationMetadata(meta: nl.haidonovan.haimedia.data.PlayerMeta) {
        if (casting) return
        val p = player ?: return
        val cur = p.currentMediaItem ?: return
        val server = runCatching { kotlinx.coroutines.runBlocking { app.session.current()?.serverUrl } }.getOrNull()
        val art = server?.let { android.net.Uri.parse("${it.trimEnd('/')}/Items/${meta.itemId}/Images/Primary?maxHeight=512&quality=90") }
        val md = androidx.media3.common.MediaMetadata.Builder()
            // Melding: grote regel = aflevering (of film), kleine regel = serie (of "Hai Media")
            .setTitle(if (meta.isEpisode) meta.subtitle ?: meta.title else meta.title)
            .setDisplayTitle(if (meta.isEpisode) meta.subtitle ?: meta.title else meta.title)
            .setArtist(if (meta.isEpisode) meta.title else "Hai Media")
            .setSubtitle(if (meta.isEpisode) meta.title else "Hai Media")
            .apply { if (art != null) setArtworkUri(art) }
            .build()
        runCatching { p.replaceMediaItem(p.currentMediaItemIndex, cur.buildUpon().setMediaMetadata(md).build()) }
    }

    /** Zet een plan in de speler (eerste start, spoorwissel of terugval). */
    private suspend fun play(requested: PlaybackPlan, positionMs: Long) {
        matchFrameRate(requested)
        ensureEngine(requested.engine, requested.headers, requested.settings.passthrough, bufferRequest(requested))
        val p = if (requested.engine == PlayerEngine.MPV && mpv == null) requested.copy(engine = PlayerEngine.MEDIA3, engineNote = tr("mpv start niet", "mpv won't start")) else requested
        plan = p
        currentAudio = p.audioIndex
        currentSubtitle = p.subtitleIndex
        tracksApplied = false
        rt = RuntimeStats(buffer = bufferTarget)
        publishTracks()
        publishQuality(p)

        // mpv laadt losse ondertitels zelf (sub-add na het laden), Media3 via SubtitleConfiguration.
        val subs = if (p.engine == PlayerEngine.MPV) emptyList() else p.externalSubtitles.map { s ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(s.url))
                .setId((EXT_SUB_ID_BASE + s.index).toString())
                .setMimeType(s.mimeType)
                .setLanguage(s.language)
                .setLabel(s.label)
                .setSelectionFlags((if (s.isDefault) C.SELECTION_FLAG_DEFAULT else 0) or (if (s.isForced) C.SELECTION_FLAG_FORCED else 0))
                .build()
        }
        val item = MediaItem.Builder()
            .setUri(p.url)
            .setMediaId(p.itemId.toString())
            .apply { if (p.isHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations(subs)
            .build()
        player?.apply {
            setMediaItem(item, positionMs)
            prepare()
            playWhenReady = true
        }
        state.meta?.let { applyNotificationMetadata(it) }
        playback.reportStart(p, positionMs)
    }

    /** Groot of Normaal + de bitrate waarmee het bufferdoel berekend wordt. */
    private class BufferRequest(val large: Boolean, val bitrate: Int?)

    private fun bufferRequest(p: PlaybackPlan): BufferRequest {
        val large = BufferPolicy.useLarge(p.settings.buffer, Network.isOnMobileData(this), PlayerFactory.isLowRamDevice(this))
        // Transcode: de server streamt hooguit de kwaliteitslimiet; direct: de bitrate van het bestand.
        val bitrate = (if (p.isTranscoding) p.quality.maxBitrate ?: p.source.bitrate else p.source.bitrate)?.takeIf { it > 0 }
        return BufferRequest(large, bitrate)
    }

    /** Vraag de server opnieuw (ander spoor bij transcode, of terugval) en ga verder op dezelfde positie. */
    private fun restart(
        audio: Int?, subtitle: Int?, forceTranscode: Boolean, message: String? = null, quality: Quality? = sessionQuality,
        keepForced: Boolean = true,
    ) {
        if (casting) return castRestart(audio, subtitle)
        val old = plan ?: return
        if (offline != null) { restartLocal(); return }
        if (switching) return
        switching = true
        val pos = player?.currentPosition ?: 0L
        message?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        lifecycleScope.launch {
            try {
                playback.stopEncoding(old)
                val forced = forceTranscode || (keepForced && old.forcedTranscode)
                val next = playback.resolve(
                    itemId = old.itemId, startMs = pos,
                    audioIndex = audio, subtitleIndex = subtitle ?: -1,
                    mediaSourceId = old.mediaSourceId,
                    forceTranscode = forced,
                    quality = quality,
                    // Terugval naar transcode gaat via Media3; faalde Media3 al, dan in Automatisch mpv.
                    engine = if (forced) EngineChoice.MEDIA3 else effectiveEngine(),
                )
                play(next, pos)
            } catch (t: Throwable) {
                Log.w(TAG, "Opnieuw starten mislukt", t)
                Toast.makeText(this@PlayerActivity, tr("Wisselen mislukt: ${t.message}", "Switching failed: ${t.message}"), Toast.LENGTH_LONG).show()
                // Kwaliteitswissel mislukt: terug naar wat er nog speelt.
                if (quality != old.quality) sessionQuality = old.quality
                plan?.let(::publishQuality)
            } finally {
                switching = false
            }
        }
    }

    /** Sessiekeuze, maar na een Media3-fout in Automatisch: mpv (niet opnieuw de engine die faalde). */
    private fun effectiveEngine(): EngineChoice {
        val c = sessionEngine ?: EngineChoice.DEFAULT
        return if (c == EngineChoice.AUTO && media3Failed) EngineChoice.MPV else c
    }

    /**
     * Media3 faalde tijdens afspelen: vraag de server met het mpv-profiel. Speelt mpv het direct, ga daar op
     * dezelfde positie mee verder; anders de bestaande terugval (transcode via Media3).
     */
    private fun fallbackToMpv(errorName: String) {
        val old = plan ?: return
        if (switching) return
        switching = true
        mpvTried = true
        media3Failed = true
        val pos = player?.currentPosition ?: 0L
        lifecycleScope.launch {
            try {
                playback.stopEncoding(old)
                val next = runCatching {
                    playback.resolve(
                        itemId = old.itemId, startMs = pos, audioIndex = currentAudio, subtitleIndex = currentSubtitle ?: -1,
                        mediaSourceId = old.mediaSourceId, quality = sessionQuality, engine = EngineChoice.MPV,
                    )
                }.onFailure { Log.w(TAG, "PlaybackInfo voor mpv-terugval mislukt", it) }.getOrNull()
                if (next != null && next.method == PlayMethod.DIRECT_PLAY) {
                    Log.w(TAG, "Media3-fout ($errorName): overgeschakeld naar mpv")
                    state.toast = tr("Overgeschakeld naar mpv", "Switched to mpv")
                    play(next.copy(engineNote = tr("terugval na Media3-fout ($errorName)", "fallback after Media3 error ($errorName)")), pos)
                    return@launch
                }
                next?.let { playback.stopEncoding(it) }
            } catch (t: Throwable) {
                Log.w(TAG, "Overschakelen naar mpv mislukt", t)
            } finally {
                switching = false
            }
            if (plan !== old) return@launch
            fallbackTried = true
            restart(currentAudio, currentSubtitle, forceTranscode = true,
                message = tr("Direct afspelen lukte niet ($errorName). De server zet het nu om…", "Direct play failed ($errorName). The server is converting it now…"))
        }
    }

    /** Andere engine voor deze sessie (⋯ → Speler): opnieuw vragen op dezelfde positie. */
    private fun selectEngine(choice: EngineChoice) {
        if (casting) return toast(tr("Tijdens het casten speelt de Chromecast", "While casting, the Chromecast plays"))
        state.engineChoice = choice
        if (choice == sessionEngine) return
        sessionEngine = choice
        mpvTried = false
        media3Failed = false
        fallbackTried = false
        if (plan == null) return toast(tr("Engine kiezen kan alleen bij items van een server", "Choosing the engine only works for items from a server"))
        state.panel = null
        state.toast = tr("Speler: ${choice.label}", "Player: ${choice.label}")
        restart(currentAudio, currentSubtitle, forceTranscode = false, keepForced = false)
    }

    // --- Kwaliteit -----------------------------------------------------------------------

    private fun publishQuality(p: PlaybackPlan) {
        state.quality = p.quality
        state.qualityChoices = Quality.choicesFor(p.sourceWidth, p.sourceHeight)
        val tier = Quality.sourceTier(p.sourceWidth, p.sourceHeight)?.let { if (it == 2160) "4K" else "${it}p" }
        state.sourceLabel = listOfNotNull(tier, p.source.bitrate?.takeIf { it > 0 }?.let { Quality.mbit(it) })
            .joinToString(" · ").ifBlank { null }
    }

    /**
     * Andere kwaliteit voor deze sessie. Nieuwe PlaybackInfo met de nieuwe limieten, op dezelfde positie en
     * met dezelfde sporen; de oude transcode wordt gestopt (via [restart]). Als er niets verandert (direct
     * play en de bron past binnen de nieuwe stand) hoeft de stream niet opnieuw.
     */
    private fun selectQuality(q: Quality) {
        val p = plan ?: return toast(tr("Kwaliteit kiezen kan alleen bij items van een server", "Choosing quality only works for items from a server"))
        if (offline != null) return toast(tr("Gedownload in ${p.quality.label}", "Downloaded in ${p.quality.label}"))
        if (switching) return
        if (q == p.quality) { state.panel = null; return }
        sessionQuality = q
        state.panel = null
        val stillDirect = p.method == PlayMethod.DIRECT_PLAY && !p.forcedTranscode &&
            !Quality.limits(q, p.sourceWidth, p.sourceHeight, p.source.bitrate)
        if (stillDirect) {
            val np = p.copy(quality = q, onMobileData = false)
            plan = np
            publishQuality(np)
            state.toast = tr("Kwaliteit: ${q.label} · blijft direct", "Quality: ${q.label} · stays direct")
            return
        }
        state.quality = q
        state.toast = tr("Kwaliteit: ${q.fullLabel}", "Quality: ${q.fullLabel}")
        restart(currentAudio, currentSubtitle, forceTranscode = false, quality = q)
    }

    // --- Ondertitelstijl -----------------------------------------------------------------

    /** Grootte en stijl op de SubtitleView (Media3-tekst) en de lettergrootte voor libass. */
    private fun applySubtitleStyle(s: SubtitleSettings) {
        val sv = view.subtitleView
        if (sv != null) {
            if (s.useSystemStyle) {
                sv.setUserDefaultStyle()
                sv.setUserDefaultTextSize()
            } else {
                val c = SubtitleRules.colors(s)
                sv.setStyle(CaptionStyleCompat(c.foreground, c.background, c.window, c.edge, c.edgeColor, null))
                sv.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * s.size.scale)
            }
            // Onze grootte wint van lettergroottes in het bestand (SRT/VTT/TTML); kleuren uit het bestand blijven.
            sv.setApplyEmbeddedFontSizes(false)
        }
        val scale = if (s.useSystemStyle) systemCaptionScale() else s.size.scale
        engine?.let { PlayerFactory.setAssFontScale(it, scale) }
        mpv?.let { m ->
            if (s.useSystemStyle) m.setSubtitleStyle(scale, null, null, outline = true, shadow = false)
            else {
                val c = SubtitleRules.colors(s)
                m.setSubtitleStyle(scale, c.foreground, c.background,
                    outline = c.edge == CaptionStyleCompat.EDGE_TYPE_OUTLINE, shadow = c.edge == CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW)
            }
        }
    }

    private fun systemCaptionScale(): Float = runCatching {
        getSystemService(android.view.accessibility.CaptioningManager::class.java)?.fontScale
    }.getOrNull() ?: 1f

    private fun setSubtitleStyle(s: SubtitleSettings) {
        state.subtitleStyle = s
        applySubtitleStyle(s)
        lifecycleScope.launch {
            val old = subtitlePrefs.current()
            if (old.useSystemStyle != s.useSystemStyle) subtitlePrefs.setUseSystemStyle(s.useSystemStyle)
            if (old.size != s.size) subtitlePrefs.setSize(s.size)
            if (old.color != s.color) subtitlePrefs.setColor(s.color)
            if (old.background != s.background) subtitlePrefs.setBackground(s.background)
        }
    }

    // --- Spoorkeuze ----------------------------------------------------------------------

    /** Sporenlijsten voor de panelen (Audio / Ondertitels / Onder water). */
    private fun publishTracks() {
        val p = plan
        if (p == null) {
            state.audioTracks = emptyList(); state.subtitleTracks = emptyList()
        } else {
            state.audioTracks = p.audioStreams.map { a ->
                TrackOption(a.index, a.title ?: listOfNotNull(a.language, a.codec).joinToString(" · "),
                    listOfNotNull(a.codec?.uppercase(), a.channels?.let { "${it}ch" }, a.language).joinToString(" · ").ifBlank { null })
            }
            state.subtitleTracks = p.subtitleStreams.map { s ->
                val viaServer = p.method == PlayMethod.DIRECT_PLAY && p.subtitleDelivery[s.index] == SubtitleDeliveryMethod.ENCODE
                TrackOption(s.index, s.title ?: listOfNotNull(s.language, s.codec).joinToString(" · "),
                    listOfNotNull(s.codec?.uppercase(), if (s.isExternal) tr("extern", "external") else null, if (s.isForced) tr("geforceerd", "forced") else null,
                        if (viaServer) tr("via server", "via server") else null).joinToString(" · ").ifBlank { null })
            }
        }
        state.currentAudio = currentAudio
        state.currentSubtitle = currentSubtitle
    }

    private fun selectAudio(index: Int) {
        val p = plan ?: return toast(tr("Sporen kiezen kan alleen bij items van een server", "Choosing tracks only works for items from a server"))
        if (index == currentAudio) return
        if (casting || StreamDecision.needsNewRequest(p.method, currentAudio, currentSubtitle, index, currentSubtitle, p.subtitleDelivery)) {
            restart(index, currentSubtitle, forceTranscode = false)
        } else {
            currentAudio = index
            if (p.engine == PlayerEngine.MPV) applyMpvAudio(p, index) else applyMedia3Audio(p, index)
        }
        state.currentAudio = index
        rememberForSeries { key -> p.audioStreams.firstOrNull { it.index == index }?.language?.let { prefs.setSeriesAudio(key, it) } }
    }

    private fun selectSubtitle(index: Int?) {
        val p = plan ?: return toast(tr("Sporen kiezen kan alleen bij items van een server", "Choosing tracks only works for items from a server"))
        if (index == currentSubtitle) return
        if (casting || StreamDecision.needsNewRequest(p.method, currentAudio, currentSubtitle, currentAudio, index, p.subtitleDelivery)) {
            restart(currentAudio, index, forceTranscode = false)
        } else {
            currentSubtitle = index
            if (p.engine == PlayerEngine.MPV) applyMpvSubtitle(p, index) else applyMedia3Subtitle(p, index)
        }
        state.currentSubtitle = index
        rememberForSeries { key ->
            if (index == null) prefs.setSeriesSubtitle(key, SeriesTracks.OFF)
            else p.subtitleStreams.firstOrNull { it.index == index }?.language?.let { prefs.setSeriesSubtitle(key, it) }
        }
    }

    /** Spoorkeuze in een aflevering geldt ook voor de rest van de serie. */
    private fun rememberForSeries(save: suspend (String) -> Unit) {
        val m = state.meta?.takeIf { it.isEpisode } ?: return
        lifecycleScope.launch { runCatching { save(m.syncKey) } }
    }

    /**
     * Vrij: liggend, en het beeld draait mee als je de telefoon omkeert. Vergrendeld: vast op de kant waar
     * hij lag toen je vastzette ([lock] = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE of REVERSE_LANDSCAPE).
     */
    private fun applyRotation(lock: Int?) {
        state.rotationLocked = lock != null
        requestedOrientation = lock ?: ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    /** De liggende kant waarop het scherm nu staat. */
    @Suppress("DEPRECATION")
    private fun currentLandscapeSide(): Int {
        val rotation = if (android.os.Build.VERSION.SDK_INT >= 30) display?.rotation else windowManager.defaultDisplay.rotation
        return if (rotation == android.view.Surface.ROTATION_270) ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
        else ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
    }

    /** Eerste keer dat de sporen bekend zijn: de keuze uit het plan in Media3 zetten. */
    private fun applyInitialTracks(tracks: Tracks) {
        val p = plan ?: return
        if (p.engine != PlayerEngine.MEDIA3) return
        if (tracksApplied || tracks.groups.isEmpty()) return
        tracksApplied = true
        if (p.method == PlayMethod.DIRECT_PLAY) currentAudio?.let { applyMedia3Audio(p, it) }
        applyMedia3Subtitle(p, currentSubtitle)
    }

    // --- Sporen in mpv ---------------------------------------------------------------------

    /**
     * mpv heeft het bestand geladen: losse ondertitels toevoegen (titel `jf:<index>`, zo vinden we ze terug)
     * en de sporen uit het plan zetten. Ingebedde sporen: mpv's `ff-index` = Jellyfin-index (beide ffprobe).
     */
    private fun applyInitialMpvTracks() {
        val p = plan ?: return
        val m = mpv ?: return
        if (p.engine != PlayerEngine.MPV || tracksApplied) return
        tracksApplied = true
        val apply = {
            if (p.method == PlayMethod.DIRECT_PLAY) currentAudio?.let { applyMpvAudio(p, it) }
            applyMpvSubtitle(p, currentSubtitle)
        }
        if (p.externalSubtitles.isEmpty()) apply()
        else {
            var left = p.externalSubtitles.size
            p.externalSubtitles.forEach { s ->
                m.addExternalSubtitle(s.url, "jf:${s.index}", s.language) { if (--left == 0 && plan === p) apply() }
            }
        }
    }

    private fun applyMpvAudio(p: PlaybackPlan, jellyfinIndex: Int) {
        val m = mpv ?: return
        val audio = m.tracks.filter { it.type == "audio" }
        val t = audio.firstOrNull { !it.external && it.ffIndex == jellyfinIndex }
            ?: audio.filter { !it.external }.getOrNull(p.audioStreams.filter { !it.isExternal }.indexOfFirst { it.index == jellyfinIndex })
            ?: return
        if (!t.selected) m.selectAudio(t.id)
    }

    private fun applyMpvSubtitle(p: PlaybackPlan, jellyfinIndex: Int?) {
        val m = mpv ?: return
        val burned = jellyfinIndex != null && p.subtitleDelivery[jellyfinIndex] == SubtitleDeliveryMethod.ENCODE
        if (jellyfinIndex == null || burned) { if (subsSelected(m)) m.selectSubtitle(null); return }
        val subs = m.tracks.filter { it.type == "sub" }
        val t = subs.firstOrNull { it.external && it.title == "jf:$jellyfinIndex" }
            ?: subs.firstOrNull { !it.external && it.ffIndex == jellyfinIndex }
            ?: subs.filter { !it.external }.getOrNull(p.subtitleStreams.filter { !it.isExternal }.indexOfFirst { it.index == jellyfinIndex })
        Log.i(TAG, "mpv-ondertitel: Jellyfin $jellyfinIndex → mpv ${t?.id} (${t?.title}); sporen ${subs.map { "${it.id}/ff${it.ffIndex}${if (it.selected) "*" else ""}" }}")
        // Niet opnieuw zetten als mpv dit spoor al koos (scheelt een onnodige herlaadronde van de ondertitels).
        if (t?.selected != true) m.selectSubtitle(t?.id)
    }

    private fun subsSelected(m: MpvPlayer) = m.tracks.any { it.type == "sub" && it.selected }

    private fun applyMedia3Audio(p: PlaybackPlan, jellyfinIndex: Int) {
        val exo = exo ?: return
        val groups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val internal = p.audioStreams.filter { !it.isExternal }
        val pos = internal.indexOfFirst { it.index == jellyfinIndex }
        val group = groups.getOrNull(pos)
            ?: internal.getOrNull(pos)?.language?.let { lang -> groups.firstOrNull { it.getTrackFormat(0).language == lang } }
            ?: return
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
    }

    private fun applyMedia3Subtitle(p: PlaybackPlan, jellyfinIndex: Int?) {
        val exo = exo ?: return
        val burned = jellyfinIndex != null && p.subtitleDelivery[jellyfinIndex] == SubtitleDeliveryMethod.ENCODE
        val textGroups = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        val group = if (jellyfinIndex == null || burned) null else {
            val external = p.externalSubtitles.any { it.index == jellyfinIndex }
            if (external) {
                val id = (EXT_SUB_ID_BASE + jellyfinIndex).toString()
                textGroups.firstOrNull { g -> isExternalId(g.getTrackFormat(0).id, id) || isExternalId(g.mediaTrackGroup.id, id) }
            } else {
                // Ingebedde sporen: zelfde volgorde als in het bestand (en dus als bij Jellyfin).
                val embeddedGroups = textGroups.filterNot { g -> p.externalSubtitles.any { s ->
                    val id = (EXT_SUB_ID_BASE + s.index).toString()
                    isExternalId(g.getTrackFormat(0).id, id) || isExternalId(g.mediaTrackGroup.id, id)
                } }
                val embeddedStreams = p.subtitleStreams.filter { !it.isExternal }
                embeddedGroups.getOrNull(embeddedStreams.indexOfFirst { it.index == jellyfinIndex })
            }
        }
        val b = exo.trackSelectionParameters.buildUpon()
        if (group == null) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT)
        } else {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
        }
        exo.trackSelectionParameters = b.build()
    }

    private fun isExternalId(formatId: String?, id: String) =
        formatId != null && (formatId == id || formatId.endsWith(":$id"))

    // --- Speler-events -------------------------------------------------------------------

    private val playerListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val p = plan
            if (p != null && offline != null) { onLocalError(error); return }
            val code = error.errorCode
            // 3xxx = parsen/formaat, 4xxx = decoder, 5xxx = audio-uitgang
            val decoderOrFormat = code in 3000..5999
            // Eerst mpv (direct play, zelfde positie), pas daarna de server laten omzetten.
            if (p != null && !switching && EngineChooser.fallbackToMpv(sessionEngine ?: EngineChoice.DEFAULT, p.engine, code, mpvTried)) {
                Log.w(TAG, "Media3 faalde (${error.errorCodeName}), probeer mpv", error)
                fallbackToMpv(error.errorCodeName)
                return
            }
            // mpv kon het niet: transcode via Media3.
            if (p != null && p.engine == PlayerEngine.MPV && !fallbackTried && !switching) {
                fallbackTried = true
                Log.w(TAG, "mpv faalde (${error.message}), terugval naar transcode via Media3", error)
                restart(currentAudio, currentSubtitle, forceTranscode = true,
                    message = tr("mpv kon dit niet afspelen. De server zet het nu om…", "mpv couldn't play this. The server is converting it now…"))
                return
            }
            if (p != null && !fallbackTried && !p.forcedTranscode && p.method != PlayMethod.TRANSCODE && decoderOrFormat) {
                fallbackTried = true
                Log.w(TAG, "Direct afspelen mislukt (${error.errorCodeName}), terugval naar transcode", error)
                restart(currentAudio, currentSubtitle, forceTranscode = true,
                    message = tr("Direct afspelen lukte niet (${error.errorCodeName}). De server zet het nu om…", "Direct play failed (${error.errorCodeName}). The server is converting it now…"))
                return
            }
            Toast.makeText(this@PlayerActivity, tr("Afspelen mislukt: ${error.errorCodeName}\n${error.cause?.message ?: ""}", "Playback failed: ${error.errorCodeName}\n${error.cause?.message ?: ""}"), Toast.LENGTH_LONG).show()
        }

        override fun onTracksChanged(tracks: Tracks) = applyInitialTracks(tracks)

        override fun onPlaybackStateChanged(playbackState: Int) {
            state.isBuffering = playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE
            if (playbackState == Player.STATE_ENDED) onEnded()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            state.isPlaying = isPlaying
            // Kijktijd van deze sessie (voor ReviewPrompt: pas na echt kijken om een beoordeling vragen)
            val now = android.os.SystemClock.elapsedRealtime()
            if (isPlaying) { if (playingSince == 0L) playingSince = now }
            else if (playingSince != 0L) { watchedMs += now - playingSince; playingSince = 0L }
            // Scherm alleen aan houden tijdens afspelen
            if (isPlaying) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            updatePip()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                state.videoAspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                updatePip()
            }
        }
    }

    private val analytics = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
            rt = rt.copy(videoDecoder = decoderName)
        }
        override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
            rt = rt.copy(audioDecoder = decoderName)
        }
        override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
            rt = rt.copy(videoFormat = format)
        }
        override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
            rt = rt.copy(audioFormat = format)
        }
        override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
            rt = rt.copy(audioOutputEncoding = audioTrackConfig.encoding)
        }
    }

    private fun onEnded() {
        if (state.stillWatchingAskedAt != null) return
        val next = state.meta?.nextEpisode
        when {
            state.sleepAfterItem -> { state.sleepAfterItem = false; finish() }
            next != null && state.autoPlayNext && !state.upNextDismissed -> autoAdvance()
            else -> finish()
        }
    }

    // --- Ticker: positie, segmenten, volgende aflevering, slaaptimer, afspeelinfo ---------

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = lifecycleScope.launch {
            var tick = 0
            while (isActive) {
                val exo = player
                val now = System.currentTimeMillis()
                state.nowMs = now
                if (exo != null) {
                    if (exo.isPlaying && lastPlayTickMs > 0) stillWatching.onPlayed(now - lastPlayTickMs)
                    lastPlayTickMs = now
                    state.positionMs = exo.currentPosition.coerceAtLeast(0)
                    if (exo.isPlaying && state.positionMs > state.furthestMs) state.furthestMs = state.positionMs
                    state.durationMs = exo.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: state.meta?.runtimeMs ?: 0
                    state.bufferedMs = exo.bufferedPosition
                    state.isPlaying = exo.isPlaying
                    onSegmentsTick(state.positionMs)
                    if (tick % 4 == 0) refreshStats(tick / 4)
                }
                state.sleepEndsAt?.let { end ->
                    if (now >= end) {
                        state.sleepEndsAt = null
                        player?.pause()
                        state.toast = tr("Slaaptimer: gepauzeerd", "Sleep timer: paused")
                    }
                }
                tick++
                delay(250)
            }
        }
    }

    private fun onSegmentsTick(pos: Long) {
        if (state.scrub != null || switching || state.stillWatchingAskedAt != null) return
        val segs = state.segments
        when (val d = skip.onPosition(pos, segs)) {
            SkipDecision.None -> state.skipSegment = null
            is SkipDecision.Show -> state.skipSegment = d.segment
            is SkipDecision.AutoSkip -> {
                state.toast = tr("${d.segment.kind.label} overgeslagen", "${d.segment.kind.label} skipped")
                doSkip(d.segment, auto = true)
            }
        }
        val dur = state.durationMs
        if (UpNext.shouldShow(pos, dur, segs, state.hasNext, state.upNextDismissed)) {
            if (state.upNextStartedAt == null) state.upNextStartedAt = state.nowMs
            val started = state.upNextStartedAt!!
            if (state.autoPlayNext && !state.sleepAfterItem && UpNext.secondsLeft(state.nowMs, started) == 0) {
                state.upNextStartedAt = null
                autoAdvance()
            }
        } else state.upNextStartedAt = null
    }

    private fun doSkip(s: Segment, auto: Boolean = false) {
        skip.markDone(s)
        val dur = state.durationMs
        when {
            SegmentLogic.endsItem(s, dur) && s.kind == SegmentKind.OUTRO && state.hasNext && !state.sleepAfterItem ->
                if (auto) autoAdvance() else playNext()
            else -> player?.seekTo(SegmentLogic.skipTarget(s, dur))
        }
        state.skipSegment = null
    }

    private suspend fun refreshStats(second: Int) {
        val pl = player ?: return
        val p = plan
        // Transcode-info van de server: elke 3 s als het paneel open is, anders af en toe (voor het signaalpad)
        val wantServer = p != null && p.isTranscoding && (if (state.panel == Panel.STATS) second % 3 == 0 else second % 15 == 2)
        if (wantServer) rt = rt.copy(transcoding = playback.transcodingInfo(p!!) ?: rt.transcoding)
        val m = mpv
        val e = exo
        rt = if (m != null) rt.copy(
            engine = PlayerEngine.MPV,
            mpv = m.stats,
            droppedFrames = m.stats.droppedFrames.toInt(),
            bufferedMs = pl.totalBufferedDuration,
        ) else rt.copy(
            engine = PlayerEngine.MEDIA3,
            droppedFrames = e?.videoDecoderCounters?.droppedBufferCount ?: rt.droppedFrames,
            bufferedMs = pl.totalBufferedDuration,
        )
        state.signal = PlaybackStats.signalInput(p, rt)
        if (state.panel == Panel.STATS || state.statsText.isEmpty()) state.statsText = PlaybackStats.build(p, rt)
    }

    // --- Rapportage ----------------------------------------------------------------------

    private fun startProgressReporting() {
        progressJob?.cancel()
        progressJob = lifecycleScope.launch {
            while (isActive) {
                delay(10_000)
                val p = plan ?: continue
                val exo = player ?: continue
                if (!switching) playback.reportProgress(p, exo.currentPosition, !exo.isPlaying, currentAudio, currentSubtitle)
            }
        }
    }

    private fun stopSession() {
        progressJob?.cancel()
        metaJob?.cancel()
        val p = plan ?: return
        val pos = player?.currentPosition ?: return
        // Kort blokkeren zodat de positie (Verder kijken) zeker bij de server komt en de transcode stopt
        val reported = runBlocking {
            withTimeoutOrNull(2000) {
                val r = playback.reportStop(p, pos)
                playback.stopEncoding(p)
                r.isSuccess
            }
        } == true
        offline?.let { recordLocalProgress(it, p, pos, reported) }
        plan = null
    }

    private fun releasePlayer() {
        view.player = null
        engine?.let { e ->
            e.player.removeListener(playerListener)
            e.player.release()
            runCatching { e.ass?.release() }
        }
        engine = null
        mpv?.let { m ->
            m.removeListener(playerListener)
            m.onFileLoaded = null
            m.release()
        }
        mpv = null
        state.engine = null
    }

    private fun playEpisode(id: UUID) {
        if (casting) return castItem(id)
        stopSession()
        releasePlayer()
        start(Intent(this, PlayerActivity::class.java).putExtra(EXTRA_ITEM_ID, id.toString()).putExtra(EXTRA_START_MS, 0L))
    }

    private fun playNext() {
        state.meta?.nextEpisode?.let { playEpisode(it.id) }
    }

    // --- Ben je nog aan het kijken? --------------------------------------------------------

    /** De speler zou zelf de volgende aflevering starten: eerst vragen als de grens bereikt is. */
    private fun autoAdvance() {
        if (state.stillWatchingAskedAt != null) return
        if (stillWatching.onAutoAdvance()) askStillWatching() else playNext()
    }

    /** Pauzeren (bij de aftiteling of het einde) en de vraag tonen; in beeld-in-beeld alleen pauzeren. */
    private fun askStillWatching() {
        player?.pause()
        if (state.scrub != null) scrubber.end(commit = false)
        state.upNextStartedAt = null
        state.skipSegment = null
        state.panel = null
        state.onderWater = false
        state.infoCard = false
        state.osdVisible = false
        state.stillWatchingAskedAt = System.currentTimeMillis()
    }

    private fun continueWatching() {
        if (state.stillWatchingAskedAt == null) return
        state.stillWatchingAskedAt = null
        stillWatching.onInteraction()
        if (state.hasNext) playNext() else player?.play()
    }

    /** Iets van de gebruiker (aanraking, toets, beeld-in-beeld-knop). */
    private fun userInteraction() {
        if (state.stillWatchingAskedAt == null) stillWatching.onInteraction()
    }

    /** Bediening via melding/koptelefoon (MediaSession). true = afgehandeld. */
    private fun onExternalCommand(play: Boolean): Boolean {
        if (state.stillWatchingAskedAt != null) {
            if (play) { continueWatching(); return true }
            return false
        }
        stillWatching.onInteraction()
        return false
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) userInteraction()
        return super.dispatchTouchEvent(ev)
    }

    // --- Sync ----------------------------------------------------------------------------

    private fun applySync(o: SyncOffsets) {
        state.sync = o
        engine?.sync?.let {
            it.audioDelayUs = o.audioDelayMs * 1000L
            it.subtitleOffsetUs = o.subtitleOffsetMs * 1000L
        }
        mpv?.let {
            it.setAudioDelayMs(o.audioDelayMs)
            it.setSubtitleDelayMs(o.subtitleOffsetMs)
        }
    }

    // --- Zoeken, haptiek, trickplay ------------------------------------------------------

    private fun seekBy(delta: Long) {
        val exo = player ?: return
        val dur = exo.duration.takeIf { it != C.TIME_UNSET } ?: Long.MAX_VALUE
        val target = (exo.currentPosition + delta).coerceIn(0, dur)
        exo.seekTo(target) // afspeelstand blijft zoals hij was
        val side = if (delta < 0) -1 else 1
        val prev = state.seekFeedback
        val total = if (prev != null && prev.side == side) prev.totalMs + delta else delta
        state.seekFeedback = SeekFeedback(side, total, System.nanoTime())
        state.positionMs = target
        state.poke()
    }

    private fun haptic(d: Detent) {
        if (isTv) return
        val v = window.decorView
        when (d) {
            Detent.TICK -> v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            Detent.CHAPTER -> v.performHapticFeedback(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
            )
            Detent.SEGMENT -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                v.postDelayed({ v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }, 90)
            }
            Detent.NONE -> {}
        }
    }

    private var previewJob: Job? = null
    @Volatile private var previewWanted = -1L

    /** Laadt het trickplay-plaatje voor de nieuwste gevraagde positie (oude verzoeken vallen weg). */
    private fun preview(ms: Long) {
        val meta = state.meta ?: return
        val spec = meta.trickplay ?: return
        previewWanted = ms
        if (previewJob?.isActive == true) return
        previewJob = lifecycleScope.launch {
            var lastCell: Any? = null
            while (state.scrub != null) {
                val want = previewWanted
                val cell = Geometry.trickplayCell(spec, want)
                if (cell != lastCell) {
                    lastCell = cell
                    val bmp = metaRepo.trickplayFrame(meta.itemId, plan?.mediaSourceId, spec, want)
                    if (state.scrub != null && bmp != null) state.trickFrame = bmp.asImageBitmap()
                }
                if (previewWanted == want) break
            }
        }
    }

    // --- Helderheid / volume -------------------------------------------------------------

    private fun currentBrightness(): Float {
        val v = window.attributes.screenBrightness
        if (v >= 0) return v
        return runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(0.5f)
    }

    private fun currentVolume(): Float {
        if (volumeFrac >= 0) return volumeFrac
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    }

    // --- Acties voor de OSD --------------------------------------------------------------

    private inner class Actions : PlayerActions {
        override val scrubber: ScrubController get() = this@PlayerActivity.scrubber
        override fun togglePlay() {
            val p = player ?: return
            if (p.playbackState == Player.STATE_ENDED) p.seekTo(0)
            if (p.isPlaying) p.pause() else p.play()
            state.poke()
        }
        override fun seekTo(ms: Long) { player?.seekTo(ms); state.positionMs = ms; state.poke() }
        override fun exactPositionMs(): Long = player?.currentPosition?.coerceAtLeast(0) ?: state.positionMs
        override fun seekBy(deltaMs: Long) = this@PlayerActivity.seekBy(deltaMs)
        override fun skipSegment() { state.skipSegment?.let { doSkip(it) } }
        override fun stillWatchingContinue() = continueWatching()
        override fun stillWatchingStop() = finish()
        override fun playNext() = this@PlayerActivity.playNext()
        override fun playEpisode(id: UUID) = this@PlayerActivity.playEpisode(id)
        override fun selectAudio(index: Int) = this@PlayerActivity.selectAudio(index)
        override fun selectSubtitle(index: Int?) = this@PlayerActivity.selectSubtitle(index)
        override fun selectQuality(q: Quality) = this@PlayerActivity.selectQuality(q)
        override fun setSubtitleStyle(s: SubtitleSettings) = this@PlayerActivity.setSubtitleStyle(s)
        override fun selectEngine(choice: EngineChoice) = this@PlayerActivity.selectEngine(choice)
        override fun setSpeed(speed: Float) {
            state.speed = speed
            player?.setPlaybackSpeed(speed)
        }
        override fun setSync(offsets: SyncOffsets) {
            applySync(offsets)
            val key = state.meta?.syncKey ?: return
            lifecycleScope.launch { prefs.setSync(key, offsets) }
        }
        override fun setSleep(minutes: Int?, afterItem: Boolean) {
            state.sleepEndsAt = minutes?.let { System.currentTimeMillis() + it * 60_000L }
            state.sleepAfterItem = afterItem
            state.toast = when {
                afterItem -> tr("Stopt na dit item", "Stops after this item")
                minutes != null -> tr("Slaaptimer: $minutes min", "Sleep timer: $minutes min")
                else -> tr("Slaaptimer uit", "Sleep timer off")
            }
        }
        override fun setAutoSkip(kind: SegmentKind, enabled: Boolean) {
            lifecycleScope.launch { prefs.setAutoSkip(kind, enabled) }
        }
        override fun setAutoPlayNext(enabled: Boolean) {
            lifecycleScope.launch { prefs.setAutoPlayNext(enabled) }
        }
        override fun toggleRotationLock() {
            val lock = if (state.rotationLocked) null else currentLandscapeSide()
            applyRotation(lock)
            state.toast = if (lock != null) tr("Draaien vergrendeld", "Rotation locked") else tr("Draait mee met je telefoon", "Rotates with your phone")
            lifecycleScope.launch { runCatching { prefs.setRotationLock(lock) } }
        }

        override fun setZoom(zoom: Boolean) {
            state.zoom = zoom
            view.resizeMode = if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            state.toast = if (zoom) tr("Vullen", "Fill") else tr("Passend", "Fit")
        }
        override fun enterPip() = this@PlayerActivity.enterPip(userRequested = true)
        override fun close() = finish()
        override fun adjustLevel(kind: LevelKind, delta: Float): Float = when (kind) {
            LevelKind.BRIGHTNESS -> {
                val v = (currentBrightness() + delta).coerceIn(0.01f, 1f)
                window.attributes = window.attributes.apply { screenBrightness = v }
                v
            }
            LevelKind.VOLUME -> castVolume(delta) ?: run {
                val v = (currentVolume() + delta).coerceIn(0f, 1f)
                volumeFrac = v
                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).roundToInt(), 0) }
                v
            }
        }
        override fun currentLevel(kind: LevelKind): Float = when (kind) {
            LevelKind.BRIGHTNESS -> currentBrightness()
            LevelKind.VOLUME -> castVolume(null) ?: run { volumeFrac = -1f; currentVolume() }
        }
        override fun simulateDecoderError() {
            if (exo == null) { state.toast = tr("Speelt niet met Media3", "Not playing with Media3"); return }
            playerListener.onPlayerError(PlaybackException(tr("Test: nep-decoderfout", "Test: fake decoder error"), null, PlaybackException.ERROR_CODE_DECODING_FAILED))
        }
        override fun loadDebugSegments() {
            val dur = state.durationMs.takeIf { it > 0 } ?: return
            val m = state.meta ?: return
            val segs = SegmentLogic.clean(listOf(
                Segment(SegmentKind.INTRO, 20_000, 80_000),
                Segment(SegmentKind.OUTRO, (dur - 90_000).coerceAtLeast(100_000), dur),
            ))
            val chapters = (0 until dur step 300_000L).mapIndexed { i, ms -> ChapterMark(i, tr("Hoofdstuk ${i + 1}", "Chapter ${i + 1}"), ms, null) }
            skip.reset()
            state.meta = m.copy(segments = segs, chapters = chapters)
            state.toast = tr("Test-segmenten geladen", "Test segments loaded")
        }
    }

    // --- Toetsen (TV-contract) ------------------------------------------------------------

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (state.inPip) return super.dispatchKeyEvent(event)
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        if (state.stillWatchingAskedAt != null) {
            // Vraag in beeld: D-pad/OK bedienen de twee knoppen; afspelen-toets = verder kijken
            if (code == KeyEvent.KEYCODE_MEDIA_PLAY || code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                if (down && event.repeatCount == 0) continueWatching()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        if (down) userInteraction()
        val up = event.action == KeyEvent.ACTION_UP
        if (up && code == swallowKeyUp) { swallowKeyUp = -1; return true }
        if (down) state.poke()

        // Mediatoetsen werken altijd
        when (code) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if (down && event.repeatCount == 0) {
                    val p = player
                    when (code) {
                        KeyEvent.KEYCODE_MEDIA_PLAY -> p?.play()
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> p?.pause()
                        else -> Actions().togglePlay()
                    }
                }
                return true
            }
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_BLUE -> {
                if (down) state.panel = if (state.panel == Panel.STATS) null else Panel.STATS
                return true
            }
            KeyEvent.KEYCODE_CAPTIONS -> { if (down) state.panel = Panel.SUBTITLES; return true }
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> { if (down) state.panel = Panel.AUDIO; return true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (down && state.hasNext) playNext(); return true }
        }

        val noPanels = state.panel == null && !state.onderWater
        val seekContext = noPanels && (!state.osdVisible || state.infoCard || state.scrubberFocused)
        val isLeftRight = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT ||
            code == KeyEvent.KEYCODE_MEDIA_REWIND || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        val mediaSeek = code == KeyEvent.KEYCODE_MEDIA_REWIND || code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
        if (isLeftRight && (seekContext || mediaSeek)) {
            val dir = if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_MEDIA_REWIND) -1 else 1
            if (down) {
                if (event.repeatCount == 0) seekBy(dir * SEEK_STEP_MS) else scrubber.tvRepeat(dir)
            } else if (up) scrubber.tvRelease()
            return true
        }

        if (down && event.repeatCount == 0 && noPanels && !state.osdVisible && !state.infoCard) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    val seg = state.skipSegment
                    if (seg != null) doSkip(seg)
                    else { Actions().togglePlay(); state.osdVisible = true }
                    swallowKeyUp = code
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> { state.infoCard = true; swallowKeyUp = code; return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { state.onderWater = true; swallowKeyUp = code; return true }
            }
        }
        if (down && state.infoCard && noPanels && code == KeyEvent.KEYCODE_DPAD_DOWN) {
            state.infoCard = false; swallowKeyUp = code; return true
        }
        return super.dispatchKeyEvent(event)
    }

    // --- Beeld-in-beeld ------------------------------------------------------------------

    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val cmd = intent?.getIntExtra(PIP_CMD, 0)
            if (state.stillWatchingAskedAt != null && cmd == PIP_TOGGLE) { continueWatching(); return }
            userInteraction()
            when (cmd) {
                PIP_BACK -> player?.let { it.seekTo((it.currentPosition - SEEK_STEP_MS).coerceAtLeast(0)) }
                PIP_FORWARD -> player?.let { it.seekTo(it.currentPosition + SEEK_STEP_MS) }
                PIP_TOGGLE -> player?.let { if (it.isPlaying) it.pause() else it.play() }
            }
        }
    }

    private fun pipAction(cmd: Int, icon: Int, title: String): RemoteAction {
        val pi = PendingIntent.getBroadcast(
            this, cmd, Intent(ACTION_PIP).setPackage(packageName).putExtra(PIP_CMD, cmd),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return RemoteAction(Icon.createWithResource(this, icon), title, title, pi)
    }

    private fun pipParams(): PictureInPictureParams {
        val exo = player
        val vs = exo?.videoSize
        val w = vs?.let { (it.width * it.pixelWidthHeightRatio).roundToInt() } ?: 0
        val h = vs?.height ?: 0
        val (n, d) = Geometry.pipAspect(w, h)
        val playing = exo?.isPlaying == true
        val b = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(n, d))
            .setActions(listOf(
                pipAction(PIP_BACK, R.drawable.ic_pip_replay10, tr("10 s terug", "Back 10 s")),
                if (playing) pipAction(PIP_TOGGLE, R.drawable.ic_pip_pause, tr("Pauzeren", "Pause")) else pipAction(PIP_TOGGLE, R.drawable.ic_pip_play, tr("Afspelen", "Play")),
                pipAction(PIP_FORWARD, R.drawable.ic_pip_forward10, tr("10 s vooruit", "Forward 10 s")),
            ))
        if (view.width > 0 && view.height > 0) {
            val r = Geometry.visibleVideoRect(view.width, view.height, state.videoAspect, state.zoom)
            val loc = IntArray(2)
            view.getLocationInWindow(loc)
            b.setSourceRectHint(Rect(loc[0] + r[0], loc[1] + r[1], loc[0] + r[2], loc[1] + r[3]))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Automatisch bij Home/omhoog vegen, maar alleen tijdens afspelen
            b.setAutoEnterEnabled(playing && !isTv && !casting)
            // Video: geen naadloze schaal-animatie van de inhoud (aanbeveling van Android voor video)
            b.setSeamlessResizeEnabled(false)
        }
        return b.build()
    }

    private fun updatePip() {
        if (isTv || !::state.isInitialized) return
        runCatching { setPictureInPictureParams(pipParams()) }
    }

    private fun enterPip(userRequested: Boolean) {
        if (isTv || casting) return
        if (!userRequested && player?.isPlaying != true) return
        runCatching { enterPictureInPictureMode(pipParams()) }
            .onFailure { Log.w(TAG, "Beeld-in-beeld mislukt", it) }
    }

    // Android 10/11: zelf in beeld-in-beeld bij Home (12+ doet dat via setAutoEnterEnabled)
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) enterPip(userRequested = false)
    }

    override fun onPictureInPictureModeChanged(isInPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPip, newConfig)
        state.inPip = isInPip
        if (isInPip) {
            scrubber.end(commit = false)
            state.panel = null
            state.onderWater = false
            state.infoCard = false
            state.osdVisible = false
            state.locked = false
        } else if (lifecycle.currentState == Lifecycle.State.CREATED) {
            // Venster weggeveegd/gesloten: stoppen (onDestroy rapporteert de positie)
            finish()
        } else {
            state.osdVisible = true
            state.poke()
            hideSystemBars()
        }
    }

    // --- Ondertitels in beeld houden -----------------------------------------------------

    /**
     * Met de bediening in beeld schuiven de ondertitels omhoog, zodat ze niet over de tijdbalk en de knoppen vallen.
     * Media3: de SubtitleView schuift (geanimeerd); mpv: sub-pos.
     */
    private fun liftSubtitles(lift: Boolean) {
        if (!::view.isInitialized) return   // eerste keer al bij onCreate, vóór de PlayerView bestaat
        val px = if (lift) SUBTITLE_LIFT_DP * resources.displayMetrics.density else 0f
        view.subtitleView?.animate()?.translationY(-px)?.setDuration(200)?.start()
        val h = view.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        mpv?.setSubtitlePosition(100 - (px / h * 100).toInt())
    }

    /** Bij "Vullen" is het beeld groter dan het scherm; ondertitels schuiven dan mee naar binnen. */
    private fun keepSubtitlesOnScreen() {
        val frame = view.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame) ?: return
        val sv = view.subtitleView ?: return
        val padV = ((frame.height - view.height) / 2).coerceAtLeast(0)
        val padH = ((frame.width - view.width) / 2).coerceAtLeast(0)
        if (sv.paddingBottom != padV || sv.paddingLeft != padH) sv.post { sv.setPadding(padH, padV, padH, padV) }
    }

    // --- Chromecast -----------------------------------------------------------------------
    //
    // Tijdens het casten is [player] de CastPlayer: OSD, ticker, zoeken en de MediaSession werken daardoor ongewijzigd.
    // [plan] is dan het Chromecast-plan (eigen PlaySessionId/PlayMethod), dus rapportage en sporenpanelen ook.
    // De lokale speler staat stil (stop, niet vrijgegeven); na de sessie gaat hij verder op de cast-positie (gepauzeerd).

    private var cast: CastController? = null
    /** Er wordt nu naar een Chromecast gespeeld. */
    private var casting = false
    /** Direct play op de Chromecast mislukte al een keer bij dit item: dan transcode. */
    private var castFallbackTried = false
    /**
     * Dit item eerst met het moderne profiel (4K/HEVC/HDR, remux) proberen. Mislukt dat, dan het voorzichtige profiel.
     * Een toestel dat twee keer faalt met het moderne profiel, krijgt voortaan meteen het voorzichtige (onthouden).
     */
    private var castModern = true
    private var castPlanModern = false
    private var castModernFailures = 0
    private val castPrefs by lazy { getSharedPreferences("cast", MODE_PRIVATE) }
    private fun castLegacyDevice(name: String?): Boolean = name != null && name in castPrefs.getStringSet("legacy_devices", emptySet()).orEmpty()
    /** Positie waarop het huidige item naar de Chromecast ging, en of hij het echt heeft afgespeeld. */
    private var castHandoverMs = 0L
    private var castPlayed = false
    private val castRepo by lazy { CastRepository(app.jellyfin, app.session) }
    private val castPlayer: Player? get() = if (casting) cast?.player else null
    private val localPlayer: Player? get() = engine?.player ?: mpv

    /** Cast-knop alleen op telefoons/tablets met Play-services; een al lopende sessie neemt het meteen over. */
    private fun setupCast() {
        if (isTv) return
        val c = CastController.create(this, castListener) ?: return
        cast = c
        state.castAvailable = true
        if (c.isCasting) enterCastMode(c.deviceName)
    }

    private val castListener = object : CastController.Listener {
        override fun onCastStarted(deviceName: String?) {
            if (casting) return
            val p = plan
            if (p == null) {
                // Speler start nog (PlaybackInfo loopt): even wachten en dan overnemen.
                if (intent.getStringExtra(EXTRA_ITEM_ID) != null) {
                    lifecycleScope.launch {
                        repeat(60) { delay(250); if (plan != null || casting) { if (!casting) onCastStarted(deviceName); return@launch } }
                    }
                } else toast(tr("Casten kan alleen bij items van een server", "Casting only works for items from a server"))
                return
            }
            val pos = localPlayer?.currentPosition ?: state.positionMs
            enterCastMode(deviceName)
            switching = true
            lifecycleScope.launch {
                try {
                    playback.reportStop(p, pos)
                    playback.stopEncoding(p)
                    castLoad(p.itemId, pos, currentAudio, currentSubtitle ?: -1, p.mediaSourceId)
                } finally { switching = false }
            }
        }

        override fun onCastEnded() {
            if (!casting) return
            // Nog niet gespeeld op de tv (laden mislukt): terug naar waar we waren.
            // De ticker hield de cast-positie bij (de CastPlayer kan na het einde van de sessie op 0 staan).
            val pos = if (castPlayed) state.positionMs.takeIf { it > 0 } ?: cast?.player?.currentPosition ?: 0L else castHandoverMs
            val p = plan
            leaveCastMode()
            switching = true
            lifecycleScope.launch {
                try {
                    p?.let { playback.reportStop(it, pos); playback.stopEncoding(it) }
                    if (p != null && !isFinishing) resumeLocally(p, pos)
                } finally { switching = false }
            }
        }

        override fun onCastFailed(errorCode: Int?, reason: String?) {
            if (!casting) return
            val p = plan ?: return
            if (castPlanModern) {
                // 4K/HEVC/HDR lukte niet op dit toestel: het voorzichtige profiel (1080p H.264, server zet om)
                castModern = false
                castModernFailures++
                val device = state.castDevice
                if (castModernFailures >= 2 && device != null) runCatching {
                    castPrefs.edit().putStringSet("legacy_devices", castPrefs.getStringSet("legacy_devices", emptySet()).orEmpty() + device).apply()
                }
                Log.w(TAG, "Chromecast: modern profiel mislukt (code $errorCode), terugval")
                toast(tr("Deze Chromecast speelt het origineel niet; de server zet het om…", "This Chromecast can't play the original; the server is converting it…"))
                castRestart(currentAudio, currentSubtitle)
                return
            }
            if (p.method == PlayMethod.DIRECT_PLAY && !castFallbackTried) {
                castFallbackTried = true
                toast(tr("De Chromecast speelt dit bestand niet direct; de server zet het om…", "The Chromecast can't play this file directly; the server is converting it…"))
                castRestart(currentAudio, currentSubtitle, forceTranscode = true)
                return
            }
            lifecycleScope.launch {
                val server = app.session.current()?.serverUrl.orEmpty()
                // Een volledig leesbare melding (een systeem-Toast wordt na twee regels afgekapt en is niet te openen)
                val transcoding = p.method != PlayMethod.DIRECT_PLAY
                val v = p.source.mediaStreams?.firstOrNull { it.type == org.jellyfin.sdk.model.api.MediaStreamType.VIDEO }
                val what = listOfNotNull(v?.codec?.uppercase(), v?.height?.let { "${it}p" }, v?.videoRangeType?.serialName?.takeIf { it != "SDR" })
                    .joinToString(" ")
                val msg = listOfNotNull(
                    CastHints.explain(errorCode, transcoding) ?: CastHints.loadFailed(server),
                    tr("Bron: ${what.ifBlank { "?" }} · ${if (transcoding) "omgezet door de server" else "origineel bestand"}",
                        "Source: ${what.ifBlank { "?" }} · ${if (transcoding) "converted by the server" else "original file"}"),
                    reason?.takeIf { it.isNotBlank() }?.let { tr("Melding van de Chromecast: $it", "Chromecast says: $it") },
                ).joinToString("\n\n")
                if (!isFinishing) android.app.AlertDialog.Builder(this@PlayerActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(tr("Casten mislukt", "Casting failed"))
                    .setMessage(msg)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
                CastSupport.endSession(this@PlayerActivity)
            }
        }

        override fun onCastFinished() = onEnded()
    }

    /** Alleen afspeelstand/buffer; de rest leest de ticker uit [player]. */
    private val castPlayerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            state.isPlaying = isPlaying
            if (isPlaying) castPlayed = true
        }
        override fun onPlaybackStateChanged(playbackState: Int) { state.isBuffering = playbackState == Player.STATE_BUFFERING }
    }

    private fun enterCastMode(deviceName: String?) {
        val c = cast ?: return
        casting = true
        castFallbackTried = false
        castModernFailures = 0
        castModern = !castLegacyDevice(deviceName)
        state.castDevice = deviceName ?: "Chromecast"
        state.panel = null
        localPlayer?.let { runCatching { it.stop() } }
        c.player.addListener(castPlayerListener)
        attachSession(c.player)
        rt = RuntimeStats()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        updatePip()
    }

    private fun leaveCastMode() {
        casting = false
        state.castDevice = null
        cast?.player?.removeListener(castPlayerListener)
        localPlayer?.let { attachSession(it) }
        rt = RuntimeStats(buffer = bufferTarget)
    }

    /**
     * Vraag een Chromecast-stream aan en start hem op [posMs]. Niet bereikbaar serveradres, of de server weigert:
     * melding en de sessie stoppen (dan speelt de telefoon verder).
     */
    private suspend fun castLoad(itemId: UUID, posMs: Long, audio: Int?, subtitle: Int?, mediaSourceId: String?, forceTranscode: Boolean = false) {
        val c = cast ?: return
        val server = app.session.current()?.serverUrl.orEmpty()
        CastHints.unreachable(server)?.let { msg ->
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            CastSupport.endSession(this)
            return
        }
        val settings = prefs.current()
        // De Chromecast hangt aan het wifi: de thuis-kwaliteit, of wat in de speler gekozen is.
        val q = sessionQuality ?: settings.qualityWifi
        val modern = castModern && !forceTranscode
        val next = runCatching { castRepo.resolve(itemId, posMs, audio, subtitle, mediaSourceId, q, settings, forceTranscode, modern) }
            .getOrElse {
                Log.w(TAG, "PlaybackInfo voor Chromecast mislukt", it)
                Toast.makeText(this, tr("Casten mislukt: ${it.message}", "Casting failed: ${it.message}"), Toast.LENGTH_LONG).show()
                CastSupport.endSession(this)
                return
            }
        if (!casting) { playback.stopEncoding(next); return }
        castPlanModern = modern
        plan = next
        currentAudio = next.audioIndex
        currentSubtitle = next.subtitleIndex
        tracksApplied = true
        publishTracks()
        publishQuality(next)
        state.isBuffering = true
        val meta = state.meta?.takeIf { it.itemId == itemId }
        val title = meta?.let { if (it.isEpisode) it.subtitle ?: it.title else it.title } ?: state.title.ifBlank { null }
        val sub = meta?.takeIf { it.isEpisode }?.title
        val art = server.takeIf { it.isNotBlank() }?.let { Uri.parse("${it.trimEnd('/')}/Items/$itemId/Images/Primary?maxHeight=720&quality=90") }
        castHandoverMs = posMs
        castPlayed = false
        c.load(next, castRepo.mimeType(next), title, sub, art, posMs)
        playback.reportStart(next, posMs)
    }

    /** Ander spoor/kwaliteit of terugval tijdens het casten: nieuwe aanvraag op dezelfde positie. */
    private fun castRestart(audio: Int?, subtitle: Int?, forceTranscode: Boolean = false) {
        val old = plan ?: return
        if (switching) return
        switching = true
        val pos = cast?.player?.currentPosition ?: state.positionMs
        lifecycleScope.launch {
            try {
                playback.stopEncoding(old)
                castLoad(old.itemId, pos, audio, subtitle ?: -1, old.mediaSourceId, forceTranscode || old.forcedTranscode)
            } finally { switching = false }
        }
    }

    /** Ander item (volgende aflevering, nieuw intent) op de Chromecast. Sporen volgens de gewone voorkeuren. */
    private fun castItem(id: UUID, startMs: Long = 0L, audio: Int? = null, subtitle: Int? = null, mediaSourceId: String? = null) {
        stopSession()
        resetItemState()
        castFallbackTried = false
        castModern = !castLegacyDevice(state.castDevice)
        switching = true
        lifecycleScope.launch {
            try {
                // Eerst de gewone aanvraag: die kiest taal/seriesporen (start nog niets op de server).
                val pref = runCatching {
                    playback.resolve(itemId = id, startMs = startMs, audioIndex = audio, subtitleIndex = subtitle,
                        mediaSourceId = mediaSourceId, quality = sessionQuality)
                }.onFailure { Log.w(TAG, "Spoorkeuze voor Chromecast mislukt", it) }.getOrNull()
                pref?.let { playback.stopEncoding(it) }
                castLoad(id, startMs, pref?.audioIndex ?: audio, pref?.let { it.subtitleIndex ?: -1 } ?: subtitle,
                    pref?.mediaSourceId ?: mediaSourceId)
            } finally { switching = false }
            startProgressReporting()
            plan?.let { loadMeta(id, it.mediaSourceId) }
        }
    }

    /** Na het casten: lokaal verder op de cast-positie, gepauzeerd (je loopt vaak net weg van de tv). */
    private suspend fun resumeLocally(old: PlaybackPlan, posMs: Long) {
        val next = runCatching {
            playback.resolve(itemId = old.itemId, startMs = posMs, audioIndex = currentAudio, subtitleIndex = currentSubtitle ?: -1,
                mediaSourceId = old.mediaSourceId, quality = sessionQuality, engine = effectiveEngine())
        }.getOrElse {
            Log.w(TAG, "Lokaal verder spelen na casten mislukt", it)
            Toast.makeText(this, tr("Verder spelen mislukt: ${it.message}", "Resuming failed: ${it.message}"), Toast.LENGTH_LONG).show()
            return
        }
        play(next, posMs)
        player?.playWhenReady = false
        state.osdVisible = true
        state.poke()
    }

    /** Volume van de Chromecast (via de OSD-veeg); null = niet aan het casten. */
    private fun castVolume(delta: Float?): Float? {
        val p = castPlayer ?: return null
        val max = p.deviceInfo.maxVolume.takeIf { it > 0 } ?: return null
        if (delta != null) {
            val v = ((p.deviceVolume.toFloat() / max) + delta).coerceIn(0f, 1f)
            runCatching { p.setDeviceVolume((v * max).roundToInt(), 0) }
            return v
        }
        return p.deviceVolume.toFloat() / max
    }

    private fun releaseCast() {
        val c = cast ?: return
        c.player.removeListener(castPlayerListener)
        // De speler sluiten stopt ook de tv (anders loopt de voortgang naar Jellyfin niet meer mee).
        c.release(endSession = casting)
        cast = null
        casting = false
    }

    // --- Levenscyclus --------------------------------------------------------------------

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onStop() {
        super.onStop()
        // Casten: de tv speelt door, ook als je de app verlaat of het scherm uitzet.
        if (isInPictureInPictureMode || isChangingConfigurations || casting) return
        val screenOff = !(getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
        val keepPlaying = screenOff || kotlinx.coroutines.runBlocking { prefs.current().backgroundAudio }
        if (!keepPlaying) { player?.pause(); return }
        // Op de achtergrond alleen geluid: video uit, dat scheelt accu (bij terugkomen weer aan)
        mpv?.setVideoEnabled(false)
        exo?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build() }
        backgrounded = true
    }

    override fun onStart() {
        super.onStart()
        if (backgrounded) {
            backgrounded = false
            mpv?.setVideoEnabled(true)
            exo?.let { it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false).build() }
        }
    }

    /**
     * TV: scherm naar een verversing die bij de film past (zie [FrameRateMatch]), vóór de speler start.
     * Bij een volgende aflevering/kwaliteitswissel opnieuw (zelfde fps = geen wissel).
     */
    private suspend fun matchFrameRate(p: PlaybackPlan) {
        if (!isTv || !FrameRateMatch.Prefs(this).current()) return
        val v = p.source.mediaStreams?.firstOrNull { it.type == org.jellyfin.sdk.model.api.MediaStreamType.VIDEO } ?: return
        val fps = v.realFrameRate ?: v.averageFrameRate ?: return
        runCatching { FrameRateMatch.apply(window, fps) }
            .onSuccess { m -> if (m != null) Log.i(TAG, "Beeldfrequentie: $fps fps → ${m.refresh} Hz (${m.width}×${m.height})") }
            .onFailure { Log.w(TAG, "Beeldfrequentie wisselen mislukt", it) }
    }

    /** Kijktijd van deze sessie (lokaal afspelen); zie onIsPlayingChanged. */
    private var watchedMs = 0L
    private var playingSince = 0L

    override fun onDestroy() {
        if (playingSince != 0L) watchedMs += android.os.SystemClock.elapsedRealtime() - playingSince
        runCatching { nl.haidonovan.haimedia.channel.ReviewPrompt.notePlay(this, watchedMs) }
        runCatching { FrameRateMatch.reset(window) }
        runCatching { unregisterReceiver(pipReceiver) }
        tickerJob?.cancel()
        stopSession()
        session?.let { PlaybackService.detach(it) }
        session?.release()
        session = null
        releaseCast()
        releasePlayer()
        super.onDestroy()
    }

    private fun toast(msg: String) { state.toast = msg }

    // --- Offline: downloads afspelen ---------------------------------------------------------

    /** Start de download van [id] als die er is. Meta uit het bewaarde item (online daarna aangevuld door de server). */
    private suspend fun startLocal(id: UUID, startMs: Long, intent: Intent): Boolean {
        val downloads = nl.haidonovan.haimedia.download.Downloads
        val entry = downloads.completed(id.toString()) ?: return false
        val item = downloads.item(entry) ?: return false
        offline = entry
        val p = localPlan(entry, item, intent.extraInt(EXTRA_AUDIO_INDEX), intent.extraInt(EXTRA_SUBTITLE_INDEX), sessionEngine)
        val siblings = downloads.store.all()
            .filter { it.status == nl.haidonovan.haimedia.download.DownloadStatus.DONE && it.itemId != entry.itemId }
            .mapNotNull { e -> downloads.item(e)?.let { e to it } }
        val meta = nl.haidonovan.haimedia.download.OfflinePlayback.meta(entry, item, siblings)
        state.meta = meta
        state.title = meta.title
        Log.i(TAG, "Download afspelen: ${entry.itemId} (${entry.quality.key}, ${p.engine})")
        // play() wacht aan het eind op het start-rapport; offline mag dat niet ophouden
        lifecycleScope.launch { play(p, startMs); state.qualityChoices = emptyList() }
        state.qualityChoices = emptyList()
        applySync(prefs.sync(meta.syncKey))
        startProgressReporting()
        if (!nl.haidonovan.haimedia.download.Connectivity.offline.value) loadMeta(id, p.mediaSourceId)
        return true
    }

    private suspend fun localPlan(
        entry: nl.haidonovan.haimedia.download.DownloadEntry, item: org.jellyfin.sdk.model.api.BaseItemDto,
        audio: Int?, subtitle: Int?, choice: EngineChoice?,
    ): PlaybackPlan {
        val settings = prefs.current()
        val base = SubtitleRules.languagePrefs(LanguagePrefs(preferOriginalLanguage = settings.preferOriginalLanguage), subtitlePrefs.current())
        val langs = item.seriesId?.let { prefs.seriesTracks(it.toString()) }?.applyTo(base) ?: base
        val engine = if ((choice ?: settings.engine) == EngineChoice.MPV) PlayerEngine.MPV else PlayerEngine.MEDIA3
        return nl.haidonovan.haimedia.download.OfflinePlayback.plan(
            entry, item, nl.haidonovan.haimedia.download.Downloads.itemDir(entry.itemId), audio, subtitle, langs,
            DeviceCapabilityProbe.probe(this, settings.passthrough), settings, engine,
        )
    }

    /** Engine of spoor gewisseld bij een download: zelfde bestand opnieuw, op dezelfde positie. */
    private fun restartLocal() {
        val e = offline ?: return
        val item = nl.haidonovan.haimedia.download.Downloads.item(e) ?: return
        val pos = player?.currentPosition ?: 0L
        lifecycleScope.launch {
            play(localPlan(e, item, currentAudio, currentSubtitle ?: -1, effectiveEngine()), pos)
            state.qualityChoices = emptyList()
        }
    }

    /** Media3 kan de download niet aan: mpv op hetzelfde bestand (er is geen server om om te zetten). */
    private fun onLocalError(error: PlaybackException) {
        val p = plan ?: return
        if (p.engine == PlayerEngine.MEDIA3 && !mpvTried) {
            mpvTried = true
            media3Failed = true
            val pos = player?.currentPosition ?: 0L
            Log.w(TAG, "Media3 faalde op download (${error.errorCodeName}), probeer mpv", error)
            state.toast = tr("Overgeschakeld naar mpv", "Switched to mpv")
            lifecycleScope.launch { play(p.copy(engine = PlayerEngine.MPV), pos) }
            return
        }
        Toast.makeText(this, tr("Afspelen mislukt: ${error.errorCodeName}", "Playback failed: ${error.errorCodeName}"), Toast.LENGTH_LONG).show()
    }

    /** Positie lokaal bewaren; kwam het stop-rapport niet aan (offline), dan in de wachtrij voor later. */
    private fun recordLocalProgress(e: nl.haidonovan.haimedia.download.DownloadEntry, p: PlaybackPlan, pos: Long, reported: Boolean) {
        val duration = state.durationMs.takeIf { it > 0 } ?: state.meta?.runtimeMs
        runCatching { nl.haidonovan.haimedia.download.Downloads.saveLocalProgress(e.itemId, pos, duration) }
        if (!reported) runBlocking { runCatching { nl.haidonovan.haimedia.download.Downloads.sync.record(p.itemId, pos, duration) } }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
