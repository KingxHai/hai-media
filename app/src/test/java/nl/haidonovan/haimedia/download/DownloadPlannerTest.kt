package nl.haidonovan.haimedia.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class DownloadPlannerTest {
    private val base = "https://media.example/"
    private val id = "a6d143b5217e76cdd87c7ed1e6e8eb4b"

    @Test fun originalUrl() {
        assertEquals("https://media.example/Items/$id/Download", DownloadPlanner.originalUrl(base, id))
    }

    @Test fun transcodeUrl720() {
        val u = DownloadPlanner.transcodeUrl(base, id, id, DownloadQuality.HD, 3, "dev-1")
        assertTrue(u.startsWith("https://media.example/Videos/$id/stream.mp4?static=false&mediaSourceId=$id&deviceId=dev-1"))
        assertTrue("&videoCodec=h264&audioCodec=aac" in u)
        assertTrue("&maxWidth=1280&maxHeight=720" in u)
        // 5 Mbit/s totaal: video = 5 000 000 − 192 000
        assertTrue("&videoBitRate=4808000&audioBitRate=192000&audioChannels=2" in u)
        assertTrue("&audioStreamIndex=3" in u)
        assertTrue(u.endsWith("&subtitleMethod=Drop"))
        assertFalse("Token" in u || "api_key" in u)
    }

    @Test fun transcodeUrlWithoutAudioChoice() {
        val u = DownloadPlanner.transcodeUrl(base, id, "ms", DownloadQuality.FHD, null, "d")
        assertTrue("&maxWidth=1920&maxHeight=1080" in u)
        assertFalse("audioStreamIndex" in u)
    }

    @Test(expected = IllegalArgumentException::class) fun originalHasNoTranscodeUrl() {
        DownloadPlanner.transcodeUrl(base, id, id, DownloadQuality.ORIGINAL, null, "d")
    }

    @Test fun subtitleUrlAndExt() {
        assertEquals("https://media.example/Videos/$id/ms/Subtitles/4/0/Stream.srt", DownloadPlanner.subtitleUrl(base, id, "ms", 4, "srt"))
        assertEquals("srt", DownloadPlanner.subtitleExt("subrip"))
        assertEquals("ass", DownloadPlanner.subtitleExt("ssa"))
        assertEquals("ass", DownloadPlanner.subtitleExt("ASS"))
        assertEquals("vtt", DownloadPlanner.subtitleExt("webvtt"))
        assertNull(DownloadPlanner.subtitleExt("PGSSUB"))
        assertNull(DownloadPlanner.subtitleExt("dvd_subtitle"))
    }

    @Test fun whichSubtitles() {
        val subs = listOf(
            SubtitleSource(0, "subrip", true, "eng", "English", false, false),
            SubtitleSource(4, "subrip", false, "fra", "Français", false, false),
            SubtitleSource(5, "PGSSUB", false, "nld", "PGS", false, false),
        )
        // Origineel: ingebedde zitten al in het bestand
        assertEquals(listOf(0), DownloadPlanner.subtitlesToFetch(DownloadQuality.ORIGINAL, subs).map { it.index })
        // Omzetting: alle tekstsporen, beeld-ondertitels kunnen niet
        assertEquals(listOf(0, 4), DownloadPlanner.subtitlesToFetch(DownloadQuality.HD, subs).map { it.index })
    }

    @Test fun videoExt() {
        assertEquals("mkv", DownloadPlanner.videoExt(DownloadQuality.ORIGINAL, "mkv"))
        assertEquals("mkv", DownloadPlanner.videoExt(DownloadQuality.ORIGINAL, "matroska,webm"))
        assertEquals("mp4", DownloadPlanner.videoExt(DownloadQuality.ORIGINAL, "mov,mp4,m4a,3gp,3g2,mj2".substringAfter(',')))
        assertEquals("mkv", DownloadPlanner.videoExt(DownloadQuality.ORIGINAL, null))
        assertEquals("mp4", DownloadPlanner.videoExt(DownloadQuality.HD, "mkv"))
        assertEquals("mkv", DownloadPlanner.videoExt(DownloadQuality.ORIGINAL, "../x"))
    }

    @Test fun paths() {
        assertEquals("$id/video.mkv", DownloadPlanner.relativePath(id, "video.mkv"))
        assertEquals("a6d143b5-217e-76cd-d87c-7ed1e6e8eb4b", DownloadPlanner.dashed(id))
        assertEquals("x", DownloadPlanner.dashed("x"))
    }

    @Test fun estimates() {
        val hour = 3600L * 10_000_000
        // Origineel = exact
        assertEquals(5_000_000_000L to false, DownloadPlanner.estimateBytes(DownloadQuality.ORIGINAL, 5_000_000_000L, hour, 20_000_000))
        assertEquals(0L to true, DownloadPlanner.estimateBytes(DownloadQuality.ORIGINAL, null, hour, null))
        // 720p = 5 Mbit/s × 1 uur = 2,25 GB
        assertEquals(2_250_000_000L to true, DownloadPlanner.estimateBytes(DownloadQuality.HD, 9_000_000_000L, hour, 20_000_000))
        // Bron met lagere bitrate dan de stand: niet groter dan de bron
        assertEquals(900_000_000L to true, DownloadPlanner.estimateBytes(DownloadQuality.FHD, 900_000_000L, hour, 2_000_000))
        assertEquals(900_000_000L to true, DownloadPlanner.estimateBytes(DownloadQuality.FHD, null, hour, 2_000_000))
    }

    @Test fun fitsWithMargin() {
        val mb = 1024L * 1024
        assertTrue(DownloadPlanner.fits(800 * mb, 1000 * mb))
        assertFalse(DownloadPlanner.fits(900 * mb, 1000 * mb))
    }

    @Test fun downloadManagerStates() {
        assertEquals(DownloadStatus.DONE to null, DownloadPlanner.fromDownloadManager(8, 0))
        assertEquals(DownloadStatus.DOWNLOADING to null, DownloadPlanner.fromDownloadManager(2, 0))
        assertEquals(DownloadStatus.QUEUED to null, DownloadPlanner.fromDownloadManager(1, 0))
        assertEquals(DownloadStatus.QUEUED to null, DownloadPlanner.fromDownloadManager(4, 3))   // wacht op wifi
        assertEquals(DownloadStatus.FAILED to DownloadError.FORBIDDEN, DownloadPlanner.fromDownloadManager(16, 403))
        assertEquals(DownloadStatus.FAILED to DownloadError.FORBIDDEN, DownloadPlanner.fromDownloadManager(16, 401))
        assertEquals(DownloadStatus.FAILED to DownloadError.NO_SPACE, DownloadPlanner.fromDownloadManager(16, 1006))
        assertEquals(DownloadStatus.FAILED to DownloadError.INTERRUPTED, DownloadPlanner.fromDownloadManager(16, 1008))
        assertEquals(DownloadStatus.FAILED to DownloadError.HTTP, DownloadPlanner.fromDownloadManager(16, 500))
        assertEquals(DownloadStatus.FAILED to DownloadError.UNKNOWN, DownloadPlanner.fromDownloadManager(16, 1000))
    }

    @Test fun authHeaderFormat() {
        val h = DownloadPlanner.authHeader("Pixel \"8\"", "dev", "0.12.0", "tok")
        assertEquals("MediaBrowser Client=\"Hai Media\", Device=\"Pixel 8\", DeviceId=\"dev\", Version=\"0.12.0\", Token=\"tok\"", h)
    }

    @Test fun bytes() {
        val nl = Locale.forLanguageTag("nl-NL")
        assertEquals("1,2 GB", DownloadPlanner.formatBytes(1_234_000_000, nl))
        assertEquals("12 GB", DownloadPlanner.formatBytes(12_300_000_000, nl))
        assertEquals("350 MB", DownloadPlanner.formatBytes(350_000_000, nl))
        assertEquals("0 MB", DownloadPlanner.formatBytes(0, nl))
    }

    @Test fun entryJsonRoundTrip() {
        val e = DownloadEntry(
            itemId = id, serverUrl = base, userId = "u", itemJson = "{\"Id\":\"x\"}", quality = DownloadQuality.HD,
            status = DownloadStatus.DOWNLOADING, dmId = 42, videoFile = "video.mp4", totalBytes = 100, doneBytes = 40, estimated = true,
            mediaSourceId = id, audioIndex = 3,
            subtitles = listOf(DownloadedSubtitle(0, "sub-0.srt", "srt", "eng", "English", true, false)),
            segments = listOf(SavedSegment("INTRO", 1000, 30_000)), image = "wide.jpg", error = DownloadError.NO_SPACE, errorCode = 1006,
            createdAt = 5, resumeMs = 1234, playedLocally = false,
        )
        val back = DownloadEntry.listFromJson(DownloadEntry.listToJson(listOf(e)))
        assertEquals(listOf(e), back)
        assertEquals(0.4f, e.progress, 0.0001f)
        assertTrue(e.isActive)
        assertEquals(emptyList<DownloadEntry>(), DownloadEntry.listFromJson("kapot"))
    }

    @Test fun conversionOnlyWhenClearlySmaller() {
        org.junit.Assert.assertTrue(DownloadPlanner.worthConverting(400, 1000))
        org.junit.Assert.assertFalse(DownloadPlanner.worthConverting(1000, 1000))   // lage bitrate: even groot als origineel
        org.junit.Assert.assertFalse(DownloadPlanner.worthConverting(900, 1000))
        org.junit.Assert.assertTrue(DownloadPlanner.worthConverting(900, null))     // origineel onbekend: tonen
    }
}
