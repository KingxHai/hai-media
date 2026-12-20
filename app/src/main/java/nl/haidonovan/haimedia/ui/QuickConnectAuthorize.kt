package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.HaiMediaApp
import nl.haidonovan.haimedia.data.QuickConnect

/**
 * Ik → "Apparaat koppelen (Quick Connect)": een ander apparaat inloggen als jij, met de code die dat
 * apparaat toont. Verborgen als Quick Connect op de server uit staat.
 */
@Composable
fun QuickConnectSection() {
    if (LocalIsTv.current) return // a TV is the device that shows a code, not the one that enters it
    val repo = (LocalContext.current.applicationContext as HaiMediaApp).jellyfin
    var enabled by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { enabled = repo.quickConnectEnabledHere() }
    if (!enabled) return
    SettingsCard {
        SettingsValueRow(tr("Apparaat koppelen (Quick Connect)", "Link a device (Quick Connect)"), tr("Code invoeren →", "Enter code →")) { open = true }
        Text(tr("Log een tv of ander apparaat in met de code die het toont, zonder wachtwoord te typen.", "Sign in a TV or other device with the code it shows, without typing a password."),
            style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
    }
    if (open) QuickConnectAuthorizeDialog(onDismiss = { open = false })
}

@Composable
private fun QuickConnectAuthorizeDialog(onDismiss: () -> Unit) {
    val repo = (LocalContext.current.applicationContext as HaiMediaApp).jellyfin
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }

    fun submit() {
        if (busy || !QuickConnect.isComplete(code)) return
        busy = true; error = null
        scope.launch {
            runCatching { repo.authorizeQuickConnect(code) }
                .onSuccess { ok -> if (ok) done = true else error = QuickConnect.authorizeError(404) }
                .onFailure {
                    android.util.Log.w("HaiMedia", "Quick Connect goedkeuren mislukt", it)
                    val status = (it as? org.jellyfin.sdk.api.client.exception.InvalidStatusException)?.status
                    error = QuickConnect.authorizeError(status)
                }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HaiColors.Diep,
        title = { Text(if (done) tr("Gelukt", "Done") else tr("Apparaat koppelen", "Link a device")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (done) {
                    Text(tr("Gelukt: het andere apparaat is nu ingelogd.", "Done: the other device is now signed in."), color = HaiColors.Biolicht)
                } else {
                    Text(tr("Kies op het andere apparaat \"Quick Connect\" en voer hier de code van zes cijfers in die het toont.", "On the other device choose \"Quick Connect\" and enter the six-digit code it shows here."),
                        color = HaiColors.Nevel)
                    nl.haidonovan.haimedia.ui.HaiTextField(
                        value = code,
                        onValueChange = { code = QuickConnect.normalizeCode(it); error = null },
                        modifier = Modifier.fillMaxWidth().focusRequester(field),
                        singleLine = true,
                        placeholder = { Text("000000") },
                        textStyle = TextStyle(fontFamily = HaiFonts.Display, fontWeight = FontWeight.Bold, fontSize = 28.sp,
                            letterSpacing = 6.sp, textAlign = TextAlign.Center, color = HaiColors.Schuim),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        enabled = !busy,
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            if (done) TextButton(onClick = onDismiss) { Text(tr("Klaar", "Done")) }
            else TextButton(onClick = { submit() }, enabled = !busy && QuickConnect.isComplete(code)) {
                Text(if (busy) tr("Bezig…", "Working…") else tr("Koppelen", "Link"))
            }
        },
        dismissButton = { if (!done) TextButton(onClick = onDismiss) { Text(tr("Annuleren", "Cancel")) } },
    )
}
