package nl.haidonovan.haimedia.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SpoilersTest {

    @Test fun onlyUnwatchedEpisodesWhenEnabled() {
        assertTrue(Spoilers.shouldHide(enabled = true, isEpisode = true, played = false, revealed = false))
        assertFalse(Spoilers.shouldHide(enabled = false, isEpisode = true, played = false, revealed = false))
        assertFalse(Spoilers.shouldHide(enabled = true, isEpisode = false, played = false, revealed = false))
        assertFalse(Spoilers.shouldHide(enabled = true, isEpisode = true, played = true, revealed = false))
        assertFalse(Spoilers.shouldHide(enabled = true, isEpisode = true, played = false, revealed = true))
    }

    @Test fun scrubRemovesEpisodeTitleFromLine() {
        assertEquals("S2 E4 · 45 min", Spoilers.scrub("S2 E4 · Woe's Hollow · 45 min", "Woe's Hollow", hide = true))
        assertEquals("S2 E4 · Woe's Hollow", Spoilers.scrub("S2 E4 · Woe's Hollow", "Woe's Hollow", hide = false))
        assertNull(Spoilers.scrub("Woe's Hollow", "Woe's Hollow", hide = true))
        assertEquals("S1 E1", Spoilers.scrub("S1 E1", null, hide = true))
    }

    @Test fun lowResShrinksImage() {
        assertEquals("https://x/Items/a/Images/Primary?quality=90&maxWidth=48&tag=t",
            Spoilers.lowRes("https://x/Items/a/Images/Primary?quality=90&maxWidth=480&tag=t"))
        assertEquals("https://x/i?maxHeight=48", Spoilers.lowRes("https://x/i?maxHeight=450"))
        assertEquals("https://x/i?maxWidth=48", Spoilers.lowRes("https://x/i"))
        assertNull(Spoilers.lowRes(null))
    }

    @Test fun onlyOwnImageIsBlurred() {
        val id = UUID.fromString("11111111-2222-3333-4444-555555555555")
        assertTrue(Spoilers.hidesImage(true, "https://x/Items/$id/Images/Primary?maxWidth=400", id))
        assertTrue(Spoilers.hidesImage(true, "https://x/Items/11111111222233334444555555555555/Images/Primary", id))
        // serie-poster: niet vervagen
        assertFalse(Spoilers.hidesImage(true, "https://x/Items/${UUID.randomUUID()}/Images/Primary", id))
        assertFalse(Spoilers.hidesImage(false, "https://x/Items/$id/Images/Primary", id))
    }

    @Test fun safeTitles() {
        assertEquals("Aflevering 4", Spoilers.episodeTitle(4))
        assertEquals("Aflevering", Spoilers.episodeTitle(null))
        assertEquals("Hoofdstuk 3", Spoilers.chapterTitle(2))
    }
}
