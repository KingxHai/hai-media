package nl.haidonovan.haimedia.ui.admin

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import nl.haidonovan.haimedia.data.AdminRepository
import nl.haidonovan.haimedia.i18n.tr
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.model.api.TaskCompletionStatus
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Soorten beheerdersmeldingen; elk apart aan/uit. */
enum class AdminAlert(val key: String, private val nl: String, private val en: String, private val nlSub: String, private val enSub: String) {
    FAILED_LOGIN("failed_login", "Mislukte inlogpogingen", "Failed sign-ins", "Iemand probeert in te loggen met een fout wachtwoord", "Someone tries to sign in with a wrong password"),
    NEW_USER("new_user", "Nieuwe gebruiker", "New user", "Er is een account bijgekomen", "An account was added"),
    DISK("disk", "Schijf bijna vol", "Disk almost full", "Minder dan 10 % vrij", "Less than 10% free"),
    TASK_FAILED("task_failed", "Taak mislukt", "Task failed", "Een geplande taak gaf een fout", "A scheduled task failed"),
    PLUGIN_UPDATE("plugin_update", "Plugin-updates", "Plugin updates", "Er is een nieuwe versie, of een update wacht op een herstart", "There is a new version, or an update is waiting for a restart"),
    SERVER_DOWN("server_down", "Server onbereikbaar", "Server unreachable", "Na een half uur zonder verbinding (en weer terug)", "After half an hour without a connection (and when it's back)");
    val label get() = tr(nl, en)
    val sub get() = tr(nlSub, enSub)
}

private val Context.adminWatchStore by preferencesDataStore("admin_watch")

/** Instellingen en wat de achtergrondcontrole al gezien heeft. */
object AdminWatch {
    private const val WORK = "admin-watch"
    private const val CHANNEL = "admin"
    private fun on(a: AdminAlert) = booleanPreferencesKey("on_${a.key}")
    private val LAST_ACTIVITY = longPreferencesKey("last_activity_id")
    private val LAST_TASK_CHECK = longPreferencesKey("last_task_check")
    private val DOWN_COUNT = intPreferencesKey("down_count")
    private val DOWN_NOTIFIED = booleanPreferencesKey("down_notified")
    private val DISK_NOTIFIED = booleanPreferencesKey("disk_notified")
    private val LAST_PLUGIN_CHECK = longPreferencesKey("last_plugin_check")
    private val PLUGINS_NOTIFIED = stringSetPreferencesKey("plugins_notified")
    private const val PLUGIN_CHECK_MS = 6 * 3600_000L

    fun enabled(ctx: Context): Flow<Set<AdminAlert>> = ctx.adminWatchStore.data.map { p -> AdminAlert.entries.filter { p[on(it)] == true }.toSet() }

    suspend fun set(ctx: Context, a: AdminAlert, value: Boolean) {
        ctx.adminWatchStore.edit { it[on(a)] = value }
        schedule(ctx)
    }

    fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Elk kwartier (met netwerk) zolang er minstens één melding aan staat; anders gestopt. */
    suspend fun schedule(ctx: Context) {
        val any = enabled(ctx).first().isNotEmpty()
        val wm = WorkManager.getInstance(ctx)
        if (!any) { wm.cancelUniqueWork(WORK); return }
        val req = PeriodicWorkRequestBuilder<AdminWatchWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    fun stop(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork(WORK)

    /** Eén controle nu (knop "Nu controleren"); los van het kwartierschema. */
    fun checkNow(ctx: Context) {
        WorkManager.getInstance(ctx).enqueue(androidx.work.OneTimeWorkRequestBuilder<AdminWatchWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    internal fun notify(ctx: Context, id: Int, title: String, text: String) {
        if (!canNotify(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Beheer", "Admin"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tr("Meldingen over je Jellyfin-server", "Notifications about your Jellyfin server")
            })
        }
        val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP }
        val pi = open?.let { PendingIntent.getActivity(ctx, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) }
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(nl.haidonovan.haimedia.R.drawable.ic_logo)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true).apply { if (pi != null) setContentIntent(pi) }.build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }

    /** Eén controle; aangeroepen door de worker. */
    internal suspend fun check(ctx: Context) {
        val app = ctx.applicationContext as? nl.haidonovan.haimedia.HaiMediaApp ?: return
        val on = enabled(ctx).first(); if (on.isEmpty()) return
        val api = app.jellyfin.api() ?: return
        val store = ctx.adminWatchStore
        val prefs = store.data.first()

        // Bereikbaar en (nog) admin?
        val me = runCatching { api.userApi.getCurrentUser().content }
        if (me.isFailure) {
            val n = (prefs[DOWN_COUNT] ?: 0) + 1
            store.edit { it[DOWN_COUNT] = n }
            if (AdminAlert.SERVER_DOWN in on && n >= 2 && prefs[DOWN_NOTIFIED] != true) {
                notify(ctx, 4001, tr("Server onbereikbaar", "Server unreachable"), tr("Je Jellyfin-server reageert al een half uur niet.", "Your Jellyfin server hasn't responded for half an hour."))
                store.edit { it[DOWN_NOTIFIED] = true }
            }
            return
        }
        if (prefs[DOWN_NOTIFIED] == true && AdminAlert.SERVER_DOWN in on) notify(ctx, 4001, tr("Server weer bereikbaar", "Server is back"), tr("Je Jellyfin-server reageert weer.", "Your Jellyfin server is responding again."))
        store.edit { it[DOWN_COUNT] = 0; it[DOWN_NOTIFIED] = false }
        if (me.getOrNull()?.policy?.isAdministrator != true) { stop(ctx); return }

        val repo = AdminRepository(app.jellyfin)

        // Activiteit: mislukte inlogpogingen en nieuwe gebruikers sinds de vorige keer
        if (AdminAlert.FAILED_LOGIN in on || AdminAlert.NEW_USER in on) runCatching { repo.activity(100) }.onSuccess { list ->
            val last = prefs[LAST_ACTIVITY]
            val fresh = if (last == null) emptyList() else list.filter { it.id > last }   // eerste keer: alleen beginpunt onthouden
            list.maxOfOrNull { it.id }?.let { max -> store.edit { it[LAST_ACTIVITY] = max } }
            val failed = fresh.filter { it.type.contains("AuthenticationFailed", true) }
            if (AdminAlert.FAILED_LOGIN in on && failed.isNotEmpty()) notify(ctx, 4002,
                tr("${failed.size} mislukte inlogpoging${if (failed.size == 1) "" else "en"}", "${failed.size} failed sign-in${if (failed.size == 1) "" else "s"}"),
                failed.take(3).joinToString("\n") { listOfNotNull(it.name, it.shortOverview).joinToString(" · ") })
            val users = fresh.filter { it.type.equals("UserCreated", true) }
            if (AdminAlert.NEW_USER in on && users.isNotEmpty()) notify(ctx, 4003, tr("Nieuwe gebruiker", "New user"), users.joinToString("\n") { it.name })
        }

        // Opslag: minder dan 10 % vrij op een bibliotheek- of systeemschijf (één keer tot het weer goed is)
        if (AdminAlert.DISK in on) runCatching { repo.storage() }.onSuccess { st ->
            val folders = st.libraries.orEmpty().flatMap { it.folders.orEmpty() } + listOfNotNull(st.transcodingTempFolder, st.cacheFolder, st.programDataFolder)
            val full = folders.distinctBy { it.deviceId ?: it.path }.filter { f -> val t = f.usedSpace + f.freeSpace; t > 0 && f.freeSpace.toDouble() / t < 0.10 }
            if (full.isNotEmpty() && prefs[DISK_NOTIFIED] != true) {
                notify(ctx, 4004, tr("Schijf bijna vol", "Disk almost full"), full.joinToString("\n") { "${it.path}: ${AdminLibrary.bytes(it.freeSpace)} " + tr("vrij", "free") })
                store.edit { it[DISK_NOTIFIED] = true }
            } else if (full.isEmpty()) store.edit { it[DISK_NOTIFIED] = false }
        }

        // Plugin-updates: hooguit elke 6 uur (de server haalt er alle plugin-repositories voor op), per versie één melding
        if (AdminAlert.PLUGIN_UPDATE in on && System.currentTimeMillis() - (prefs[LAST_PLUGIN_CHECK] ?: 0) > PLUGIN_CHECK_MS) runCatching {
            PluginUpdates.rows(repo.plugins(), repo.packages()).filter { it.update != null || (it.pending != null && it.pending != it.version) }
        }.onSuccess { list ->
            val now = list.associateBy { "${it.id}:${it.update?.target?.version ?: ("herstart " + it.pending)}" }
            val fresh = now.filterKeys { it !in prefs[PLUGINS_NOTIFIED].orEmpty() }.values
            store.edit { it[LAST_PLUGIN_CHECK] = System.currentTimeMillis(); it[PLUGINS_NOTIFIED] = now.keys }
            if (fresh.isNotEmpty()) notify(ctx, 4006, if (fresh.any { it.update != null }) tr("Plugin-update beschikbaar", "Plugin update available") else tr("Herstart nodig voor plugin-update", "Restart needed for a plugin update"),
                fresh.joinToString("\n") { "${it.name} ${it.version} → ${it.update?.target?.version ?: it.pending}" })
        }

        // Geplande taken die mislukten sinds de vorige controle
        if (AdminAlert.TASK_FAILED in on) runCatching { repo.tasks() }.onSuccess { tasks ->
            val since = prefs[LAST_TASK_CHECK]
            store.edit { it[LAST_TASK_CHECK] = System.currentTimeMillis() }
            if (since != null) {
                val failed = tasks.filter { t ->
                    val r = t.lastExecutionResult
                    r?.status == TaskCompletionStatus.FAILED && (r.endTimeUtc?.atZone(ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0) > since
                }
                if (failed.isNotEmpty()) notify(ctx, 4005, tr("Taak mislukt", "Task failed"),
                    failed.joinToString("\n") { listOfNotNull(it.name, it.lastExecutionResult?.errorMessage).joinToString(": ") })
            }
        }
    }
}

class AdminWatchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result { runCatching { AdminWatch.check(applicationContext) }; return Result.success() }
}
