package nl.haidonovan.haimedia.i18n

import nl.haidonovan.haimedia.player.SubtitleSize
import nl.haidonovan.haimedia.player.osd.TimeText
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class I18nTest {
    @After fun reset() { I18n.testOverride = null }

    @Test fun switchesLanguage() {
        I18n.testOverride = true
        assertEquals("Groot", SubtitleSize.LARGE.label)
        assertEquals("nog 24 min", TimeText.remainingLabel(24 * 60_000L, 0))
        assertEquals("3 seizoenen", plural(3, "seizoen", "seizoenen", "season", "seasons"))
        assertEquals("7,2", dec(7.2))
        I18n.testOverride = false
        assertEquals("Large", SubtitleSize.LARGE.label)
        assertEquals("24 min left", TimeText.remainingLabel(24 * 60_000L, 0))
        assertEquals("1 season", plural(1, "seizoen", "seizoenen", "season", "seasons"))
        assertEquals("7.2", dec(7.2))
    }

    /**
     * Wacht op nieuwe Nederlandse UI-tekst die niet via tr(…) loopt. Kijkt naar de gebruikelijke plekken
     * (Text(…), toast, contentDescription, label/title-parameters) en een lijst typisch Nederlandse woorden.
     */
    @Test fun noHardcodedDutchUiText() {
        // ook de flavor-mappen (direct = updater, play = stubs)
        val roots = listOf("src/main/java", "src/direct/java", "src/play/java").map(::File).filter { it.exists() }
        val sinks = Regex("""(Text\(|toast\(|Toast\.makeText\([^,]+,\s*|contentDescription\s*=\s*|onClickLabel\s*=\s*|onLongClickLabel\s*=\s*|title\s*=\s*|label\s*=\s*|placeholder\s*=\s*\{\s*Text\(|EmptyState\([^,]+,\s*|PageTitle\(|SettingsValueRow\(|SettingsSwitchRow\(|PillButton\(|SectionLabel\([^,]+,\s*)"([^"]*)"""")
        val dutch = Regex("""\b(de|het|een|niet|je|naar|met|voor|bij|nog|geen|kies|tik|alle|terug|volgende|nieuw|gezien|kijken|afspelen|ondertitel\w*|seizoen\w*|aflevering\w*|bibliotheek|laden|mislukt|bezig|koppel\w*|aanvra\w*|wachtwoord|inloggen|uitloggen|zoeken|verder|beeld|geluid|kwaliteit|snelheid|hoofdstuk\w*|vandaag|gisteren|eindigt|wordt|staat|deze|annuleren|opslaan|sluiten|wissen|instellingen)\b""", RegexOption.IGNORE_CASE)
        val hits = mutableListOf<String>()
        roots.asSequence().flatMap { it.walkTopDown() }.filter { it.extension == "kt" }.forEach { f ->
            f.readLines().forEachIndexed { i, line ->
                if (line.trimStart().startsWith("//") || line.trimStart().startsWith("*")) return@forEachIndexed
                sinks.findAll(line).forEach { m ->
                    val text = m.groupValues[2].replace(Regex("""\$\{[^}]*}|\$\w+"""), "")
                    if (Regex("""^[a-z0-9-]+$""").matches(text) && "-" in text) return@forEach   // interne sleutel (animatielabel e.d.)
                    if (dutch.containsMatchIn(text)) hits += "${f.path}:${i + 1}: \"${m.groupValues[2]}\""
                }
            }
        }
        assertTrue("Nederlandse tekst zonder tr(…):\n" + hits.joinToString("\n"), hits.isEmpty())
    }
}
