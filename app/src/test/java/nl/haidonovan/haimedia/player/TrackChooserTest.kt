package nl.haidonovan.haimedia.player

import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackChooserTest {

    private val audio = listOf(
        StreamInfo(1, language = "jpn", isDefault = true, channels = 6),
        StreamInfo(2, language = "eng", channels = 6),
        StreamInfo(3, language = "dut", channels = 2),
    )
    private val subs = listOf(
        StreamInfo(4, language = "eng"),
        StreamInfo(5, language = "nld", codec = "ass"),
        StreamInfo(6, language = "eng", isForced = true),
    )

    @Test fun normalizesLanguageCodes() {
        assertEquals("nld", TrackChooser.normalizeLanguage("nl"))
        assertEquals("nld", TrackChooser.normalizeLanguage("dut"))
        assertEquals("nld", TrackChooser.normalizeLanguage("nl-BE"))
        assertEquals("eng", TrackChooser.normalizeLanguage("EN"))
        assertEquals("deu", TrackChooser.normalizeLanguage("ger"))
        assertNull(TrackChooser.normalizeLanguage("und"))
        assertNull(TrackChooser.normalizeLanguage(""))
    }

    @Test fun serverAudioPreferenceWins() {
        assertEquals(2, TrackChooser.chooseAudio(audio, LanguagePrefs(audioLanguage = "eng")))
    }

    @Test fun fallsBackToDutchThenEnglish() {
        assertEquals(3, TrackChooser.chooseAudio(audio, LanguagePrefs()))
        assertEquals(2, TrackChooser.chooseAudio(audio.filter { it.index != 3 }, LanguagePrefs()))
    }

    @Test fun preferOriginalUsesDefaultTrack() {
        assertEquals(1, TrackChooser.chooseAudio(audio, LanguagePrefs(preferOriginalLanguage = true)))
    }

    @Test fun unknownLanguagesUseDefaultFlag() {
        val a = listOf(StreamInfo(1, language = "fra"), StreamInfo(2, language = "spa", isDefault = true))
        assertEquals(2, TrackChooser.chooseAudio(a, LanguagePrefs()))
    }

    @Test fun subtitleModeNone() {
        assertNull(TrackChooser.chooseSubtitle(subs, LanguagePrefs(subtitleMode = SubtitlePlaybackMode.NONE), "jpn"))
    }

    @Test fun subtitleModeAlwaysPicksPreferredNonForced() {
        val p = LanguagePrefs(subtitleLanguage = "eng", subtitleMode = SubtitlePlaybackMode.ALWAYS)
        assertEquals(4, TrackChooser.chooseSubtitle(subs, p, "jpn"))
    }

    @Test fun subtitleAlwaysFallsBackToDutch() {
        val p = LanguagePrefs(subtitleMode = SubtitlePlaybackMode.ALWAYS)
        assertEquals(5, TrackChooser.chooseSubtitle(subs, p, "jpn"))
    }

    @Test fun smartModeOnlyForcedWhenAudioUnderstood() {
        val p = LanguagePrefs(subtitleLanguage = "eng", subtitleMode = SubtitlePlaybackMode.SMART)
        assertEquals(6, TrackChooser.chooseSubtitle(subs, p, "eng"))
        assertEquals(4, TrackChooser.chooseSubtitle(subs, p, "jpn"))
    }

    @Test fun onlyForced() {
        val p = LanguagePrefs(subtitleMode = SubtitlePlaybackMode.ONLY_FORCED)
        assertEquals(6, TrackChooser.chooseSubtitle(subs, p, "eng"))
        assertNull(TrackChooser.chooseSubtitle(subs.filter { !it.isForced }, p, "eng"))
    }

    @Test fun defaultModeUsesFlags() {
        val p = LanguagePrefs(subtitleMode = SubtitlePlaybackMode.DEFAULT)
        assertNull(TrackChooser.chooseSubtitle(subs.filter { !it.isForced }, p, "eng"))
        assertEquals(6, TrackChooser.chooseSubtitle(subs, p, "eng"))
    }

    @Test fun chooseCombinesAudioAndSubtitles() {
        val choice = TrackChooser.choose(audio, subs, LanguagePrefs(audioLanguage = "jpn", subtitleLanguage = "nld", subtitleMode = SubtitlePlaybackMode.SMART))
        assertEquals(TrackChoice(1, 5), choice)
    }
}
