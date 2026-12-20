package nl.haidonovan.haimedia.player.cast

import androidx.annotation.OptIn
import androidx.media3.cast.DefaultMediaItemConverter
import androidx.media3.cast.MediaItemConverter
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.HlsSegmentFormat
import com.google.android.gms.cast.HlsVideoSegmentFormat
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaQueueItem
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.common.images.WebImage

/**
 * MediaItem → Cast-wachtrij-item, met wat de Default Media Receiver nodig heeft:
 * - content-type (mp4/webm of HLS met MPEG-TS-segmenten),
 * - titel/serie/beeld voor het tv-scherm,
 * - losse WebVTT-ondertitels uit [MediaItem.subtitleConfigurations]; die met [C.SELECTION_FLAG_DEFAULT] staat aan.
 *
 * Terug (wachtrij → MediaItem) gaat via de standaardomzetter van Media3.
 */
@OptIn(UnstableApi::class)
class CastItemConverter : MediaItemConverter {
    private val fallback = DefaultMediaItemConverter()

    override fun toMediaQueueItem(mediaItem: MediaItem): MediaQueueItem {
        val local = requireNotNull(mediaItem.localConfiguration) { "MediaItem zonder adres" }
        val md = mediaItem.mediaMetadata
        val isEpisode = md.subtitle != null
        val meta = MediaMetadata(if (isEpisode) MediaMetadata.MEDIA_TYPE_TV_SHOW else MediaMetadata.MEDIA_TYPE_MOVIE).apply {
            md.title?.let { putString(MediaMetadata.KEY_TITLE, it.toString()) }
            md.subtitle?.let { putString(MediaMetadata.KEY_SERIES_TITLE, it.toString()); putString(MediaMetadata.KEY_SUBTITLE, it.toString()) }
            md.artworkUri?.let { addImage(WebImage(it)) }
        }
        val mime = local.mimeType ?: MimeTypes.VIDEO_MP4
        val tracks = mediaItem.localConfiguration!!.subtitleConfigurations.mapIndexed { i, s ->
            MediaTrack.Builder(TRACK_ID_BASE + i, MediaTrack.TYPE_TEXT)
                .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                .setContentId(s.uri.toString())
                .setContentType(MimeTypes.TEXT_VTT)
                .setLanguage(s.language)
                .setName(s.label)
                .build()
        }
        val active = mediaItem.localConfiguration!!.subtitleConfigurations.withIndex()
            .filter { (_, s) -> s.selectionFlags and C.SELECTION_FLAG_DEFAULT != 0 }
            .map { (i, _) -> TRACK_ID_BASE + i }
        val info = MediaInfo.Builder(mediaItem.mediaId.ifEmpty { local.uri.toString() })
            .setContentUrl(local.uri.toString())
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(mime)
            .setMetadata(meta)
            .setMediaTracks(tracks)
            .apply {
                if (mime == MimeTypes.APPLICATION_M3U8 || mime.equals("application/x-mpegURL", true)) {
                    // Jellyfin zet de segmentsoort in de transcode-URL (SegmentContainer=mp4 bij fMP4-HLS)
                    if (isFmp4Hls(local.uri.toString())) {
                        setHlsSegmentFormat(HlsSegmentFormat.FMP4)
                        setHlsVideoSegmentFormat(HlsVideoSegmentFormat.FMP4)
                    } else {
                        setHlsSegmentFormat(HlsSegmentFormat.TS)
                        setHlsVideoSegmentFormat(HlsVideoSegmentFormat.MPEG2_TS)
                    }
                }
            }
            .build()
        return MediaQueueItem.Builder(info)
            .setActiveTrackIds(active.toLongArray())
            .build()
    }

    override fun toMediaItem(mediaQueueItem: MediaQueueItem): MediaItem = fallback.toMediaItem(mediaQueueItem)

    companion object {
        /** fMP4-segmenten (moderne profiel) i.p.v. MPEG-TS. */
        fun isFmp4Hls(url: String): Boolean = Regex("[?&]segmentcontainer=(mp4|fmp4)(&|$)", RegexOption.IGNORE_CASE).containsMatchIn(url)

        /** Track-id's van onze ondertitels op de Chromecast (1 = eerste ondertitel). */
        const val TRACK_ID_BASE = 1L
    }
}
