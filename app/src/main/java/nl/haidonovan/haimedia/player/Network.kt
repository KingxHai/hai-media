package nl.haidonovan.haimedia.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/** Welk netwerk is actief? Bepaalt of de standaardkwaliteit voor thuis of voor mobiel geldt. */
object Network {
    /**
     * `true` als het actieve netwerk mobiele data is (en geen wifi/ethernet). Een wifi-hotspot van je
     * telefoon telt als wifi: dat kan Android niet betrouwbaar onderscheiden.
     */
    fun isOnMobileData(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }.getOrDefault(false)
}
