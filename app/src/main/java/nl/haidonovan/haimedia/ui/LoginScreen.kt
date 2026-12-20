package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import nl.haidonovan.haimedia.data.JellyfinRepository
import nl.haidonovan.haimedia.data.ServerConnect
import nl.haidonovan.haimedia.data.ProbedServer
import nl.haidonovan.haimedia.ui.welkom.FieldWidth
import nl.haidonovan.haimedia.ui.welkom.ServerHeader
import nl.haidonovan.haimedia.ui.welkom.ServerStep
import nl.haidonovan.haimedia.ui.welkom.WelcomeFrame
import nl.haidonovan.haimedia.ui.welkom.WelcomeIntro
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.rememberSaveable

private enum class LoginStep { WELCOME, SERVER, CREDENTIALS, QUICK_CONNECT }

/**
 * Welkom → server kiezen (gevonden op het netwerk of adres) → wachtwoord of Quick Connect. Ook na uitloggen
 * kom je hier (welkom), met het laatste serveradres alvast ingevuld. "Probeer de demoserver" logt meteen in op
 * de openbare demo van Jellyfin.
 */
@Composable
fun LoginScreen(repo: JellyfinRepository) {
    var step by rememberSaveable { mutableStateOf(LoginStep.WELCOME) }
    var server by remember { mutableStateOf<ProbedServer?>(null) }
    var lastAddress by rememberSaveable { mutableStateOf("") }
    var demoBusy by remember { mutableStateOf(false) }
    var demoError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val seerr = (androidx.compose.ui.platform.LocalContext.current.applicationContext as nl.haidonovan.haimedia.HaiMediaApp).seerr
    LaunchedEffect(Unit) { if (lastAddress.isEmpty()) lastAddress = repo.lastServer().orEmpty() }

    // Server weg (bv. na een proces-herstart midden in de flow) = terug naar serverkeuze
    val current = server
    if ((step == LoginStep.CREDENTIALS || step == LoginStep.QUICK_CONNECT) && current == null) step = LoginStep.SERVER

    BackHandler(enabled = step != LoginStep.WELCOME) {
        step = when (step) {
            LoginStep.QUICK_CONNECT -> LoginStep.CREDENTIALS
            LoginStep.CREDENTIALS -> LoginStep.SERVER
            else -> LoginStep.WELCOME
        }
    }

    when (step) {
        LoginStep.WELCOME -> WelcomeIntro(
            onConnect = { demoError = null; step = LoginStep.SERVER },
            onDemo = {
                if (!demoBusy) {
                    demoBusy = true; demoError = null
                    scope.launch {
                        runCatching { repo.login(ServerConnect.DEMO_URL, ServerConnect.DEMO_USER, "") }
                            .onSuccess { s -> seerr.afterLogin(s.serverUrl, null, null) }
                            .onFailure {
                                if (it is kotlinx.coroutines.CancellationException) throw it
                                android.util.Log.w("HaiMedia", "Demo-login mislukt: ${it.javaClass.simpleName}")
                                demoError = ServerConnect.loginErrorText(it)
                            }
                        demoBusy = false
                    }
                }
            },
            demoBusy = demoBusy, demoError = demoError,
        )
        LoginStep.SERVER -> ServerStep(
            repo, lastAddress,
            onServer = { info -> server = info; lastAddress = info.url; step = LoginStep.CREDENTIALS },
            onBack = { step = LoginStep.WELCOME },
        )
        LoginStep.CREDENTIALS -> if (current != null) CredentialsStep(
            repo, current,
            onChangeServer = { step = LoginStep.SERVER },
            onQuickConnect = { step = LoginStep.QUICK_CONNECT },
            onLoggedIn = { url, user, pass -> seerr.afterLogin(url, user, pass) },
        )
        LoginStep.QUICK_CONNECT -> if (current != null) QuickConnectLogin(
            repo, current.url,
            onCancel = { step = LoginStep.CREDENTIALS },
            onLoggedIn = { url -> seerr.afterLogin(url, null, null) },
        )
    }
}

/** Stap 3: gebruikersnaam + wachtwoord voor de gekozen server; Quick Connect als de server het aanbiedt. */
@Composable
private fun CredentialsStep(
    repo: JellyfinRepository,
    server: ProbedServer,
    onChangeServer: () -> Unit,
    onQuickConnect: () -> Unit,
    onLoggedIn: (url: String, user: String, pass: String) -> Unit,
) {
    var user by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var quickConnect by remember(server.url) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(server.url) { quickConnect = repo.quickConnectEnabled(server.url) }

    fun submit() {
        if (busy || user.isBlank()) return
        busy = true; error = null
        scope.launch {
            runCatching { repo.login(server.url, user.trim(), pass) }
                // Wachtwoord staat nu nog in het geheugen: meteen ook Jellyseerr koppelen (alleen de cookie wordt bewaard)
                .onSuccess { s -> onLoggedIn(s.serverUrl, user.trim(), pass) }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    android.util.Log.w("HaiMedia", "Inloggen mislukt: ${it.javaClass.simpleName}")
                    error = ServerConnect.loginErrorText(it)
                }
            busy = false
        }
    }

    WelcomeFrame {
        nl.haidonovan.haimedia.ui.home.Wordmark()
        Text(tr("Log in met je account op deze server", "Sign in with your account on this server"), style = MaterialTheme.typography.bodyLarge, color = HaiColors.Nevel)
        ServerHeader(server, onChangeServer)
        nl.haidonovan.haimedia.ui.HaiTextField(user, { user = it; error = null }, FieldWidth, label = { Text(tr("Gebruikersnaam", "Username")) }, singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next))
        nl.haidonovan.haimedia.ui.HaiTextField(pass, { pass = it; error = null }, FieldWidth, label = { Text(tr("Wachtwoord", "Password")) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            supportingText = { Text(tr("Leeg laten als je account geen wachtwoord heeft.", "Leave empty if your account has no password.")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = FieldWidth) }
        Button(onClick = { submit() }, enabled = !busy && user.isNotBlank()) {
            if (busy) CircularProgressIndicator(Modifier.padding(end = 8.dp).size(18.dp), strokeWidth = 2.dp)
            Text(tr("Inloggen", "Sign in"))
        }
        if (quickConnect) {
            PillButton(tr("Inloggen met Quick Connect", "Sign in with Quick Connect"), { error = null; onQuickConnect() }, enabled = !busy, style = PillStyle.Tonal)
        }
    }
}

/**
 * Inloggen met Quick Connect: toont een code van zes cijfers die je op een apparaat waar je al bent
 * ingelogd invoert. Vraagt elke 3 s of de code is goedgekeurd; dan wordt de sessie bewaard zoals bij
 * een wachtwoord (de app gaat vanzelf naar Home). Verlopen code → automatisch een nieuwe.
 * Jellyseerr wordt hier niet gekoppeld (geen wachtwoord); dat kan later via Zoek/Ik → "Koppel Jellyseerr".
 */
@Composable
private fun QuickConnectLogin(repo: JellyfinRepository, url: String, onCancel: () -> Unit, onLoggedIn: (String) -> Unit) {
    var code by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableStateOf(0) }
    LaunchedEffect(attempt) {
        error = null
        while (true) {
            val req = runCatching { repo.quickConnectInitiate(url) }.getOrElse {
                android.util.Log.w("HaiMedia", "Quick Connect starten mislukt", it)
                error = nl.haidonovan.haimedia.data.QuickConnect.loginError(
                    (it as? org.jellyfin.sdk.api.client.exception.InvalidStatusException)?.status)
                code = null
                return@LaunchedEffect
            }
            code = req.code
            var expired = false
            while (!expired) {
                delay(nl.haidonovan.haimedia.data.QuickConnect.POLL_MS)
                val res = runCatching { repo.quickConnectState(url, req.secret) }
                    .onFailure { android.util.Log.w("HaiMedia", "Quick Connect-status mislukt", it) }
                if (res.isFailure) continue // netwerkhik: gewoon opnieuw proberen
                val st = res.getOrNull()
                when {
                    st == null -> { expired = true; note = tr("De code was verlopen. Hier is een nieuwe.", "The code expired. Here's a new one.") }
                    st.authenticated -> {
                        note = tr("Goedgekeurd, bezig met inloggen…", "Approved, signing in…")
                        runCatching { repo.loginWithQuickConnect(url, req.secret) }
                            .onSuccess { onLoggedIn(it.serverUrl) }
                            .onFailure {
                                android.util.Log.w("HaiMedia", "Quick Connect inloggen mislukt", it)
                                error = nl.haidonovan.haimedia.data.QuickConnect.loginError(
                                    (it as? org.jellyfin.sdk.api.client.exception.InvalidStatusException)?.status)
                                code = null
                            }
                        // Gelukt: de sessie is bewaard en dit scherm verdwijnt vanzelf.
                        return@LaunchedEffect
                    }
                }
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = HaiColors.Abyss) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Text("Quick Connect", style = MaterialTheme.typography.titleLarge, color = HaiColors.Nevel)
            val c = code
            if (c != null) {
                Text(
                    nl.haidonovan.haimedia.data.QuickConnect.display(c),
                    style = androidx.compose.ui.text.TextStyle(
                        fontFamily = HaiFonts.Display, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                        fontSize = 56.sp, letterSpacing = 4.sp, color = HaiColors.Biolicht,
                    ),
                )
            } else if (error == null) {
                CircularProgressIndicator(Modifier.size(32.dp), color = HaiColors.Biolicht, strokeWidth = 3.dp)
            }
            Text(
                tr("Open de server in je browser of in Hai Media op een apparaat waar je al bent ingelogd → Quick Connect → voer deze code in.", "Open the server in your browser, or Hai Media on a device where you're already signed in → Quick Connect → enter this code."),
                style = MaterialTheme.typography.bodyLarge, color = HaiColors.Schuim,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.widthIn(max = 480.dp),
            )
            Text(url.removePrefix("https://").removePrefix("http://"), style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
            if (c != null && error == null) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = HaiColors.Nevel, strokeWidth = 2.dp)
                    Text(note ?: tr("Wachten op goedkeuring…", "Waiting for approval…"), style = MaterialTheme.typography.bodyMedium, color = HaiColors.Nevel,
                        modifier = Modifier.padding(start = 10.dp))
                }
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                PillButton(tr("Opnieuw", "Retry"), { attempt++ }, style = PillStyle.Accent)
            }
            PillButton(tr("Annuleren", "Cancel"), onCancel, style = PillStyle.Tonal)
        }
    }
}
