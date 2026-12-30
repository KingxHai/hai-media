package nl.haidonovan.haimedia

import kotlinx.coroutines.launch
import android.app.Application
import nl.haidonovan.haimedia.data.JellyfinRepository
import nl.haidonovan.haimedia.data.SeerrRepository
import nl.haidonovan.haimedia.data.SessionStore

class HaiMediaApp : Application() {
    lateinit var session: SessionStore
        private set
    lateinit var jellyfin: JellyfinRepository
        private set
    /** Jellyseerr-aanvragen (los van de Jellyfin-sessie; alleen een sessiecookie). */
    lateinit var seerr: SeerrRepository
        private set

    /** Hoeveel ruimte het opruimen opleverde (Beheer → Bibliotheek). */
    val freed by lazy { nl.haidonovan.haimedia.data.FreedLog(this) }

    /** Mededelingen van de beheerder (Hai Media-plugin). */
    val announcements by lazy { nl.haidonovan.haimedia.data.Announcements(jellyfin) }

    override fun onCreate() {
        super.onCreate()
        nl.haidonovan.haimedia.i18n.I18n.init(this)
        nl.haidonovan.haimedia.ui.Spoilers.init(this)
        nl.haidonovan.haimedia.data.ServerBrand.init(this)
        session = SessionStore(this)
        jellyfin = JellyfinRepository(this, session)
        seerr = SeerrRepository(this)
        nl.haidonovan.haimedia.download.Downloads.init(this, jellyfin, session)
        nl.haidonovan.haimedia.data.SeriesTracksSync.init(this, jellyfin, session)
        // "Je aanvraag staat klaar": achtergrondcontrole elk kwartier (doet niets zonder Jellyseerr-koppeling)
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            runCatching { nl.haidonovan.haimedia.ui.seerr.RequestWatch.schedule(this@HaiMediaApp) }
            runCatching { nl.haidonovan.haimedia.ui.announce.AnnounceWatch.schedule(this@HaiMediaApp) }
        }
    }
}
