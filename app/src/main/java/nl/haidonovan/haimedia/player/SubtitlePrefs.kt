package nl.haidonovan.haimedia.player

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.subtitleDataStore by preferencesDataStore("subtitles")

/**
 * Ondertitelinstellingen (DataStore "subtitles"). Net als [PlaybackPrefs] goedkoop om aan te maken.
 *
 * - `settings: Flow<SubtitleSettings>` / `current()`.
 * - `setLanguage(iso639?)`, `setMode(SubtitleMode?)` — `null` = zoals op de server.
 * - `setSize`, `setColor`, `setBackground`, `setUseSystemStyle` — stijl; de speler past die live toe.
 */
class SubtitlePrefs(context: Context) {
    private val store = context.applicationContext.subtitleDataStore

    private object Keys {
        val language = stringPreferencesKey("language")
        val mode = stringPreferencesKey("mode")
        val size = stringPreferencesKey("size")
        val color = stringPreferencesKey("color")
        val background = stringPreferencesKey("background")
        val system = booleanPreferencesKey("use_system_style")
    }

    val settings: Flow<SubtitleSettings> = store.data.map { p ->
        SubtitleSettings(
            language = p[Keys.language]?.ifBlank { null },
            mode = SubtitleMode.fromKey(p[Keys.mode]),
            size = SubtitleSize.fromKey(p[Keys.size]),
            color = SubtitleColor.fromKey(p[Keys.color]),
            background = SubtitleBackground.fromKey(p[Keys.background]),
            useSystemStyle = p[Keys.system] ?: false,
        )
    }

    suspend fun current(): SubtitleSettings = settings.first()

    suspend fun setLanguage(code: String?) = store.edit { if (code.isNullOrBlank()) it.remove(Keys.language) else it[Keys.language] = code }
    suspend fun setMode(mode: SubtitleMode?) = store.edit { if (mode == null) it.remove(Keys.mode) else it[Keys.mode] = mode.key }
    suspend fun setSize(size: SubtitleSize) = store.edit { it[Keys.size] = size.key }
    suspend fun setColor(color: SubtitleColor) = store.edit { it[Keys.color] = color.key }
    suspend fun setBackground(bg: SubtitleBackground) = store.edit { it[Keys.background] = bg.key }
    suspend fun setUseSystemStyle(on: Boolean) = store.edit { it[Keys.system] = on }
}
