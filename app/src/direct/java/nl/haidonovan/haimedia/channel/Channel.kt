package nl.haidonovan.haimedia.channel

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.BuildConfig
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.SettingsCard
import nl.haidonovan.haimedia.ui.SettingsSwitchRow
import nl.haidonovan.haimedia.ui.SettingsValueRow
import nl.haidonovan.haimedia.update.UpdateDialog
import nl.haidonovan.haimedia.update.UpdateState
import nl.haidonovan.haimedia.update.Updater

/**
 * Kanaal "direct" (APK via de Home Hub): met de in-app updater. De play-variant heeft hetzelfde object
 * met lege functies (src/play), zodat er in de Play-build geen updatercode of -permissie zit.
 */
object Channel {
    const val NAME = "direct"
    const val HAS_UPDATER = true
    /** Ratings exist only in Google Play: the direct channel never asks. */
    const val CAN_ASK_REVIEW = false
    fun askReview(activity: android.app.Activity) = Unit

    /** In MainActivity: bij elke keer dat de app op het scherm komt naar updates kijken + de updatedialoog. */
    @Composable
    fun AppOverlay() {
        val ctx = LocalContext.current.applicationContext
        val scope = rememberCoroutineScope()
        LifecycleStartEffect(Unit) {
            scope.launch { Updater.checkOnStart(ctx) }
            onStopOrDispose { }
        }
        UpdateDialog()
    }

    /** Ik → Over: handmatig zoeken + automatisch zoeken bij opstarten. */
    @Composable
    fun UpdateSettings() {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val auto by Updater.autoCheckFlow(ctx).collectAsState(initial = true)
        val st by Updater.state.collectAsState()
        val status = when (val x = st) {
            UpdateState.Checking -> tr("Zoeken…", "Checking…")
            UpdateState.UpToDate -> tr("Je hebt de nieuwste versie", "You have the latest version")
            is UpdateState.Available -> tr("Versie ${x.info.versionName} beschikbaar", "Version ${x.info.versionName} available")
            is UpdateState.Downloading -> tr("Downloaden…", "Downloading…")
            is UpdateState.Installing -> tr("Installeren…", "Installing…")
            is UpdateState.Failed -> tr("Mislukt, zie hieronder", "Failed, see below")
            else -> tr("Versie ${BuildConfig.VERSION_NAME}", "Version ${BuildConfig.VERSION_NAME}")
        }
        SettingsCard {
            SettingsValueRow(tr("Zoek naar updates", "Check for updates"), status) { scope.launch { Updater.check(ctx, manual = true) } }
            // Long error text on its own line (beside the title it squeezed the title into one letter per line)
            (st as? UpdateState.Failed)?.let {
                androidx.compose.material3.Text(it.message, style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = nl.haidonovan.haimedia.ui.HaiColors.Koraal, modifier = androidx.compose.ui.Modifier.padding(bottom = androidx.compose.ui.unit.Dp(8f)))
            }
            SettingsSwitchRow(tr("Automatisch zoeken", "Check automatically"), tr("Elke keer dat je de app opent", "Every time you open the app"), auto) {
                scope.launch { Updater.setAutoCheck(ctx, it) }
            }
        }
    }
}
