package nl.haidonovan.haimedia.player.cast

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.cast.Cast
import androidx.media3.common.util.UnstableApi
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability

/**
 * Chromecast-ondersteuning aan of uit. Zonder Google Play-services (AOSP-toestellen, sommige emulators,
 * Android TV-boxen zonder Google) faalt dit stil: dan geen cast-knop, de rest van de app werkt gewoon.
 *
 * Alles hier op de hoofdthread.
 */
@OptIn(UnstableApi::class)
object CastSupport {
    private const val TAG = "HaiMedia"
    private var tried = false
    private var ok = false

    /** Probeert Cast één keer te starten. true = Play-services en Cast zijn er (de verbinding laadt op de achtergrond). */
    fun init(context: Context): Boolean {
        if (tried) return ok && runCatching { Cast.getSingletonInstance(context).getCastContextLoadFailure() == null }.getOrDefault(false)
        tried = true
        ok = runCatching {
            val gms = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context.applicationContext)
            if (gms != ConnectionResult.SUCCESS) {
                Log.i(TAG, "Cast uit: Google Play-services niet beschikbaar ($gms)")
                return@runCatching false
            }
            val cast = Cast.getSingletonInstance(context.applicationContext)
            if (cast.needsInitialization()) cast.initialize()
            true
        }.onFailure { Log.w(TAG, "Cast starten mislukt", it) }.getOrDefault(false)
        return ok
    }

    /** Naam van het toestel waarnaar nu gecast wordt, of null. */
    fun deviceName(context: Context): String? = runCatching {
        if (!ok) return null
        Cast.getSingletonInstance(context).currentCastSession?.castDevice?.friendlyName
    }.getOrNull()

    /** Huidige cast-sessie beëindigen (ook de app op de tv stoppen). */
    fun endSession(context: Context) {
        if (!ok) return
        runCatching { Cast.getSingletonInstance(context).endCurrentSession(true) }
            .onFailure { Log.w(TAG, "Cast-sessie beëindigen mislukt", it) }
    }

    /** Afstandsbediening van de lopende sessie (voor ondertitelsporen), of null. */
    fun remoteMediaClient(context: Context) = runCatching {
        if (!ok) return null
        Cast.getSingletonInstance(context).currentCastSession?.remoteMediaClient
    }.getOrNull()
}

/**
 * Cast-opties: de standaard Default Media Receiver van Google (geen eigen receiver-app).
 * Wordt via de manifest (meta-data OPTIONS_PROVIDER_CLASS_NAME) op naam aangemaakt: R8 moet hem houden.
 */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions {
        // Geen eigen melding/MediaSession van Play-services: onze eigen MediaSession (PlaybackService) bedient
        // tijdens het casten de CastPlayer. Zo één melding met dezelfde knoppen, en de dienst houdt de app in leven
        // zodat de voortgang naar Jellyfin blijft gaan.
        val media = CastMediaOptions.Builder()
            .setNotificationOptions(null)
            .setMediaSessionEnabled(false)
            .build()
        return CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .setCastMediaOptions(media)
            .setStopReceiverApplicationWhenEndingSession(true)
            .setResumeSavedSession(true)
            .build()
    }

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}
