package nl.haidonovan.haimedia.ui.welkom

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import nl.haidonovan.haimedia.data.DiscoveredServer
import nl.haidonovan.haimedia.data.JellyfinRepository
import nl.haidonovan.haimedia.data.ServerConnect
import nl.haidonovan.haimedia.data.ProbedServer
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.PillButton
import nl.haidonovan.haimedia.ui.PillStyle
import nl.haidonovan.haimedia.ui.focusRing
import nl.haidonovan.haimedia.ui.tvAutoFocus

/** Gedeeld frame voor alle welkom-/loginstappen: donkere achtergrond, gecentreerd, scrollt mee met het toetsenbord. */
@Composable
internal fun WelcomeFrame(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize(), color = HaiColors.Abyss) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp).tvAutoFocus(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            content = content,
        )
    }
}

// widthIn before fillMaxWidth: the other way round the maximum is ignored (fields went edge to edge on TV)
internal val FieldWidth = Modifier.widthIn(max = 480.dp).fillMaxWidth()

/**
 * Stap 1: welkom. App-naam, één zin, "Verbinden met je Jellyfin-server" en de openbare demoserver
 * (duidelijk gelabeld: niet je eigen server; ook nodig voor de Play-review).
 */
@Composable
fun WelcomeIntro(onConnect: () -> Unit, onDemo: () -> Unit, demoBusy: Boolean, demoError: String?) {
    WelcomeFrame {
        nl.haidonovan.haimedia.ui.home.Wordmark()
        nl.haidonovan.haimedia.ui.diepte.Waterline(0.35f, Modifier.widthIn(max = 220.dp), height = 14.dp, showFin = true)
        Text(
            tr("Films en series van je mediaserver, zo direct mogelijk afgespeeld.",
                "Movies and shows from your media server, played as directly as possible."),
            style = MaterialTheme.typography.bodyLarge, color = HaiColors.Schuim, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Spacer(Modifier.height(12.dp))
        PillButton(tr("Verbinden met een server", "Connect to a server"), onConnect,
            icon = Icons.Filled.Dns, style = PillStyle.Accent, enabled = !demoBusy)
        Spacer(Modifier.height(20.dp))
        Text(tr("Eerst even rondkijken?", "Just looking around?"), style = MaterialTheme.typography.labelLarge, color = HaiColors.Nevel)
        Row(verticalAlignment = Alignment.CenterVertically) {
            PillButton(tr("Probeer de demoserver", "Try the demo server"), onDemo, style = PillStyle.Tonal, enabled = !demoBusy)
            if (demoBusy) CircularProgressIndicator(Modifier.padding(start = 12.dp).size(18.dp), color = HaiColors.Biolicht, strokeWidth = 2.dp)
        }
        Text(
            tr("Een openbare demoserver met een paar vrije films. Iedereen gebruikt hetzelfde demo-account.",
                "A public demo server with a few free movies. Everyone shares the same demo account."),
            style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        demoError?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 480.dp)) }
    }
}

/**
 * Stap 2: server kiezen. Zoekt op het lokale netwerk (Jellyfin-UDP op poort 7359) en toont wat antwoordt;
 * daaronder een adresveld (https/http/:8096 wordt zelf geprobeerd). Pas na een geslaagde check (bereikbaar,
 * Jellyfin, versie ≥ 10.10) gaat het door naar [onServer].
 */
@Composable
fun ServerStep(repo: JellyfinRepository, initialAddress: String, onServer: (ProbedServer) -> Unit, onBack: () -> Unit) {
    var address by remember { mutableStateOf(initialAddress) }
    var busy by remember { mutableStateOf<String?>(null) } // adres dat nu gecontroleerd wordt
    var error by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf(emptyList<DiscoveredServer>()) }
    var searching by remember { mutableStateOf(true) }
    var round by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(round) {
        searching = true
        runCatching { repo.discoverServers().collect { s -> found = ServerConnect.mergeDiscovered(found, s) } }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; android.util.Log.i("HaiMedia", "Zoeken op het netwerk mislukt: ${it.javaClass.simpleName}") }
        searching = false
    }

    fun connect(input: String) {
        if (busy != null || input.isBlank()) return
        busy = input; error = null
        scope.launch {
            runCatching { repo.probeServer(input) }
                .onSuccess { onServer(it) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = ServerConnect.loginErrorText(it) }
            busy = null
        }
    }

    WelcomeFrame {
        Text(tr("Kies je server", "Choose your server"), style = MaterialTheme.typography.headlineSmall, color = HaiColors.Schuim)

        // Gevonden op dit netwerk
        Row(FieldWidth, verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Wifi, null, tint = HaiColors.Nevel, modifier = Modifier.size(18.dp))
            Text(tr("Op dit netwerk", "On this network"), style = MaterialTheme.typography.labelLarge, color = HaiColors.Nevel,
                modifier = Modifier.padding(start = 8.dp).weight(1f))
            if (searching) CircularProgressIndicator(Modifier.size(16.dp), color = HaiColors.Nevel, strokeWidth = 2.dp)
            else IconButton(onClick = { found = emptyList(); round++ }) {
                Icon(Icons.Filled.Refresh, tr("Opnieuw zoeken", "Search again"), tint = HaiColors.Nevel)
            }
        }
        if (found.isEmpty()) {
            Text(
                if (searching) tr("Zoeken naar servers op dit netwerk…", "Looking for servers on this network…")
                else tr("Geen server gevonden op dit netwerk. Vul hieronder het adres in.", "No server found on this network. Enter the address below."),
                style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted, modifier = FieldWidth,
            )
        }
        found.forEach { s -> DiscoveredRow(s, busy == s.address, enabled = busy == null) { connect(s.address) } }

        Spacer(Modifier.height(8.dp))
        nl.haidonovan.haimedia.ui.HaiTextField(address, { address = it; error = null }, FieldWidth, label = { Text(tr("Serveradres", "Server address")) },
            placeholder = { Text(tr("media.voorbeeld.nl of 192.168.1.10:8096", "media.example.com or 192.168.1.10:8096")) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { connect(address) }))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = FieldWidth) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton(tr("Terug", "Back"), onBack, style = PillStyle.Tonal, enabled = busy == null)
            PillButton(tr("Verbinden", "Connect"), { connect(address) }, style = PillStyle.Accent, enabled = busy == null && address.isNotBlank())
            if (busy != null && busy == address) CircularProgressIndicator(Modifier.size(18.dp), color = HaiColors.Biolicht, strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun DiscoveredRow(s: DiscoveredServer, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    Surface(onClick = onClick, enabled = enabled, shape = shape, color = HaiColors.Diep, interactionSource = interaction,
        modifier = FieldWidth.focusRing(interaction, shape, 1.02f)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Dns, null, tint = HaiColors.Biolicht, modifier = Modifier.size(22.dp))
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(s.name, style = MaterialTheme.typography.titleMedium, color = HaiColors.Schuim)
                Text(s.address.removePrefix("http://").removePrefix("https://"), style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
            }
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = HaiColors.Biolicht, strokeWidth = 2.dp)
        }
    }
}

/** Kopje boven het inlogformulier: naam + adres van de gekozen server, met "Andere server". */
@Composable
fun ServerHeader(server: ProbedServer, onChange: () -> Unit) {
    Surface(shape = RoundedCornerShape(18.dp), color = HaiColors.Diep, modifier = FieldWidth) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Dns, null, tint = HaiColors.Biolicht, modifier = Modifier.size(22.dp))
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text(server.name ?: tr("Server", "Server"), style = MaterialTheme.typography.titleMedium, color = HaiColors.Schuim)
                Text(listOfNotNull(server.url.removePrefix("https://").removePrefix("http://"), server.version?.let { "Jellyfin $it" }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
            }
            androidx.compose.material3.TextButton(onClick = onChange) { Text(tr("Andere", "Change"), color = HaiColors.Getij) }
        }
    }
}
