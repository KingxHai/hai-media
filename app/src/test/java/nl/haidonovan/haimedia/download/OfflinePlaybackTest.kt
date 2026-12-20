package nl.haidonovan.haimedia.download

import kotlinx.serialization.json.Json
import nl.haidonovan.haimedia.player.DeviceCapabilities
import nl.haidonovan.haimedia.player.LanguagePrefs
import nl.haidonovan.haimedia.player.PlaybackSettings
import nl.haidonovan.haimedia.player.PlayerEngine
import nl.haidonovan.haimedia.player.osd.SegmentKind
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OfflinePlaybackTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val dir = File("/data/x/downloads/a6d143b5217e76cdd87c7ed1e6e8eb4b")

    private fun stream(index: Int, type: String, codec: String, lang: String?, external: Boolean = false) = """
        {"Index":$index,"Type":"$type","Codec":"$codec","Language":${lang?.let { "\"$it\"" } ?: "null"},"IsExternal":$external,
         "IsInterlaced":false,"IsDefault":false,"IsForced":false,"IsHearingImpaired":false,"IsTextSubtitleStream":${type == "Subtitle"},
         "SupportsExternalStream":true,"IsAnamorphic":false,"IsAVC":false,"IsOriginal":false}
    """

    private fun episode(id: String, index: Int, seriesId: String = "11111111111111111111111111111111") = json.decodeFromString(BaseItemDto.serializer(), """
        {"Id":"$id","Type":"Episode","Name":"Ep $index","SeriesName":"Smiling Friends","SeriesId":"$seriesId",
         "IndexNumber":$index,"ParentIndexNumber":1,"RunTimeTicks":6500000000,
         "Chapters":[{"StartPositionTicks":0,"Name":"Begin","ImageDateModified":"2026-01-01T00:00:00Z"},{"StartPositionTicks":3000000000,"Name":"","ImageDateModified":"2026-01-01T00:00:00Z"}],
         "MediaSources":[{"Id":"$id","Protocol":"File","Type":"Default","Container":"mkv","Size":636903025,
           "IsRemote":false,"ReadAtNativeFramerate":false,"IgnoreDts":false,"IgnoreIndex":false,"GenPtsInput":false,
           "SupportsTranscoding":true,"SupportsDirectStream":true,"SupportsDirectPlay":true,"IsInfiniteStream":false,
           "UseMostCompatibleTranscodingProfile":false,"RequiresOpening":false,"RequiresClosing":false,"RequiresLooping":false,
           "SupportsProbing":true,"TranscodingSubProtocol":"http","HasSegments":false,
           "MediaStreams":[${stream(0, "Subtitle", "subrip", "eng", external = true)},${stream(1, "Video", "h264", null)},
             ${stream(2, "Audio", "eac3", "fra")},${stream(3, "Audio", "eac3", "eng")},${stream(4, "Subtitle", "subrip", "fra")},
             ${stream(5, "Subtitle", "PGSSUB", "nld")}]}]}
    """)

    private val id = "a6d143b5217e76cdd87c7ed1e6e8eb4b"

    private fun entry(quality: DownloadQuality, subs: List<DownloadedSubtitle>) = DownloadEntry(
        itemId = id, serverUrl = "s", userId = "u", itemJson = "", quality = quality, status = DownloadStatus.DONE,
        videoFile = if (quality.isOriginal) "video.mkv" else "video.mp4", totalBytes = 400_000_000, mediaSourceId = id, audioIndex = 3,
        subtitles = subs, segments = listOf(SavedSegment("INTRO", 10_000, 40_000), SavedSegment("ONBEKEND", 0, 1)),
    )

    private val caps = DeviceCapabilities(emptyList(), nl.haidonovan.haimedia.player.HdrCaps(), emptySet(), emptySet(), 2, false)

    private fun plan(e: DownloadEntry, audio: Int? = null, subtitle: Int? = null) =
        OfflinePlayback.plan(e, episode(id, 2), dir, audio, subtitle, LanguagePrefs(audioLanguage = "eng", subtitleLanguage = "eng", subtitleMode = org.jellyfin.sdk.model.api.SubtitlePlaybackMode.ALWAYS),
            caps, PlaybackSettings(), PlayerEngine.MEDIA3)

    @Test fun originalKeepsEmbeddedTracksAndUsesDownloadedExternal() {
        val e = entry(DownloadQuality.ORIGINAL, listOf(DownloadedSubtitle(0, "sub-0.srt", "srt", "eng", "English", false, false)))
        val p = plan(e)
        assertEquals(PlayMethod.DIRECT_PLAY, p.method)
        assertEquals("${dir.absolutePath}/video.mkv", p.url)
        assertTrue(p.headers.isEmpty())
        assertNull(p.playSessionId)
        assertEquals(listOf(2, 3), p.audioStreams.map { it.index })
        assertEquals(setOf(0, 4, 5), p.subtitleStreams.map { it.index }.toSet())
        assertEquals(SubtitleDeliveryMethod.EXTERNAL, p.subtitleDelivery[0])
        assertEquals(SubtitleDeliveryMethod.EMBED, p.subtitleDelivery[4])
        assertEquals("${dir.absolutePath}/sub-0.srt", p.externalSubtitles.single().url)
        assertEquals("application/x-subrip", p.externalSubtitles.single().mimeType)
        // Voorkeuren: Engelse audio, Engelse ondertitel
        assertEquals(3, p.audioIndex)
        assertEquals(0, p.subtitleIndex)
    }

    @Test fun convertedHasOneAudioAndOnlyFileSubtitles() {
        val e = entry(DownloadQuality.HD, listOf(
            DownloadedSubtitle(0, "sub-0.srt", "srt", "eng", "English", false, false),
            DownloadedSubtitle(4, "sub-4.srt", "srt", "fra", "Français", false, false),
        ))
        val p = plan(e)
        assertEquals("${dir.absolutePath}/video.mp4", p.url)
        assertEquals(listOf(3), p.audioStreams.map { it.index })
        assertEquals(listOf(0, 4), p.subtitleStreams.map { it.index })
        assertTrue(p.subtitleStreams.all { it.isExternal })
        assertTrue(p.subtitleDelivery.values.all { it == SubtitleDeliveryMethod.EXTERNAL })
        assertEquals(2, p.externalSubtitles.size)
        assertEquals(3, p.audioIndex)
    }

    @Test fun explicitTrackChoice() {
        val e = entry(DownloadQuality.ORIGINAL, emptyList())
        assertNull(plan(e, audio = 2, subtitle = -1).subtitleIndex)
        assertEquals(2, plan(e, audio = 2, subtitle = -1).audioIndex)
        assertEquals(4, plan(e, subtitle = 4).subtitleIndex)
        // Spoor dat niet in het bestand zit (extern, niet gedownload): geen ondertitel
        assertNull(plan(e, subtitle = 0).subtitleIndex)
    }

    @Test fun metaFromStoredItem() {
        val e = entry(DownloadQuality.HD, emptyList())
        val next = "b6d143b5217e76cdd87c7ed1e6e8eb4b"
        val other = "c6d143b5217e76cdd87c7ed1e6e8eb4b"
        val m = OfflinePlayback.meta(e, episode(id, 2), listOf(
            e.copy(itemId = next) to episode(next, 3),
            e.copy(itemId = other) to episode(other, 1, seriesId = "22222222222222222222222222222222"),
        ))
        assertEquals("Smiling Friends", m.title)
        assertEquals("S1 E2 · Ep 2", m.subtitle)
        assertTrue(m.isEpisode)
        assertEquals(650_000L, m.runtimeMs)
        assertEquals(listOf(0L, 300_000L), m.chapterStarts)
        assertEquals("Hoofdstuk 2", m.chapters[1].name)
        assertEquals(listOf(SegmentKind.INTRO), m.segments.map { it.kind })
        assertEquals(2, m.episodes.size)
        assertEquals("S1 E3", m.nextEpisode?.label)
        assertNull(m.trickplay)
    }
}
