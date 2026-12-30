package nl.haidonovan.haimedia.ui.announce

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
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
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.HaiMediaApp
import nl.haidonovan.haimedia.MainActivity
import nl.haidonovan.haimedia.data.Announcement
import nl.haidonovan.haimedia.data.Announcements
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.seerr.RequestWatch
import java.util.concurrent.TimeUnit

private val Context.announceStore by preferencesDataStore("announce_watch")

/**
 * Melding op de telefoon bij een nieuwe mededeling van de beheerder: elk half uur een controle bij de eigen server
 * (geen pushdienst). Wat al op de home stond wordt niet meer gemeld. Instelling: Ik → Instellingen (standaard aan).
 */
object AnnounceWatch {
    private const val WORK = "announce-watch"
    private const val CHANNEL = "announcements"
    private val ENABLED = booleanPreferencesKey("enabled")
    private val BASELINE = booleanPreferencesKey("baseline")
    private val SEEN = stringSetPreferencesKey("seen")

    fun enabled(ctx: Context): Flow<Boolean> = ctx.announceStore.data.map { it[ENABLED] ?: true }

    suspend fun setEnabled(ctx: Context, on: Boolean) { ctx.announceStore.edit { it[ENABLED] = on }; schedule(ctx) }

    private fun isTv(ctx: Context) = ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

    suspend fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        if (isTv(ctx) || !enabled(ctx).first()) { wm.cancelUniqueWork(WORK); return }
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<AnnounceWatchWorker>(30, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    /** Pure regel (getest). [baseline] = er is al eens gekeken; de eerste keer onthouden we alleen wat er staat. */
    fun toNotify(baseline: Boolean, seen: Set<String>, items: List<Announcement>): List<Announcement> = if (!baseline) emptyList() else items.filter { it.id !in seen }

    /** Dit staat nu in beeld (of de plugin kent het nog niet): onthouden. */
    suspend fun shown(ctx: Context, m: Announcements.Mine) {
        val ids = m.items.orEmpty().map { it.id }.toSet()
        ctx.announceStore.edit { it[BASELINE] = true; it[SEEN] = (it[SEEN].orEmpty() + ids).toList().takeLast(200).toSet() }
        ids.forEach { runCatching { NotificationManagerCompat.from(ctx).cancel(it, NOTIFICATION) } }
    }

    internal suspend fun check(ctx: Context) {
        if (!enabled(ctx).first()) return
        val app = ctx.applicationContext as? HaiMediaApp ?: return
        val m = app.announcements.mine() ?: return
        val prefs = ctx.announceStore.data.first()
        val fresh = toNotify(prefs[BASELINE] == true, prefs[SEEN].orEmpty(), m.items.orEmpty())
        if (fresh.isNotEmpty() && !RequestWatch.canNotify(ctx)) return
        ctx.announceStore.edit { it[BASELINE] = true; it[SEEN] = it[SEEN].orEmpty() + m.items.orEmpty().map { a -> a.id } }
        fresh.forEach { notify(ctx, it) }
    }

    private const val NOTIFICATION = 7900

    private fun notify(ctx: Context, a: Announcement) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Mededelingen", "Announcements"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tr("Berichten van de beheerder van je server", "Messages from your server's admin")
            })
        }
        val open = Intent(ctx, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP }
        val pi = PendingIntent.getActivity(ctx, NOTIFICATION, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = a.title.ifBlank { tr("Mededeling", "Announcement") }
        val n = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(nl.haidonovan.haimedia.R.drawable.ic_logo)
            .setContentTitle(title).setContentText(a.text).setStyle(NotificationCompat.BigTextStyle().bigText(a.text))
            .setAutoCancel(true).setContentIntent(pi).build()
        runCatching { NotificationManagerCompat.from(ctx).notify(a.id, NOTIFICATION, n) }
    }
}

class AnnounceWatchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { AnnounceWatch.check(applicationContext) }.onFailure { Log.w("HaiMedia", "Mededelingen-controle mislukt", it) }
        return Result.success()
    }
}

/** Ik → Instellingen: melding bij een mededeling van de beheerder. */
@Composable
fun AnnounceNotifyRow() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val on by AnnounceWatch.enabled(ctx).collectAsState(initial = true)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> scope.launch { AnnounceWatch.setEnabled(ctx, ok) } }
    val allowed = RequestWatch.canNotify(ctx)
    nl.haidonovan.haimedia.ui.SettingsSwitchRow(
        tr("Melding bij een mededeling", "Notify about announcements"),
        tr("Als de beheerder van je server iets te melden heeft. De app kijkt elk half uur.", "When your server's admin has something to say. The app checks every half hour."),
        on && allowed,
    ) { v ->
        if (v && Build.VERSION.SDK_INT >= 33 && !allowed) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        else scope.launch { AnnounceWatch.setEnabled(ctx, v) }
    }
}
