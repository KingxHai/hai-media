package nl.haidonovan.haimedia.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Houdt de MediaSession van de speler vast als dienst. Media3 maakt daarmee zelf:
 * - de mediamelding (afspelen/pauze, ±10 s, voortgang, artwork) — ook op het vergrendelscherm
 * - een voorgronddienst zolang er wordt afgespeeld, zodat Android het geluid niet stopt (scherm uit, app op de achtergrond)
 * - bediening via Bluetooth, koptelefoon, auto en Assistent
 * De speler zelf blijft in PlayerActivity; die meldt zijn sessie hier aan en weer af.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        current?.let { addSession(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = current

    /** App uit de recente apps geveegd: als er niets speelt, ook de dienst stoppen. */
    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val p = current?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var instance: PlaybackService? = null
        @Volatile private var current: MediaSession? = null

        /** Sessie aanmelden (start de dienst als die nog niet loopt). */
        fun attach(context: android.content.Context, session: MediaSession) {
            current = session
            val svc = instance
            if (svc != null) { if (!svc.isSessionAdded(session)) svc.addSession(session) }
            else runCatching { context.startService(android.content.Intent(context, PlaybackService::class.java)) }
        }

        /** Sessie afmelden en de dienst stoppen (speler sluit). */
        fun detach(session: MediaSession) {
            if (current === session) current = null
            instance?.let { svc -> runCatching { svc.removeSession(session) }; svc.stopSelf() }
        }
    }
}
