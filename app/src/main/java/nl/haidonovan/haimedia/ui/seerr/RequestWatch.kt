package nl.haidonovan.haimedia.ui.seerr

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import nl.haidonovan.haimedia.HaiMediaApp
import nl.haidonovan.haimedia.MainActivity
import nl.haidonovan.haimedia.data.SeerrMediaType
import nl.haidonovan.haimedia.data.SeerrRequest
import nl.haidonovan.haimedia.data.SeerrStatus
import nl.haidonovan.haimedia.i18n.tr
import java.util.concurrent.TimeUnit

private val Context.requestWatchStore by preferencesDataStore("request_watch")

/**
 * "Je aanvraag staat klaar": elk kwartier (met netwerk) kijkt de app in Jellyseerr naar de eigen aanvragen en geeft een
 * melding als een titel (deels) beschikbaar wordt. Tik = de titel in Hai Media (of Mijn aanvragen als Jellyseerr de
 * Jellyfin-id nog niet kent). Instelling: Ik → Instellingen → Aanvragen (standaard aan). Werkt alleen met een
 * gekoppeld Jellyseerr-account; zonder koppeling doet de worker niets.
 *
 * De eerste controle onthoudt alleen wat er al beschikbaar is (geen stapel meldingen voor oude aanvragen).
 */
object RequestWatch {
    private const val WORK = "request-watch"
    private const val CHANNEL = "requests"
    private const val TAG = "HaiMedia"
    private val ENABLED = booleanPreferencesKey("enabled")
    private val BASELINE = booleanPreferencesKey("baseline_asked")   // andere naam sinds de status per gevraagd seizoen: één keer opnieuw onthouden i.p.v. alles melden
    /** "aanvraag-id:mediastatus" van wat al gemeld (of bij de eerste keer al beschikbaar) was. */
    private val SEEN = stringSetPreferencesKey("seen")

    /** Tik op een melding: Jellyfin-item-id, of "" voor Mijn aanvragen. AppShell pakt hem op. */
    val openRequest = MutableStateFlow<String?>(null)
    const val EXTRA_OPEN_ITEM = "open_request_item"

    fun enabled(ctx: Context): Flow<Boolean> = ctx.requestWatchStore.data.map { it[ENABLED] ?: true }

    suspend fun setEnabled(ctx: Context, on: Boolean) {
        ctx.requestWatchStore.edit { it[ENABLED] = on }
        schedule(ctx)
    }

    fun canNotify(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Bij het starten van de app en na een wijziging: elk kwartier zolang het aan staat, anders gestopt. */
    suspend fun schedule(ctx: Context) {
        val wm = WorkManager.getInstance(ctx)
        if (!enabled(ctx).first()) { wm.cancelUniqueWork(WORK); return }
        val req = PeriodicWorkRequestBuilder<RequestWatchWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Eenmalig nu (bv. na een aanvraag of bij terugkeer in de app), naast het kwartierritme. */
    fun checkSoon(ctx: Context) {
        WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<RequestWatchWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    /**
     * Pure regel (getest): welke aanvragen moeten nu een melding krijgen. [seen] = "id:status" die al gemeld zijn.
     * Een melding bij de eerste keer (deels) beschikbaar en nog één keer als een deels beschikbare serie helemaal
     * beschikbaar wordt.
     */
    /** Zelfde aanvraag, maar met de status van alleen de gevraagde seizoenen (Jellyseerr kent die alleen voor de hele serie). */
    fun narrowed(r: SeerrRequest, d: nl.haidonovan.haimedia.data.SeerrDetails?) = r.copy(mediaStatus = nl.haidonovan.haimedia.data.RequestStatus.asked(r, d))

    fun toNotify(seen: Set<String>, requests: List<SeerrRequest>): List<SeerrRequest> = requests.filter { r ->
        (r.mediaStatus == SeerrStatus.AVAILABLE || r.mediaStatus == SeerrStatus.PARTIAL) && key(r) !in seen &&
            // al als "beschikbaar" gemeld → een latere "deels" (bv. nieuw seizoen in aantocht) niet opnieuw
            !(r.mediaStatus == SeerrStatus.PARTIAL && "${r.id}:${SeerrStatus.AVAILABLE.code}" in seen)
    }

    fun key(r: SeerrRequest) = "${r.id}:${r.mediaStatus.code}"

    /** Eén controle; door de worker aangeroepen. */
    internal suspend fun check(ctx: Context) {
        if (!enabled(ctx).first()) return
        val app = ctx.applicationContext as? HaiMediaApp ?: return
        val seerr = app.seerr
        if (!seerr.link.first().linked) return
        val me = runCatching { seerr.me() }.getOrElse { Log.w(TAG, "Aanvragen: Jellyseerr niet bereikbaar", it); return }
        val all = runCatching { seerr.myRequests(me.id, take = 50) }.getOrElse { Log.w(TAG, "Aanvragen ophalen mislukt", it); return }
        val store = ctx.requestWatchStore
        val prefs = store.data.first()
        val seen = prefs[SEEN].orEmpty()
        // Bij series eerst kijken wat er precies gevraagd is; details ophalen alleen als er iets te melden kan zijn
        val requests = all.mapNotNull { r ->
            if (r.type == SeerrMediaType.MOVIE || "${r.id}:${SeerrStatus.AVAILABLE.code}" in seen || (r.mediaStatus != SeerrStatus.AVAILABLE && r.mediaStatus != SeerrStatus.PARTIAL)) r
            else runCatching { seerr.details(r.type, r.tmdbId) }.getOrNull()?.let { narrowed(r, it) }   // lukt het niet: volgende keer
        }
        val fresh = toNotify(seen, requests)
        if (prefs[BASELINE] != true) {
            // Eerste keer: alleen onthouden
            store.edit { it[BASELINE] = true; it[SEEN] = seen + fresh.map(::key) }
            return
        }
        if (fresh.isEmpty()) return
        fresh.forEach { r ->
            val title = runCatching { seerr.title(r.type, r.tmdbId).result.title }.getOrNull() ?: tr("Je aanvraag", "Your request")
            val partial = r.mediaStatus == SeerrStatus.PARTIAL
            notify(ctx, 7000 + (r.id % 1000), if (partial) tr("Deels beschikbaar: $title", "Partly available: $title") else tr("Staat klaar: $title", "Ready to watch: $title"),
                if (partial) tr("Een deel van je aanvraag staat in Hai Media. Tik om te kijken.", "Part of your request is in Hai Media. Tap to watch.")
                else tr("Je aanvraag staat in Hai Media. Tik om te kijken.", "Your request is in Hai Media. Tap to watch."), r.jellyfinId)
        }
        store.edit { it[SEEN] = (it[SEEN].orEmpty() + fresh.map(::key)) }
    }

    private fun notify(ctx: Context, id: Int, title: String, text: String, jellyfinId: String?) {
        if (!canNotify(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Aanvragen", "Requests"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tr("Als iets dat je aanvroeg klaarstaat", "When something you requested is ready")
            })
        }
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_ITEM, jellyfinId.orEmpty())
        }
        val pi = PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(nl.haidonovan.haimedia.R.drawable.ic_logo)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true).setContentIntent(pi).build()
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }

    /** Uit een melding: welk item (of "" = Mijn aanvragen) openen. */
    fun handleIntent(intent: Intent?) {
        val v = intent?.getStringExtra(EXTRA_OPEN_ITEM) ?: return
        intent.removeExtra(EXTRA_OPEN_ITEM)
        openRequest.value = v
    }
}

/**
 * Vraagt (Android 13+) toestemming voor meldingen als dat nog nodig is en de instelling aan staat. Gebruikt na een
 * geslaagde aanvraag: het moment waarop iemand zo'n melding wil.
 */
@Composable
fun rememberAskRequestNotifications(): suspend () -> Unit {
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    return {
        if (Build.VERSION.SDK_INT >= 33 && !RequestWatch.canNotify(ctx) && RequestWatch.enabled(ctx).first())
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        RequestWatch.schedule(ctx)
    }
}

class RequestWatchWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { RequestWatch.check(applicationContext) }.onFailure { Log.w("HaiMedia", "Aanvragen-controle mislukt", it) }
        return Result.success()
    }
}

/** Ik → Instellingen → Aanvragen: melding als een aanvraag klaarstaat (alleen zichtbaar als Jellyseerr gekoppeld is). */
@Composable
fun RequestNotifyRow() {
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val on by RequestWatch.enabled(ctx).collectAsState(initial = true)
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        scope.launch { RequestWatch.setEnabled(ctx, ok) }
    }
    nl.haidonovan.haimedia.ui.SettingsSwitchRow(
        tr("Melding als je aanvraag klaarstaat", "Notify when your request is ready"),
        tr("De app kijkt elk kwartier in Jellyseerr en geeft een melding zodra iets dat jij aanvroeg in je bibliotheek staat.",
            "The app checks Jellyseerr every 15 minutes and notifies you once something you requested is in your library."),
        on,
    ) { v ->
        if (v && Build.VERSION.SDK_INT >= 33 && !RequestWatch.canNotify(ctx)) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        else scope.launch { RequestWatch.setEnabled(ctx, v) }
    }
    if (on && !RequestWatch.canNotify(ctx)) androidx.compose.material3.Text(
        tr("Meldingen staan uit voor Hai Media in de Android-instellingen.", "Notifications are off for Hai Media in Android settings."),
        style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = nl.haidonovan.haimedia.ui.HaiColors.Koraal)
}
