package nl.haidonovan.haimedia.player.mpv

import nl.haidonovan.haimedia.i18n.tr

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dev.jdtech.mpv.MPVLib
import dev.jdtech.mpv.MPVLib.MpvEvent
import dev.jdtech.mpv.MPVLib.MpvFormat
import java.io.File
import java.util.concurrent.Executors

/**
 * Engine 2: libmpv (`dev.jdtech.mpv:libmpv`, GPL-3.0+) achter de gewone Media3-[Player]-interface, zodat
 * MediaSession/melding, PiP, de OSD en [androidx.media3.ui.PlayerView] (oppervlak, beeldverhouding, Vullen)
 * niets van het verschil merken.
 *
 * - Beeld: `vo=gpu` op de SurfaceView van PlayerView ([handleSetVideoOutput]); `hwdec=mediacodec-copy`
 *   met automatische software-terugval (mpv/FFmpeg) als MediaCodec de codec of het profiel niet kan.
 * - mpv tekent alle ondertitels zelf (ASS met volledige opmaak, PGS, …) in het beeld.
 * - Audiofocus en "koptelefoon eruit" doet deze klasse zelf (ExoPlayer deed dat voor Media3).
 *
 * Eén afspeelitem tegelijk (zoals de speler het gebruikt). Alle mpv-callbacks komen op mpv's eigen thread
 * en worden naar de hoofdthread doorgezet.
 */
@OptIn(UnstableApi::class)
class MpvPlayer(
    context: Context,
    headers: Map<String, String>,
    /** false = altijd software-decoderen. */
    hardwareDecoding: Boolean = true,
) : SimpleBasePlayer(Looper.getMainLooper()), MPVLib.EventObserver, MPVLib.LogObserver {

    /** Een spoor zoals mpv het ziet (`track-list`). */
    data class MpvTrack(
        val id: Int,
        val type: String,
        val ffIndex: Int?,
        val external: Boolean,
        val title: String?,
        val lang: String?,
        val codec: String?,
        val selected: Boolean,
    )

    /** Live info voor Afspeelinfo en het signaalpad. */
    data class Stats(
        val hwdec: String? = null,
        val videoCodec: String? = null,
        val audioCodec: String? = null,
        val audioChannels: Int? = null,
        val width: Int = 0,
        val height: Int = 0,
        val fps: Double? = null,
        val pixelFormat: String? = null,
        val droppedFrames: Long = 0,
        val cacheSeconds: Double = 0.0,
    ) {
        /** mpv decodeert in hardware (MediaCodec) of in software (FFmpeg). null = nog onbekend. */
        val hardware: Boolean? get() = hwdec?.let { it.isNotBlank() && it != "no" }
    }

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "mpv-io") }
    private val mpv: MPVLib = MPVLib.create(app) ?: error(tr("libmpv kon niet starten", "libmpv couldn't start"))
    @Volatile private var alive = true

    // --- Toestand (alleen op de hoofdthread) ---
    private var item: MediaItem? = null
    private var startMs: Long = 0
    private var prepared = false
    private var loading = false
    private var playWhenReady = false
    private var paused = true
    private var bufferingCache = false
    private var seeking = false
    private var eof = false
    private var timePosMs = 0L
    private var seekTargetMs: Long? = null
    private var durationMs: Long = C.TIME_UNSET
    private var cacheEndMs = 0L
    private var speed = 1f
    private var videoSize = VideoSize.UNKNOWN
    private var error: PlaybackException? = null
    private var firstFrame = false
    private var hasVideo = false
    var stats = Stats(); private set
    var tracks: List<MpvTrack> = emptyList(); private set

    /** Bestand geladen en sporen bekend (hoofdthread): hier sporen/losse ondertitels zetten. */
    var onFileLoaded: (() -> Unit)? = null

    private var surfaceView: SurfaceView? = null

    init {
        mpv.addObserver(this)
        mpv.addLogObserver(this)
        val fontsDir = prepareFonts()
        fun opt(k: String, v: String) { if (mpv.setOptionString(k, v) < 0) Log.w(TAG, "mpv-optie $k=$v geweigerd") }
        opt("config", "no")
        opt("vo", "null")                  // pas "gpu" zodra er een oppervlak is
        opt("gpu-context", "android")
        opt("opengl-es", "yes")
        opt("hwdec", if (hardwareDecoding) "mediacodec-copy" else "no")
        opt("hwdec-codecs", "all")
        opt("ao", "audiotrack,opensles")
        opt("idle", "yes")
        opt("keep-open", "yes")            // aan het eind blijven staan (STATE_ENDED, terugspoelen kan)
        opt("force-window", "no")
        opt("input-default-bindings", "no")
        opt("input-vo-keyboard", "no")
        opt("osd-level", "0")
        opt("save-position-on-quit", "no")
        opt("cache", "yes")
        opt("demuxer-max-bytes", "${64 * 1024 * 1024}")
        opt("demuxer-max-back-bytes", "${32 * 1024 * 1024}")
        opt("network-timeout", "30")
        opt("user-agent", "HaiMedia")
        opt("ytdl", "no")
        // TLS blijft gecontroleerd: mpv (curl) krijgt de CA-certificaten van Android als bundel.
        prepareCaBundle()?.let { opt("tls-ca-file", it.absolutePath); opt("tls-verify", "yes") }
        opt("vd-lavc-threads", "0")
        opt("sub-scale-with-window", "yes")
        opt("sub-use-margins", "no")
        opt("sub-ass-override", "scale")   // ASS houdt zijn opmaak; alleen de grootte schaalt mee
        opt("embeddedfonts", "yes")
        if (fontsDir != null) {
            opt("sub-fonts-dir", fontsDir.absolutePath)
            opt("sub-font", "Atkinson Hyperlegible Next")
            opt("osd-fonts-dir", fontsDir.absolutePath)
        }
        mpv.init()
        // Kopregels één voor één toevoegen (waarden mogen komma's bevatten).
        headers.forEach { (k, v) -> mpv.command(arrayOf("change-list", "http-header-fields", "append", "$k: $v")) }
        mpv.requestLogMessages("warn")
        observe("time-pos", MpvFormat.MPV_FORMAT_DOUBLE)
        observe("duration", MpvFormat.MPV_FORMAT_DOUBLE)
        observe("pause", MpvFormat.MPV_FORMAT_FLAG)
        observe("paused-for-cache", MpvFormat.MPV_FORMAT_FLAG)
        observe("seeking", MpvFormat.MPV_FORMAT_FLAG)
        observe("eof-reached", MpvFormat.MPV_FORMAT_FLAG)
        observe("demuxer-cache-time", MpvFormat.MPV_FORMAT_DOUBLE)
        observe("speed", MpvFormat.MPV_FORMAT_DOUBLE)
        observe("dwidth", MpvFormat.MPV_FORMAT_INT64)
        observe("dheight", MpvFormat.MPV_FORMAT_INT64)
        observe("hwdec-current", MpvFormat.MPV_FORMAT_STRING)
        observe("video-format", MpvFormat.MPV_FORMAT_STRING)
        observe("audio-codec-name", MpvFormat.MPV_FORMAT_STRING)
        observe("audio-params/channel-count", MpvFormat.MPV_FORMAT_INT64)
        observe("container-fps", MpvFormat.MPV_FORMAT_DOUBLE)
        observe("video-params/pixelformat", MpvFormat.MPV_FORMAT_STRING)
        observe("frame-drop-count", MpvFormat.MPV_FORMAT_INT64)
        observe("vid", MpvFormat.MPV_FORMAT_STRING)
    }

    private fun observe(name: String, format: Int) = mpv.observeProperty(name, format)

    /** Schrijft de vertrouwde CA's van Android (systeem + door de gebruiker toegevoegd) als PEM-bundel. */
    private fun prepareCaBundle(): File? = runCatching {
        val f = File(app.filesDir, "mpv/cacert.pem").apply { parentFile?.mkdirs() }
        // Eens per dag vernieuwen (systeemupdates kunnen CA's toevoegen of intrekken).
        if (f.exists() && f.length() > 0 && System.currentTimeMillis() - f.lastModified() < 24 * 3600_000L) return@runCatching f
        val ks = java.security.KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val enc = java.util.Base64.getMimeEncoder(64, "\n".toByteArray())
        val tmp = File(f.parentFile, "cacert.pem.tmp")
        tmp.bufferedWriter().use { w ->
            for (alias in ks.aliases()) {
                val c = ks.getCertificate(alias) ?: continue
                w.write("-----BEGIN CERTIFICATE-----\n"); w.write(enc.encodeToString(c.encoded)); w.write("\n-----END CERTIFICATE-----\n")
            }
        }
        tmp.renameTo(f)
        f
    }.onFailure { Log.w(TAG, "CA-bundel voor mpv niet gemaakt", it) }.getOrNull()

    /** Kopieert het app-lettertype naar een map voor libass (Android heeft geen fontconfig). */
    private fun prepareFonts(): File? = runCatching {
        val dir = File(app.filesDir, "mpv/fonts").apply { mkdirs() }
        val f = File(dir, "atkinson_next.ttf")
        if (!f.exists() || f.length() == 0L) {
            val id = app.resources.getIdentifier("atkinson_next", "font", app.packageName)
            app.resources.openRawResource(id).use { input -> f.outputStream().use { input.copyTo(it) } }
        }
        dir
    }.onFailure { Log.w(TAG, "Lettertype voor mpv-ondertitels niet klaargezet", it) }.getOrNull()

    // --- Publieke extra's voor de speler -----------------------------------------------

    fun selectAudio(id: Int) { setProp("aid", id.toString()); refreshTracks() }
    fun selectSubtitle(id: Int?) { setProp("sid", id?.toString() ?: "no"); refreshTracks() }
    fun setAudioDelayMs(ms: Int) = runIfAlive { mpv.setPropertyDouble("audio-delay", ms / 1000.0) }
    fun setSubtitleDelayMs(ms: Int) = runIfAlive { mpv.setPropertyDouble("sub-delay", ms / 1000.0) }
    /** Video uit op de achtergrond (scheelt accu), aan bij terugkomen. */
    /**
     * Buffer (zie [nl.haidonovan.haimedia.player.BufferPolicy]): Normaal = 64/32 MB zoals altijd; Groot =
     * `demuxer-max-bytes` uit het RAM-budget, `cache-secs`/`demuxer-readahead-secs` = het tijddoel. Werkt live
     * (ook als mpv al speelt en hergebruikt wordt); vóór [handlePrepare] aanroepen voor een nieuw bestand.
     */
    fun setBuffer(t: nl.haidonovan.haimedia.player.BufferTarget) = runIfAlive {
        mpv.setPropertyString("demuxer-max-bytes", t.bytes.toString())
        mpv.setPropertyString("demuxer-max-back-bytes", t.backBytes.toString())
        if (t.large) {
            mpv.setPropertyString("cache-secs", t.seconds.toString())
            mpv.setPropertyString("demuxer-readahead-secs", t.seconds.toString())
        } else {
            mpv.setPropertyString("cache-secs", "3600000")    // mpv-standaard (1000 uur; de bytes begrenzen)
            mpv.setPropertyString("demuxer-readahead-secs", "1")
        }
    }

    fun setVideoEnabled(enabled: Boolean) = setProp("vid", if (enabled) "auto" else "no")

    /** Verticale plek van de ondertitels: 100 = onderaan (standaard), lager = hoger in beeld. */
    fun setSubtitlePosition(pos: Int) = runIfAlive { mpv.setPropertyInt("sub-pos", pos.coerceIn(0, 150)) }

    /** Grootte en kleuren voor tekst-ondertitels (ASS houdt zijn eigen stijl, alleen de grootte schaalt). */
    fun setSubtitleStyle(scale: Float, color: Int?, background: Int?, outline: Boolean, shadow: Boolean) = runIfAlive {
        mpv.setPropertyDouble("sub-scale", scale.toDouble())
        if (color != null) mpv.setPropertyString("sub-color", argb(color))
        if (background != null && (background ushr 24) != 0) {
            mpv.setPropertyString("sub-border-style", "background-box")
            mpv.setPropertyString("sub-back-color", argb(background))
        } else {
            mpv.setPropertyString("sub-border-style", "outline-and-shadow")
            mpv.setPropertyDouble("sub-border-size", if (outline) 3.0 else 0.0)
            mpv.setPropertyDouble("sub-shadow-offset", if (shadow) 2.0 else 0.0)
        }
    }

    /** Los ondertitelbestand toevoegen (niet selecteren). Op een achtergrondthread: mpv laadt het meteen. */
    fun addExternalSubtitle(url: String, title: String, lang: String?, then: () -> Unit) {
        io.execute {
            if (alive) runCatching { mpv.command(arrayOf("sub-add", url, "auto", title, lang ?: "")) }
                .onFailure { Log.w(TAG, "sub-add mislukt", it) }
            main.post { if (alive) { refreshTracks(); then() } }
        }
    }

    fun refreshTracks() {
        if (!alive) return
        val n = mpv.getPropertyInt("track-list/count") ?: 0
        tracks = (0 until n).mapNotNull { i ->
            val p = "track-list/$i"
            val id = mpv.getPropertyInt("$p/id") ?: return@mapNotNull null
            MpvTrack(
                id = id,
                type = mpv.getPropertyString("$p/type") ?: "",
                ffIndex = mpv.getPropertyInt("$p/ff-index"),
                external = mpv.getPropertyBoolean("$p/external") ?: false,
                title = mpv.getPropertyString("$p/title"),
                lang = mpv.getPropertyString("$p/lang"),
                codec = mpv.getPropertyString("$p/codec"),
                selected = mpv.getPropertyBoolean("$p/selected") ?: false,
            )
        }
        hasVideo = tracks.any { it.type == "video" }
    }

    private fun setProp(name: String, value: String) = runIfAlive { mpv.setPropertyString(name, value) }
    private inline fun runIfAlive(block: () -> Unit) { if (alive) runCatching(block).onFailure { Log.w(TAG, "mpv-aanroep mislukt", it) } }
    private fun argb(c: Int) = "#%08X".format(c)

    // --- SimpleBasePlayer ----------------------------------------------------------------

    override fun getState(): State {
        val cmds = Player.Commands.Builder().addAll(
            Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_RELEASE,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD, Player.COMMAND_SET_SPEED_AND_PITCH,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE, Player.COMMAND_GET_METADATA,
            Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS, Player.COMMAND_SET_VIDEO_SURFACE,
            Player.COMMAND_GET_TRACKS,
        ).build()
        val b = State.Builder()
            .setAvailableCommands(cmds)
            .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackParameters(PlaybackParameters(speed))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .setVideoSize(videoSize)
            .setPlayerError(error)
            .setIsLoading(loading || bufferingCache)
            .setNewlyRenderedFirstFrame(firstFrame)
        val it = item
        if (it == null) {
            b.setPlaybackState(Player.STATE_IDLE)
        } else {
            b.setPlaylist(listOf(
                MediaItemData.Builder(UID)
                    .setMediaItem(it)
                    .setDurationUs(if (durationMs == C.TIME_UNSET) C.TIME_UNSET else durationMs * 1000)
                    .setIsSeekable(true)
                    .setTracks(currentTracks())
                    .build()
            ))
            b.setCurrentMediaItemIndex(0)
            b.setContentPositionMs { positionMs() }
            b.setContentBufferedPositionMs { maxOf(cacheEndMs, positionMs()) }
            b.setTotalBufferedDurationMs { (cacheEndMs - positionMs()).coerceAtLeast(0) }
            b.setPlaybackState(when {
                !prepared || error != null -> Player.STATE_IDLE
                eof -> Player.STATE_ENDED
                loading || seeking || bufferingCache -> Player.STATE_BUFFERING
                else -> Player.STATE_READY
            })
        }
        return b.build()
    }

    private fun positionMs(): Long = seekTargetMs ?: timePosMs

    private fun currentTracks(): Tracks {
        if (!hasVideo) return Tracks.EMPTY
        val f = Format.Builder().setSampleMimeType("video/x-unknown").setWidth(videoSize.width).setHeight(videoSize.height).build()
        return Tracks(listOf(Tracks.Group(TrackGroup("mpv-video", f), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true))))
    }

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        item = mediaItems.firstOrNull()
        startMs = if (startPositionMs == C.TIME_UNSET) 0 else startPositionMs
        timePosMs = startMs
        durationMs = C.TIME_UNSET
        eof = false
        error = null
        firstFrame = false
        if (prepared) load()
        return Futures.immediateVoidFuture()
    }

    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        // Alleen metadata bijwerken (melding/vergrendelscherm); dezelfde URI hoeft niet opnieuw te laden.
        val new = mediaItems.firstOrNull() ?: return Futures.immediateVoidFuture()
        val sameUri = new.localConfiguration?.uri == item?.localConfiguration?.uri
        item = new
        if (!sameUri && prepared) { startMs = 0; load() }
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        prepared = true
        error = null
        if (item != null) load()
        return Futures.immediateVoidFuture()
    }

    private fun load() {
        val uri = item?.localConfiguration?.uri?.toString() ?: return
        loading = true
        eof = false
        runIfAlive {
            mpv.setPropertyString("start", "%.3f".format(java.util.Locale.ROOT, startMs / 1000.0))
            mpv.setPropertyBoolean("pause", !playWhenReady)
            mpv.command(arrayOf("loadfile", uri, "replace"))
        }
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        this.playWhenReady = playWhenReady
        if (playWhenReady) requestFocus()
        runIfAlive { mpv.setPropertyBoolean("pause", !playWhenReady) }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val target = if (positionMs == C.TIME_UNSET) 0 else positionMs.coerceAtLeast(0)
        seekTargetMs = target
        timePosMs = target
        eof = false
        runIfAlive { mpv.command(arrayOf("seek", "%.3f".format(java.util.Locale.ROOT, target / 1000.0), "absolute")) }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
        speed = playbackParameters.speed
        runIfAlive { mpv.setPropertyDouble("speed", speed.toDouble()) }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        prepared = false
        runIfAlive { mpv.command(arrayOf("stop")) }
        abandonFocus()
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        if (!alive) return Futures.immediateVoidFuture()
        abandonFocus()
        if (noisyRegistered) runCatching { app.unregisterReceiver(noisyReceiver) }
        surfaceView?.holder?.removeCallback(surfaceCallback)
        surfaceView = null
        alive = false
        val lib = mpv
        lib.removeObserver(this)
        lib.removeLogObserver(this)
        // destroy kan even duren (threads sluiten); niet op de hoofdthread wachten.
        io.execute { runCatching { lib.detachSurface(); lib.destroy() }.onFailure { Log.w(TAG, "mpv afsluiten mislukt", it) } }
        io.shutdown()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetVideoOutput(videoOutput: Any): ListenableFuture<*> {
        val sv = videoOutput as? SurfaceView ?: return Futures.immediateVoidFuture()
        if (sv === surfaceView) return Futures.immediateVoidFuture()
        surfaceView?.holder?.removeCallback(surfaceCallback)
        surfaceView = sv
        sv.holder.addCallback(surfaceCallback)
        if (sv.holder.surface?.isValid == true) attach(sv.holder)
        return Futures.immediateVoidFuture()
    }

    override fun handleClearVideoOutput(videoOutput: Any?): ListenableFuture<*> {
        val sv = surfaceView
        if (sv != null && (videoOutput == null || videoOutput === sv)) {
            sv.holder.removeCallback(surfaceCallback)
            detach()
            surfaceView = null
        }
        return Futures.immediateVoidFuture()
    }

    private fun attach(holder: SurfaceHolder) = runIfAlive {
        mpv.attachSurface(holder.surface)
        mpv.setOptionString("force-window", "yes")
        mpv.setPropertyString("vo", "gpu")
        val f = holder.surfaceFrame
        if (f.width() > 0) mpv.setPropertyString("android-surface-size", "${f.width()}x${f.height()}")
    }

    private fun detach() = runIfAlive {
        mpv.setPropertyString("vo", "null")
        mpv.setOptionString("force-window", "no")
        mpv.detachSurface()
    }

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) = attach(holder)
        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
            runIfAlive { mpv.setPropertyString("android-surface-size", "${width}x$height") }
        override fun surfaceDestroyed(holder: SurfaceHolder) = detach()
    }

    // --- mpv-events (mpv-thread → hoofdthread) -----------------------------------------

    override fun eventProperty(property: String) {
        main.post {
            if (!alive) return@post
            when (property) {
                "time-pos" -> {}
                "duration" -> durationMs = C.TIME_UNSET
                "hwdec-current" -> stats = stats.copy(hwdec = null)
            }
        }
    }

    override fun eventProperty(property: String, value: Long) {
        main.post {
            if (!alive) return@post
            when (property) {
                "dwidth", "dheight" -> {
                    val w = if (property == "dwidth") value.toInt() else videoSize.width
                    val h = if (property == "dheight") value.toInt() else videoSize.height
                    if (w > 0 && h > 0) { videoSize = VideoSize(w, h); stats = stats.copy(width = w, height = h); invalidateState() }
                }
                "audio-params/channel-count" -> stats = stats.copy(audioChannels = value.toInt())
                "frame-drop-count" -> stats = stats.copy(droppedFrames = value)
            }
        }
    }

    override fun eventProperty(property: String, value: Double) {
        main.post {
            if (!alive) return@post
            when (property) {
                "time-pos" -> {
                    timePosMs = (value * 1000).toLong().coerceAtLeast(0)
                    if (!seeking) seekTargetMs = null
                }
                "duration" -> { durationMs = (value * 1000).toLong(); invalidateState() }
                "demuxer-cache-time" -> { cacheEndMs = (value * 1000).toLong(); stats = stats.copy(cacheSeconds = (value - timePosMs / 1000.0).coerceAtLeast(0.0)) }
                "speed" -> speed = value.toFloat()
                "container-fps" -> stats = stats.copy(fps = value)
            }
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        main.post {
            if (!alive) return@post
            when (property) {
                "pause" -> paused = value
                "paused-for-cache" -> { bufferingCache = value; invalidateState() }
                "seeking" -> { seeking = value; invalidateState() }
                "eof-reached" -> { eof = value; invalidateState() }
            }
        }
    }

    override fun eventProperty(property: String, value: String) {
        main.post {
            if (!alive) return@post
            when (property) {
                "hwdec-current" -> stats = stats.copy(hwdec = value)
                "video-format" -> stats = stats.copy(videoCodec = value)
                "audio-codec-name" -> stats = stats.copy(audioCodec = value)
                "video-params/pixelformat" -> stats = stats.copy(pixelFormat = value)
            }
        }
    }

    override fun event(eventId: Int) {
        main.post {
            if (!alive) return@post
            when (eventId) {
                MpvEvent.MPV_EVENT_START_FILE -> { loading = true; invalidateState() }
                MpvEvent.MPV_EVENT_FILE_LOADED -> {
                    loading = false
                    refreshTracks()
                    onFileLoaded?.invoke()
                    invalidateState()
                }
                MpvEvent.MPV_EVENT_PLAYBACK_RESTART -> {
                    loading = false
                    seekTargetMs = null
                    if (!firstFrame && hasVideo) { firstFrame = true; invalidateState(); firstFrame = false }
                    invalidateState()
                }
            }
        }
    }

    override fun eventEndFile(reason: Int, error: Int) {
        main.post {
            if (!alive) return@post
            when (reason) {
                MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_ERROR -> {
                    loading = false
                    this.error = PlaybackException(
                        tr("mpv kon dit niet openen (fout $error)", "mpv couldn't open this (error $error)"), null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                    )
                    invalidateState()
                }
                MPVLib.MpvEndFileReason.MPV_END_FILE_REASON_EOF -> { eof = true; invalidateState() }
            }
        }
    }

    override fun logMessage(prefix: String, level: Int, text: String) {
        Log.w(TAG, "[$prefix] ${text.trimEnd()}")
    }

    // --- Audiofocus en koptelefoon -------------------------------------------------------

    private val audioManager = app.getSystemService(AudioManager::class.java)
    private var focusRequest: AudioFocusRequest? = null
    private var noisyRegistered = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        main.post {
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (playWhenReady) pauseFromSystem()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> runIfAlive { mpv.setPropertyDouble("volume", 30.0) }
                AudioManager.AUDIOFOCUS_GAIN -> runIfAlive { mpv.setPropertyDouble("volume", 100.0) }
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && playWhenReady) pauseFromSystem()
        }
    }

    private fun pauseFromSystem() {
        playWhenReady = false
        runIfAlive { mpv.setPropertyBoolean("pause", true) }
        invalidateState()
    }

    private fun requestFocus() {
        if (focusRequest == null) {
            focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(PlatformAudioAttributes.Builder()
                    .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                    .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setOnAudioFocusChangeListener(focusListener, main)
                .build()
        }
        runCatching { audioManager?.requestAudioFocus(focusRequest!!) }
        if (!noisyRegistered) {
            noisyRegistered = true
            ContextCompat.registerReceiver(app, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    private fun abandonFocus() {
        focusRequest?.let { r -> runCatching { audioManager?.abandonAudioFocusRequest(r) } }
    }

    companion object {
        private const val TAG = "HaiMedia/mpv"
        private const val UID = "mpv-item"
    }
}
