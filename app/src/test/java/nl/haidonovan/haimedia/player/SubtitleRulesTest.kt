package nl.haidonovan.haimedia.player

import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitleRulesTest {

    private val subs = listOf(
        StreamInfo(4, language = "eng"),
        StreamInfo(5, language = "dut"),
        StreamInfo(6, language = "eng", isForced = true),
    )
    private val server = LanguagePrefs(subtitleLanguage = "eng", subtitleMode = SubtitlePlaybackMode.ALWAYS)

    @Test fun serverSettingsUsedWhenNothingChosen() {
        val p = SubtitleRules.languagePrefs(server, SubtitleSettings())
        assertEquals("eng", p.subtitleLanguage)
        assertEquals(SubtitlePlaybackMode.ALWAYS, p.subtitleMode)
        assertEquals(4, TrackChooser.chooseSubtitle(subs, p, "eng"))
    }

    @Test fun ownLanguageAndModeWin() {
        val p = SubtitleRules.languagePrefs(server, SubtitleSettings(language = "nl", mode = SubtitleMode.SMART))
        assertEquals("nld", p.subtitleLanguage)
        assertEquals(SubtitlePlaybackMode.SMART, p.subtitleMode)
        // Engels geluid, eigen taal Nederlands → Nederlandse ondertitels
        assertEquals(5, TrackChooser.chooseSubtitle(subs, p, "eng"))
        // Nederlands geluid → geen (alleen geforceerd, en die is er niet in het Nederlands... wel Engels geforceerd)
        assertEquals(6, TrackChooser.chooseSubtitle(subs, p, "nld"))
        assertNull(TrackChooser.chooseSubtitle(subs.filter { !it.isForced }, p, "nld"))
    }

    @Test fun onlyForcedAndOff() {
        val forced = SubtitleRules.languagePrefs(server, SubtitleSettings(mode = SubtitleMode.ONLY_FORCED))
        assertEquals(6, TrackChooser.chooseSubtitle(subs, forced, "eng"))
        val off = SubtitleRules.languagePrefs(server, SubtitleSettings(mode = SubtitleMode.OFF))
        assertNull(TrackChooser.chooseSubtitle(subs, off, "eng"))
    }

    @Test fun alwaysUsesChosenLanguage() {
        val p = SubtitleRules.languagePrefs(LanguagePrefs(), SubtitleSettings(language = "nld", mode = SubtitleMode.ALWAYS))
        assertEquals(5, TrackChooser.chooseSubtitle(subs, p, "nld"))
    }

    @Test fun captionColors() {
        val outline = SubtitleRules.colors(SubtitleSettings(color = SubtitleColor.YELLOW, background = SubtitleBackground.OUTLINE))
        assertEquals(SubtitleColor.YELLOW.argb, outline.foreground)
        assertEquals(SubtitleRules.EDGE_OUTLINE, outline.edge)
        assertEquals(0, outline.background)
        val box = SubtitleRules.colors(SubtitleSettings(background = SubtitleBackground.BOX))
        assertEquals(SubtitleRules.EDGE_NONE, box.edge)
        assertEquals(0x99000000.toInt(), box.background)
        assertEquals(SubtitleRules.EDGE_DROP_SHADOW, SubtitleRules.colors(SubtitleSettings(background = SubtitleBackground.NONE)).edge)
    }

    @Test fun keysAndDefaults() {
        assertEquals(SubtitleSize.NORMAL, SubtitleSize.fromKey(null))
        assertEquals(SubtitleSize.XL, SubtitleSize.fromKey("extra_groot"))
        assertEquals(SubtitleBackground.OUTLINE, SubtitleBackground.fromKey(null))
        assertNull(SubtitleMode.fromKey(null))
        SubtitleMode.entries.forEach { assertEquals(it, SubtitleMode.fromKey(it.key)) }
    }

    @Test fun languageList() {
        assertEquals("nld", SubtitleRules.LANGUAGES[0].first)
        assertEquals("eng", SubtitleRules.LANGUAGES[1].first)
        assertEquals("Nederlands", SubtitleRules.languageName("dut"))
        assertNull(SubtitleRules.languageName(null))
    }
}
