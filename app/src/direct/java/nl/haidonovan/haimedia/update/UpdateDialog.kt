package nl.haidonovan.haimedia.update

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.BuildConfig
import nl.haidonovan.haimedia.ui.HaiColors

/** Dialoog bovenop de app zodra er een update is (of tijdens downloaden/installeren). */
@Composable
fun UpdateDialog() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by Updater.state.collectAsState()
    val info = when (val x = s) {
        is UpdateState.Available -> x.info
        is UpdateState.Downloading -> x.info
        is UpdateState.Installing -> x.info
        is UpdateState.Failed -> x.info ?: return
        else -> return
    }
    val busy = s is UpdateState.Downloading || s is UpdateState.Installing
    AlertDialog(
        onDismissRequest = { if (!busy) Updater.dismiss() },
        title = { Text("Update: Hai Media ${info.versionName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Je hebt nu ${BuildConfig.VERSION_NAME}.", "You have ${BuildConfig.VERSION_NAME}.") + (info.size?.let { "  Download: ${it / 1_048_576} MB." } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                if (info.notes.isNotEmpty()) Column(
                    Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(tr("Nieuw", "New"), style = MaterialTheme.typography.titleSmall)
                    info.notes.forEach { Text("•  $it", style = MaterialTheme.typography.bodyMedium) }
                }
                when (val x = s) {
                    is UpdateState.Downloading -> {
                        val p = x.progress
                        if (p != null) LinearProgressIndicator(progress = { p }, Modifier.fillMaxWidth().padding(top = 4.dp))
                        else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                        Text(if (p != null) tr("Downloaden… ${(p * 100).toInt()}%", "Downloading… ${(p * 100).toInt()}%") else tr("Downloaden…", "Downloading…"), style = MaterialTheme.typography.bodySmall)
                    }
                    is UpdateState.Installing -> Text(tr("Installeren… Android vraagt zo om bevestiging.", "Installing… Android will ask you to confirm."), style = MaterialTheme.typography.bodySmall)
                    is UpdateState.Failed -> Text(x.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    else -> {}
                }
                if (s is UpdateState.Available) TextButton(onClick = { scope.launch { Updater.skip(ctx, info) } }) {
                    Text(tr("Deze versie overslaan", "Skip this version"), color = HaiColors.Nevel)
                }
            }
        },
        confirmButton = {
            if (!busy) Button(onClick = { scope.launch { Updater.install(ctx, info) } }) {
                Text(if (s is UpdateState.Failed) tr("Opnieuw proberen", "Try again") else tr("Bijwerken", "Update"))
            }
        },
        dismissButton = { if (!busy) TextButton(onClick = { Updater.dismiss() }) { Text("Later") } },
    )
}
