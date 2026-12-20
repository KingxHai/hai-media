package nl.haidonovan.haimedia.player

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser
import nl.haidonovan.haimedia.player.dovi.DoviSampleConverter
import java.io.EOFException

/**
 * Dolby Vision profile 7 → 8.1 on the fly (idea from Wholphin/Moonfin; RPU logic ported from dovi_tool,
 * see [nl.haidonovan.haimedia.player.dovi.DoviRpu]).
 *
 * UHD Blu-ray rips are DV profile 7 (base layer + enhancement layer + RPU in one HEVC track). Most Android
 * TV devices only have a DV decoder for profile 5/8. With this on, a P7 video track is rewritten while it is
 * extracted: EL NAL units go, each RPU becomes profile 8.1 and the track Format says `dvhe.08.xx`, so
 * MediaCodec picks the profile 8 (dvheSt) Dolby Vision decoder. Every other track/file goes straight
 * through (the wrapper only looks at video tracks, and only buffers when the Format is DV profile 7).
 *
 * Active only when the setting is on ([PlaybackPrefs], default on) and the device has a DV profile 8
 * decoder but none for profile 7 ([available]).
 */
@OptIn(UnstableApi::class)
object DolbyVisionP7 {
    private const val TAG = "HaiMedia"

    /** User setting "Dolby Vision 7 omzetten naar 8.1"; kept in sync by [PlaybackPrefs] (default on). */
    @Volatile var userEnabled: Boolean = true

    /** The device can show 8.1 but not 7 (with a P7 decoder we leave the original alone). */
    fun available(dvProfiles: Set<Int>): Boolean = 8 in dvProfiles && 7 !in dvProfiles

    fun active(dvProfiles: Set<Int>): Boolean = userEnabled && available(dvProfiles)

    /** Dolby Vision profile from a Format's codecs string ("dvhe.07.06" → 7), or null. */
    fun profileOf(format: Format): Int? {
        if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION) return null
        return profileOfCodecs(format.codecs)
    }

    fun profileOfCodecs(codecs: String?): Int? {
        val parts = codecs?.split('.') ?: return null
        if (parts.size < 3 || parts[0] !in setOf("dvhe", "dvh1")) return null
        return parts[1].toIntOrNull()
    }

    /** "dvhe.07.06" → "dvhe.08.06" (same prefix and level). */
    fun codecsTo81(codecs: String): String {
        val parts = codecs.split('.')
        return (listOf(parts[0], "08") + parts.drop(2)).joinToString(".")
    }

    /** The P7 Format as P8.1: new codecs string, and EL parameter sets (nuh_layer_id != 0) out of the init data. */
    fun formatTo81(format: Format): Format = format.buildUpon()
        .setCodecs(codecsTo81(format.codecs!!))
        .setInitializationData(format.initializationData.map { dropElNals(it) })
        .build()

    private fun dropElNals(csd: ByteArray): ByteArray {
        val nals = DoviSampleConverter.splitAnnexB(csd) ?: return csd
        if (nals.none { DoviSampleConverter.isEnhancementLayer(it) }) return csd
        val out = java.io.ByteArrayOutputStream(csd.size)
        nals.filterNot { DoviSampleConverter.isEnhancementLayer(it) }.forEach {
            out.write(byteArrayOf(0, 0, 0, 1)); out.write(csd, it.start, it.end - it.start)
        }
        return out.toByteArray()
    }

    /** Wraps [factory] so every extractor's video tracks go through [DoviTrackOutput]. */
    fun extractorsFactory(factory: ExtractorsFactory): ExtractorsFactory = DoviExtractorsFactory(factory)

    private class DoviExtractorsFactory(private var delegate: ExtractorsFactory) : ExtractorsFactory {
        override fun createExtractors(): Array<Extractor> = delegate.createExtractors().map(::wrap).toTypedArray()
        override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
            delegate.createExtractors(uri, responseHeaders).map(::wrap).toTypedArray()

        @Suppress("DEPRECATION")
        override fun experimentalSetTextTrackTranscodingEnabled(enabled: Boolean): ExtractorsFactory =
            apply { delegate = delegate.experimentalSetTextTrackTranscodingEnabled(enabled) }
        override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory =
            apply { delegate = delegate.setSubtitleParserFactory(subtitleParserFactory) }
        override fun experimentalSetCodecsToParseWithinGopSampleDependencies(codecs: Int): ExtractorsFactory =
            apply { delegate = delegate.experimentalSetCodecsToParseWithinGopSampleDependencies(codecs) }
        override fun setParseHagcMetadata(parseHagcMetadata: Boolean): ExtractorsFactory =
            apply { delegate = delegate.setParseHagcMetadata(parseHagcMetadata) }

        private fun wrap(e: Extractor): Extractor = object : ForwardingExtractor(e) {
            override fun init(output: ExtractorOutput) = super.init(DoviExtractorOutput(output))
        }
    }

    private class DoviExtractorOutput(output: ExtractorOutput) : ForwardingExtractorOutput(output) {
        private val tracks = HashMap<Int, TrackOutput>()
        override fun track(id: Int, type: Int): TrackOutput {
            val real = super.track(id, type)
            if (type != C.TRACK_TYPE_VIDEO) return real
            return tracks.getOrPut(id) { DoviTrackOutput(real) }
        }
    }

    /**
     * Forwards everything unchanged until the Format is DV profile 7. Then it buffers each sample's bytes,
     * rewrites the access unit in [sampleMetadata] and hands the new bytes + size to the real output.
     * Encrypted samples are passed through as they are (not used with Jellyfin).
     */
    class DoviTrackOutput(private val real: TrackOutput) : TrackOutput {
        private var converter: DoviSampleConverter? = null
        private var buf = ByteArray(0)
        private var size = 0
        private var loggedError: String? = null

        /** True while the current Format is being converted. */
        val converting: Boolean get() = converter != null

        override fun durationUs(durationUs: Long) = real.durationUs(durationUs)

        override fun format(format: Format) {
            if (profileOf(format) == 7) {
                if (converter == null) {
                    converter = DoviSampleConverter()
                    runCatching { Log.i(TAG, "Dolby Vision: profiel 7 → 8.1 omzetten (${format.codecs})") }
                }
                real.format(formatTo81(format))
            } else {
                flushRaw()
                converter = null
                real.format(format)
            }
        }

        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
            if (converter == null || sampleDataPart != TrackOutput.SAMPLE_DATA_PART_MAIN)
                return real.sampleData(input, length, allowEndOfInput, sampleDataPart)
            ensure(length)
            val n = input.read(buf, size, length)
            if (n == C.RESULT_END_OF_INPUT) {
                if (allowEndOfInput) return C.RESULT_END_OF_INPUT
                throw EOFException()
            }
            size += n
            return n
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            if (converter == null || sampleDataPart != TrackOutput.SAMPLE_DATA_PART_MAIN) {
                real.sampleData(data, length, sampleDataPart); return
            }
            ensure(length)
            data.readBytes(buf, size, length)
            size += length
        }

        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            val conv = converter
            if (conv == null) { real.sampleMetadata(timeUs, flags, size, offset, cryptoData); return }
            val sampleEnd = this.size - offset
            if (cryptoData != null || sampleEnd < 0) {
                // Not ours to touch: hand over what we have, unchanged.
                forward(buf, 0, maxOf(sampleEnd, 0))
                real.sampleMetadata(timeUs, flags, size, offset.coerceAtMost(this.size), cryptoData)
                keepTail(maxOf(sampleEnd, 0))
                return
            }
            val sampleStart = maxOf(0, sampleEnd - size)
            val out = conv.convert(buf, sampleStart, sampleEnd - sampleStart)
            forward(out, 0, out.size)
            real.sampleMetadata(timeUs, flags, out.size, 0, null)
            keepTail(sampleEnd)
            conv.lastError?.let { e -> if (e != loggedError) { loggedError = e; runCatching { Log.w(TAG, "Dolby Vision: RPU niet omgezet ($e); ${conv.rpusDropped} overgeslagen") } } }
        }

        private fun forward(bytes: ByteArray, from: Int, len: Int) {
            if (len <= 0) return
            val p = ParsableByteArray(bytes, from + len)
            p.setPosition(from)
            real.sampleData(p, len, TrackOutput.SAMPLE_DATA_PART_MAIN)
        }

        /** Keeps the bytes after [from] (data of a next sample) at the start of the buffer. */
        private fun keepTail(from: Int) {
            val tail = size - from
            if (tail > 0) System.arraycopy(buf, from, buf, 0, tail)
            size = maxOf(tail, 0)
        }

        private fun flushRaw() {
            if (size > 0) forward(buf, 0, size)
            size = 0
        }

        private fun ensure(extra: Int) {
            if (size + extra > buf.size) buf = buf.copyOf(maxOf(size + extra, buf.size * 2, 1 shl 20))
        }
    }
}
