package nl.haidonovan.haimedia.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("session")

/** Eén ingelogde server + gebruiker. (Meerdere servers/gebruikers komt later.) */
data class Session(
    val serverUrl: String,
    val accessToken: String,
    val userId: String,
    val userName: String,
)

class SessionStore(private val context: Context) {
    private object Keys {
        val server = stringPreferencesKey("server")
        val token = stringPreferencesKey("token")
        val userId = stringPreferencesKey("user_id")
        val userName = stringPreferencesKey("user_name")
        val deviceId = stringPreferencesKey("device_id")
    }

    val session: Flow<Session?> = context.dataStore.data.map { p ->
        val server = p[Keys.server]
        val token = p[Keys.token]
        val userId = p[Keys.userId]
        if (server != null && token != null && userId != null) {
            Session(server, token, userId, p[Keys.userName] ?: "")
        } else null
    }

    suspend fun current(): Session? = session.first()

    suspend fun save(s: Session) {
        context.dataStore.edit {
            it[Keys.server] = s.serverUrl
            it[Keys.token] = s.accessToken
            it[Keys.userId] = s.userId
            it[Keys.userName] = s.userName
        }
    }

    suspend fun clear() {
        context.dataStore.edit {
            it.remove(Keys.token)
            it.remove(Keys.userId)
            it.remove(Keys.userName)
        }
    }

    /** Serveradres van de vorige sessie (wordt bij uitloggen niet gewist). */
    suspend fun lastServer(): String? = context.dataStore.data.first()[Keys.server]

    /** Vaste, willekeurige apparaat-ID per installatie (Jellyfin koppelt sessies hieraan). */
    suspend fun deviceId(): String {
        context.dataStore.data.first()[Keys.deviceId]?.let { return it }
        val id = java.util.UUID.randomUUID().toString()
        context.dataStore.edit { it[Keys.deviceId] = id }
        return id
    }
}
