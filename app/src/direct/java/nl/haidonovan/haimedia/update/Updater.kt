package nl.haidonovan.haimedia.update

import nl.haidonovan.haimedia.i18n.tr

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import nl.haidonovan.haimedia.BuildConfig
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * In-app updater (zoals Mihon e.d. buiten de Play Store):
 * 1. haalt de versie-info op bij de Home Hub (`/api/hai-media/versie`): versionCode, versionName, url, sha256, size, notes.
 *    Niet openbaar: Home Hub geeft hem alleen met een geldig Jellyfin-token (dat van deze app) of een Home Hub-login.
 * 2. nieuwer dan deze build → dialoog met wat er nieuw is
 * 3. downloadt de APK met voortgang, controleert de SHA-256
 * 4. installeert via Android's PackageInstaller (Android vraagt zelf om bevestiging; de eerste keer
 *    moet "Apps van deze bron installeren" aan voor Hai Media)
 * Updates werken alleen als de APK met dezelfde sleutel is ondertekend (de debug-sleutel van de buildmachine).
 */
data class UpdateInfo(
    val versionCode: Int, val versionName: String, val url: String,
    val sha256: String?, val size: Long?, val notes: List<String>, val date: String?,
)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float?) : UpdateState
    data class Installing(val info: UpdateInfo) : UpdateState
    data class Failed(val message: String, val info: UpdateInfo? = null) : UpdateState
}

private val Context.updateStore by preferencesDataStore("updates")

object Updater {
    private object Keys {
        val auto = booleanPreferencesKey("auto_check")
        val lastCheck = longPreferencesKey("last_check")
        val skipped = intPreferencesKey("skipped_version")
    }

    val state = MutableStateFlow<UpdateState>(UpdateState.Idle)

    fun autoCheckFlow(ctx: Context) = ctx.updateStore.data.map { it[Keys.auto] ?: true }
    suspend fun setAutoCheck(ctx: Context, on: Boolean) { ctx.updateStore.edit { it[Keys.auto] = on } }

    /** Elke keer dat de app opent; een overgeslagen versie niet opnieuw tonen, en niet terwijl er al iets loopt. */
    suspend fun checkOnStart(ctx: Context) {
        val p = ctx.updateStore.data.first()
        if (p[Keys.auto] == false) return
        if (state.value !is UpdateState.Idle && state.value !is UpdateState.UpToDate) return
        val found = check(ctx, manual = false)
        if (found is UpdateState.Available && found.info.versionCode == p[Keys.skipped]) state.value = UpdateState.Idle
    }

    /** Handmatig ("Zoek naar updates") of automatisch. */
    suspend fun check(ctx: Context, manual: Boolean = true): UpdateState {
        if (BuildConfig.UPDATE_URL.isBlank()) return UpdateState.Idle.also { state.value = it }   // geen update-adres in deze build
        val auth = authHeader(ctx) ?: return UpdateState.Idle.also { state.value = it }   // niet ingelogd: niets te controleren
        state.value = UpdateState.Checking
        val result = runCatching { fetch(auth) }.fold(
            onSuccess = { info ->
                ctx.updateStore.edit { it[Keys.lastCheck] = System.currentTimeMillis() }
                if (info.versionCode > BuildConfig.VERSION_CODE) UpdateState.Available(info) else UpdateState.UpToDate
            },
            onFailure = { UpdateState.Failed(tr("Kan niet controleren op updates: ${it.message ?: it.javaClass.simpleName}", "Can't check for updates: ${it.message ?: it.javaClass.simpleName}")) },
        )
        // Automatisch: alleen iets tonen als er echt een update is
        state.value = if (!manual && result !is UpdateState.Available) UpdateState.Idle else result
        return result
    }

    suspend fun skip(ctx: Context, info: UpdateInfo) {
        ctx.updateStore.edit { it[Keys.skipped] = info.versionCode }
        state.value = UpdateState.Idle
    }

    fun dismiss() { state.value = UpdateState.Idle }

    /** Jellyfin-login van deze app; Home Hub controleert die bij de Jellyfin-server. */
    private suspend fun authHeader(ctx: Context): String? {
        val app = ctx.applicationContext as? nl.haidonovan.haimedia.HaiMediaApp ?: return null
        val token = app.session.current()?.accessToken ?: return null
        return "MediaBrowser Client=\"Hai Media\", Version=\"${BuildConfig.VERSION_NAME}\", Token=\"$token\""
    }

    private suspend fun fetch(auth: String): UpdateInfo = withContext(Dispatchers.IO) {
        val c = (URL(BuildConfig.UPDATE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 8000; setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Authorization", auth)
        }
        try {
            if (c.responseCode == 401) error(tr("geen toegang (log opnieuw in bij je Jellyfin-server)", "no access (sign in to your Jellyfin server again)"))
            if (c.responseCode != 200) error(tr("server gaf ${c.responseCode}", "server returned ${c.responseCode}"))
            val body = c.inputStream.bufferedReader().readText()
            // Something between the app and the Home Hub answered with a web page (login/challenge page, captive portal…)
            if (body.trimStart().startsWith("<")) {
                val title = Regex("<title[^>]*>([^<]{1,80})", RegexOption.IGNORE_CASE).find(body)?.groupValues?.get(1)?.trim()
                val host = c.url.host
                error(tr("kreeg een webpagina van $host${title?.let { " (\"$it\")" } ?: ""} in plaats van update-info",
                    "got a web page from $host${title?.let { " (\"$it\")" } ?: ""} instead of update info"))
            }
            parse(body, BuildConfig.UPDATE_URL)
        } finally { c.disconnect() }
    }

    /** Pure parser (los te testen). Relatieve `url` wordt opgelost t.o.v. de JSON-URL. */
    fun parse(json: String, base: String): UpdateInfo {
        val o = JSONObject(json)
        val url = o.optString("url", "apk").let { if (it.startsWith("http")) it else URL(URL(base), it).toString() }
        val notes = o.optJSONArray("notes")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
        return UpdateInfo(
            versionCode = o.getInt("versionCode"), versionName = o.optString("versionName", "?"), url = url,
            sha256 = o.optString("sha256").takeIf { it.isNotBlank() }?.lowercase(),
            size = o.optLong("size").takeIf { it > 0 }, notes = notes, date = o.optString("date").takeIf { it.isNotBlank() },
        )
    }

    /** Download + controle + installeren. Vraagt eerst toestemming als dat nog nodig is. */
    suspend fun install(ctx: Context, info: UpdateInfo) {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(ctx, tr("Zet \"Apps van deze bron installeren\" aan voor Hai Media en tik daarna opnieuw op Bijwerken", "Turn on \"Install unknown apps\" for Hai Media, then tap Update again"), Toast.LENGTH_LONG).show()
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            state.value = UpdateState.Available(info)
            return
        }
        val auth = authHeader(ctx) ?: run { state.value = UpdateState.Failed(tr("Log eerst in bij je Jellyfin-server", "Sign in to your Jellyfin server first"), info); return }
        state.value = UpdateState.Downloading(info, 0f)
        val apk = runCatching { download(ctx, info, auth) }.getOrElse {
            state.value = UpdateState.Failed(tr("Downloaden mislukt: ${it.message ?: it.javaClass.simpleName}", "Download failed: ${it.message ?: it.javaClass.simpleName}"), info); return
        }
        state.value = UpdateState.Installing(info)
        runCatching { commit(ctx, apk) }.onFailure {
            state.value = UpdateState.Failed(tr("Installeren mislukt: ${it.message ?: it.javaClass.simpleName}", "Install failed: ${it.message ?: it.javaClass.simpleName}"), info)
        }
    }

    private suspend fun download(ctx: Context, info: UpdateInfo, auth: String): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "hai-media-${info.versionCode}.apk")
        val c = (URL(info.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000; readTimeout = 30000; setRequestProperty("Authorization", auth)
        }
        try {
            if (c.responseCode != 200) error(tr("server gaf ${c.responseCode}", "server returned ${c.responseCode}"))
            val total = c.contentLengthLong.takeIf { it > 0 } ?: info.size
            val md = MessageDigest.getInstance("SHA-256")
            var done = 0L; var lastPct = -1
            c.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        output.write(buf, 0, n); md.update(buf, 0, n); done += n
                        if (total != null) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) { lastPct = pct; state.value = UpdateState.Downloading(info, done.toFloat() / total) }
                        }
                    }
                }
            }
            val hash = md.digest().joinToString("") { "%02x".format(it) }
            if (info.sha256 != null && hash != info.sha256) { out.delete(); error(tr("controlegetal klopt niet (beschadigde download)", "checksum mismatch (damaged download)")) }
            out
        } finally { c.disconnect() }
    }

    private suspend fun commit(ctx: Context, apk: File) = withContext(Dispatchers.IO) {
        val pi = ctx.packageManager.packageInstaller
        pi.mySessions.forEach { runCatching { pi.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            apk.inputStream().use { input -> s.openWrite("hai-media.apk", 0, apk.length()).use { input.copyTo(it); s.fsync(it) } }
            val pending = PendingIntent.getBroadcast(
                ctx, id, Intent(ctx, InstallReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            s.commit(pending.intentSender)
        }
    }
}

/** Uitslag van PackageInstaller: bevestigingsscherm tonen, of de fout melden. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else i.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // de app wordt vervangen en opnieuw gestart door de gebruiker
            else -> {
                val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
                val s = Updater.state.value
                val info = (s as? UpdateState.Installing)?.info
                Updater.state.value = UpdateState.Failed(
                    if (msg.contains("signatures", true) || msg.contains("conflict", true))
                        tr("Deze update is met een andere sleutel ondertekend. Verwijder de app één keer en installeer opnieuw.", "This update is signed with a different key. Uninstall the app once and install again.")
                    else tr("Installeren afgebroken${if (msg.isNotBlank()) ": $msg" else ""}", "Install cancelled${if (msg.isNotBlank()) ": $msg" else ""}"), info)
            }
        }
    }
}
