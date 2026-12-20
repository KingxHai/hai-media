package nl.haidonovan.haimedia.download

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Downloadinstellingen (SharedPreferences, als Compose-state zodat de UI meteen meebeweegt). */
class DownloadPrefs(context: Context) {
    private val sp = context.getSharedPreferences("downloads", Context.MODE_PRIVATE)

    private var _wifiOnly by mutableStateOf(sp.getBoolean("wifi_only", true))
    private var _quality by mutableStateOf(DownloadQuality.fromKey(sp.getString("quality", null)) ?: DownloadQuality.DEFAULT)

    /** Alleen via wifi (niet-betaalde netwerken). Standaard aan. Geldt voor nieuwe downloads. */
    var wifiOnly: Boolean
        get() = _wifiOnly
        set(v) { _wifiOnly = v; sp.edit().putBoolean("wifi_only", v).apply() }

    /** Standaardkwaliteit (ook de laatst gekozen kwaliteit in de downloadkeuze). */
    var quality: DownloadQuality
        get() = _quality
        set(v) { _quality = v; sp.edit().putString("quality", v.key).apply() }
}
