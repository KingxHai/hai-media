package nl.haidonovan.haimedia.data

import nl.haidonovan.haimedia.i18n.tr

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Startpagina-config: in het Jellyfin-account (DisplayPreferences "home", client "HaiMedia", customPrefs "config")
 * met een lokale cache per account (SharedPreferences, synchroon gelezen: de home staat meteen in de juiste
 * volgorde). Weigert de server (geen recht, offline), dan blijft de wijziging lokaal en gaat hij bij de
 * volgende [sync] alsnog mee. Zelfde rijen op een ander toestel of na opnieuw installeren.
 */
class HomeConfigStore private constructor(context: Context, @Volatile private var repo: LibraryRepository) {
    private val prefs = context.getSharedPreferences("home_config", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    private val _config = MutableStateFlow(readLocal(prefs.getString(LAST_KEY, null)) ?: HomeConfig.DEFAULT)
    val config: StateFlow<HomeConfig> = _config

    /** null = in orde; anders een melding ("alleen op dit toestel bewaard"). */
    private val _syncProblem = MutableStateFlow<String?>(null)
    val syncProblem: StateFlow<String?> = _syncProblem

    @Volatile private var key: String? = prefs.getString(LAST_KEY, null)
    @Volatile private var lastSync = 0L

    private fun readLocal(k: String?): HomeConfig? = k?.let { HomeConfig.fromJson(prefs.getString("cfg:$it", null)) }
    private fun dirty(k: String) = prefs.getBoolean("dirty:$k", false)

    private fun writeLocal(k: String, cfg: HomeConfig, dirty: Boolean) {
        prefs.edit().putString("cfg:$k", cfg.toJson()).putBoolean("dirty:$k", dirty).putString(LAST_KEY, k).apply()
    }

    /** Ophalen uit het account en samenvoegen (hoogstens eens per 30 s, tenzij [force]). */
    fun sync(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSync < 30_000) return
        lastSync = now
        scope.launch { lock.withLock { syncLocked() } }
    }

    private suspend fun syncLocked() {
        val k = repo.accountKey() ?: return
        if (k != key) { key = k; _config.value = readLocal(k) ?: HomeConfig.DEFAULT }
        val local = readLocal(k)
        val server = runCatching { repo.loadHomePrefs() }
            .onFailure { android.util.Log.w("HaiMedia", "Startpagina ophalen mislukt", it) }
            .getOrElse { if (local != null && dirty(k)) _syncProblem.value = problemText(); return }
            ?.let(HomeConfig::fromJson)
        val d = HomeConfigSync.choose(local, dirty(k), server)
        _config.value = d.config
        writeLocal(k, d.config, d.push)
        if (d.push) push(k, d.config) else _syncProblem.value = null
    }

    private suspend fun push(k: String, cfg: HomeConfig) {
        runCatching { repo.saveHomePrefs(cfg.toJson()) }
            .onSuccess { if (readLocal(k)?.updated == cfg.updated) prefs.edit().putBoolean("dirty:$k", false).apply(); _syncProblem.value = null }
            .onFailure { android.util.Log.w("HaiMedia", "Startpagina opslaan op de server mislukt", it); _syncProblem.value = problemText() }
    }

    /** Wijziging bewaren: meteen lokaal (de home volgt direct), daarna naar het account. */
    fun save(cfg: HomeConfig) {
        val next = cfg.normalized().copy(updated = maxOf(System.currentTimeMillis(), _config.value.updated + 1))
        _config.value = next
        scope.launch {
            lock.withLock {
                val k = key ?: repo.accountKey()?.also { key = it } ?: return@withLock
                writeLocal(k, next, dirty = true)
                push(k, next)
            }
        }
    }

    private fun problemText() = tr("De server bewaarde de startpagina niet; hij staat alleen op dit toestel.", "The server didn't save your home page; it's only on this device.")

    companion object {
        private const val LAST_KEY = "last_account"
        @Volatile private var instance: HomeConfigStore? = null

        fun get(context: Context, repo: LibraryRepository): HomeConfigStore =
            (instance ?: synchronized(this) { instance ?: HomeConfigStore(context.applicationContext, repo).also { instance = it } })
                .also { it.repo = repo } // nieuwe activity = nieuwe repository (zelfde sessie)
    }
}
