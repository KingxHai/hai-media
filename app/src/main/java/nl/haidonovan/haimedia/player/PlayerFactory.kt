package nl.haidonovan.haimedia.player

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.SubtitleView
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.AssHandlerConfig
import io.github.peerless2012.ass.media.kt.withAssMkvSupport
import io.github.peerless2012.ass.media.kt.withAssSupport
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType

/**
 * Engine 1: Media3/ExoPlayer.
 * - Video via hardware (MediaCodec), met software-terugval als een decoder faalt.
 * - Audio: eerst het apparaat (passthrough/hardware), dan de FFmpeg-decoder van Jellyfin
 *   (DTS, TrueHD, E-AC3, …) als het apparaat het formaat niet kent.
 * - ASS/SSA met volledige opmaak via libass (`io.github.peerless2012:ass-media`), als overlay in de
 *   SubtitleView (werkt ook met HDR/DV, rendert niet op de UI-thread).
 * - Dolby Vision profiel 7 → 8.1 tijdens het demuxen als het apparaat alleen P8 kan ([DolbyVisionP7]).
 * Engine 2 (libmpv) voor de lange staart: [nl.haidonovan.haimedia.player.mpv.MpvPlayer], keuze in [EngineChooser].
 */
@OptIn(UnstableApi::class)
object PlayerFactory {

    class Engine(val player: ExoPlayer, val trackSelector: DefaultTrackSelector, val ass: AssHandler?, val sync: SyncState)

    /** Live sync-verschuivingen (gelezen op de afspeelthread). */
    class SyncState {
        /** > 0 = geluid later dan beeld. */
        @Volatile var audioDelayUs: Long = 0
        /** > 0 = ondertitels later. */
        @Volatile var subtitleOffsetUs: Long = 0
        /** Lettergrootte-factor voor libass (ASS houdt verder zijn eigen opmaak). */
        @Volatile var assFontScale: Float = 1f
    }

    /** Past de ASS-lettergrootte direct toe (als er al een libass-renderer is) en onthoudt hem voor later. */
    fun setAssFontScale(engine: Engine, scale: Float) {
        engine.sync.assFontScale = scale
        engine.ass?.let { a -> runCatching { a.render?.setFontScale(scale) }.onFailure { Log.w("HaiMedia", "ASS-schaal mislukt", it) } }
    }

    /** Audio-vertraging: de audioklok stuurt het beeld; een verschoven klok schuift beeld t.o.v. geluid. */
    private class DelayedAudioSink(sink: AudioSink, private val sync: SyncState) : ForwardingAudioSink(sink) {
        override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
            val p = super.getCurrentPositionUs(sourceEnded)
            return if (p == AudioSink.CURRENT_POSITION_NOT_SET) p else p + sync.audioDelayUs
        }
    }

    /** Ondertitel-verschuiving: de tekstrenderer krijgt een verschoven positie. */
    private class OffsetTextRenderer(r: Renderer, private val sync: SyncState) : ForwardingRenderer(r) {
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) =
            super.render(positionUs - sync.subtitleOffsetUs, elapsedRealtimeUs)
    }

    /**
     * Groot: tijddoel [BufferTarget.seconds] met een hard byteplafond (tijd gaat NIET voor grootte), zodat een
     * hoge bitrate nooit meer heap kost dan het budget. Start na [BufferTarget.startMs].
     */
    private fun loadControl(b: BufferTarget): DefaultLoadControl {
        val ms = b.seconds * 1000
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(ms, ms, b.startMs, b.rebufferMs)
            .setTargetBufferBytes(b.bytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
    }

    /** Bufferdoel voor Media3 met de echte heap-grootte van dit apparaat. */
    fun media3Buffer(large: Boolean, bitrate: Int?): BufferTarget =
        BufferPolicy.media3(large, bitrate, Runtime.getRuntime().maxMemory())

    /** Bufferdoel voor mpv met het vrije RAM van dit apparaat (mpv buffert in native geheugen). */
    fun mpvBuffer(context: Context, large: Boolean, bitrate: Int?): BufferTarget {
        val avail = runCatching {
            val am = context.getSystemService(android.app.ActivityManager::class.java)
            android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }.availMem
        }.getOrDefault(0L)
        return BufferPolicy.mpv(large, bitrate, avail)
    }

    fun isLowRamDevice(context: Context): Boolean = runCatching {
        context.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice
    }.getOrDefault(false)

    fun create(
        context: Context,
        headers: Map<String, String>,
        passthrough: Boolean = true,
        subtitleView: SubtitleView? = null,
        preferredLanguages: List<String> = listOf("nl", "en"),
        /** Bufferdoel ([BufferPolicy]); null of Normaal = Media3-standaard. */
        buffer: BufferTarget? = null,
    ): Engine {
        val sync = SyncState()
        val renderers: DefaultRenderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? {
                val sink = if (passthrough) super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
                else {
                    // Passthrough uit: doe alsof de uitgang alleen PCM kent, dan decodeert Media3/FFmpeg alles zelf.
                    @Suppress("DEPRECATION")
                    DefaultAudioSink.Builder(context)
                        .setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .build()
                }
                return sink?.let { DelayedAudioSink(it, sync) }
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        val extractors = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS)
            // Fragmented MP4 zonder sidx (o.a. omgezette downloads van Jellyfin): spoelen via de mfra-index aan het eind
            .setFragmentedMp4ExtractorFlags(androidx.media3.extractor.mp4.FragmentedMp4Extractor.FLAG_READ_MFRA_FOR_SEEK_MAP)

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("HaiMedia")
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
        val dataSource = DefaultDataSource.Factory(context, http)

        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(
                buildUponParameters()
                    .setPreferredAudioLanguages(*preferredLanguages.toTypedArray())
                    .setPreferredTextLanguages(*preferredLanguages.toTypedArray())
                    .setTunnelingEnabled(false)
            )
        }

        // libass: een handler die de MKV-extractor, de losse ondertitel-parser en de renderers koppelt.
        val ass = runCatching { AssHandler(AssRenderType.OVERLAY_OPEN_GL, AssHandlerConfig()) }
            .onFailure { Log.w("HaiMedia", "libass niet beschikbaar; ASS valt terug op Media3", it) }
            .getOrNull()

        // Dolby Vision 7 → 8.1 (alleen met een P8-decoder en de instelling aan; anders ongemoeid).
        val dvConvert = runCatching { DolbyVisionP7.active(DeviceCapabilityProbe.dvDecoderProfiles()) }.getOrDefault(false)
        fun withDv(f: ExtractorsFactory): ExtractorsFactory = if (dvConvert) DolbyVisionP7.extractorsFactory(f) else f

        val mediaSourceFactory = if (ass != null) {
            val parser = AssSubtitleParserFactory(ass)
            DefaultMediaSourceFactory(dataSource, withDv(extractors.withAssMkvSupport(parser, ass)))
                .setSubtitleParserFactory(parser)
        } else DefaultMediaSourceFactory(dataSource, withDv(extractors))

        val base: RenderersFactory = if (ass != null) renderers.withAssSupport(ass) else renderers
        // Alleen Media3's eigen TextRenderer verschuiven (libass-overlay rendert zelf en blijft ongemoeid).
        val withOffset = RenderersFactory { h, v, a, t, m ->
            base.createRenderers(h, v, a, t, m).map { if (it is TextRenderer) OffsetTextRenderer(it, sync) else it }.toTypedArray()
        }
        val player = ExoPlayer.Builder(context, withOffset)
            .apply { if (buffer?.large == true) setLoadControl(loadControl(buffer)) }
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()

        if (ass != null) {
            subtitleView?.withAssSupport(ass)
            ass.init(player)
            // De renderer ontstaat pas bij het eerste ASS-spoor: schaal dan meteen zetten (bestaande callback behouden).
            val previous = ass.renderCallback
            ass.renderCallback = { r ->
                previous?.invoke(r)
                runCatching { r?.setFontScale(sync.assFontScale) }
            }
        }
        return Engine(player, trackSelector, ass, sync)
    }
}
