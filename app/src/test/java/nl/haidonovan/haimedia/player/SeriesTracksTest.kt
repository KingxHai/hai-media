package nl.haidonovan.haimedia.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeriesTracksTest {
    private val audio = listOf(StreamInfo(1, "jpn", isDefault = true), StreamInfo(2, "eng"))
    private val subs = listOf(StreamInfo(3, "eng", isDefault = true), StreamInfo(4, "dut"), StreamInfo(5, "eng", isForced = true))
    private val base = LanguagePrefs()

    @Test fun emptyKeepsDefaults() {
        assertEquals(TrackChooser.choose(audio, subs, base), TrackChooser.choose(audio, subs, SeriesTracks().applyTo(base)))
    }

    @Test fun audioLanguageWins() {
        assertEquals(2, TrackChooser.choose(audio, subs, SeriesTracks(audio = "eng").applyTo(base)).audioIndex)
    }

    @Test fun subtitleLanguageAlwaysOn() {
        assertEquals(4, TrackChooser.choose(audio, subs, SeriesTracks(subtitle = "nld").applyTo(base)).subtitleIndex)
    }

    @Test fun subtitleOff() {
        assertNull(TrackChooser.choose(audio, subs, SeriesTracks(subtitle = SeriesTracks.OFF).applyTo(base)).subtitleIndex)
    }
}
