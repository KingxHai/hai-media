package nl.haidonovan.haimedia.ui

import nl.haidonovan.haimedia.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import nl.haidonovan.haimedia.BuildConfig
import nl.haidonovan.haimedia.data.Session

/** "Ik": profiel + server, Mijn lijst, Logboek, apparaat koppelen, uitloggen. Instellingen via het tandwiel. */
@Composable
fun MeScreen(session: Session, shell: ShellData, nav: Nav, onLogout: () -> Unit) {
    val tv = LocalIsTv.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
    ) {
        PageTitle(tr("Ik", "Me"), trailing = {
            androidx.compose.material3.IconButton(onClick = { nav.settings() },
                modifier = Modifier.background(HaiColors.Diep2, androidx.compose.foundation.shape.CircleShape)) {
                Icon(Icons.Filled.Settings, tr("Instellingen", "Settings"), tint = HaiColors.Schuim)
            }
        })
        Column(Modifier.padding(horizontal = if (tv) 48.dp else 20.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // Profiel
            SettingsCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(shell.avatarUrl, shell.userName, 60.dp)
                    Column(Modifier.padding(start = 16.dp).weight(1f)) {
                        Text(shell.userName.ifBlank { session.userName }, style = MaterialTheme.typography.headlineSmall)
                        Text(listOfNotNull(shell.server?.name, shell.server?.version?.let { "Jellyfin $it" }).joinToString(" · ").ifBlank { "…" },
                            style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
                    }
                }
                Spacer(Modifier.height(10.dp))
                InfoRow(Icons.Filled.Dns, tr("Adres", "Address"), session.serverUrl)
            }
            SettingsCard {
                SettingsValueRow(tr("Mijn lijst", "My list"), tr("Favorieten →", "Favourites →")) { nav.favorites() }
                SettingsValueRow(tr("Logboek", "Logbook"), tr("Wat je keek →", "What you watched →")) { nav.logboek() }
                DownloadsMeRow(nav)
                SettingsValueRow(tr("Mijn aanvragen", "My requests"), tr("Jellyseerr →", "Jellyseerr →")) { nav.myRequests() }
            }
            // Alleen voor Jellyfin-beheerders
            if (shell.isAdmin) SettingsCard {
                SettingsValueRow(tr("Beheer", "Admin"), tr("Nu bezig · statistieken · server →", "Now playing · stats · server →")) { nav.admin() }
            }
            FeedbackSection(shell)
            QuickConnectSection()
            // TV: niet verder naar links dan de rijen in de kaarten, anders kiest D-pad links deze knop i.p.v. de rail
            PillButton(tr("Uitloggen", "Sign out"), onLogout, icon = Icons.AutoMirrored.Filled.Logout, style = PillStyle.Tonal,
                modifier = if (tv) Modifier.padding(start = 16.dp) else Modifier)
        }
    }
}

/** Ik → Downloads: aantal en wat er nog loopt. */
@Composable
private fun DownloadsMeRow(nav: Nav) {
    if (LocalIsTv.current) return // no downloads on TV
    val all by nl.haidonovan.haimedia.download.Downloads.entries.collectAsState()
    val active = all.count { it.isActive }
    val value = when {
        active > 0 -> tr("$active bezig →", "$active in progress →")
        all.isEmpty() -> tr("Offline kijken →", "Watch offline →")
        else -> "${all.size} →"
    }
    SettingsValueRow(tr("Downloads", "Downloads"), value) { nav.downloads() }
}

/** Instellingen (tandwiel bij "Ik"): weergave, afspelen, ondertitels, aanvragen, over. */
@Composable
fun SettingsPage(session: Session, nav: Nav) {
    val tv = LocalIsTv.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
    ) {
        PageTitle(tr("Instellingen", "Settings"))
        Column(Modifier.padding(horizontal = if (tv) 48.dp else 20.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionLabel(Icons.Filled.Tune, tr("Weergave", "Display"))
            SettingsCard {
                SettingsValueRow(tr("Startpagina", "Home page"), tr("Rijen kiezen →", "Choose rows →")) { nav.startpagina() }
            }
            LanguageSection()
            SpoilerSettingsSection()

            SectionLabel(Icons.Filled.PlayCircle, tr("Afspelen", "Playback"))
            PlaybackSettingsSection()

            if (!tv) {
                SectionLabel(Icons.Filled.Download, tr("Downloads", "Downloads"))
                nl.haidonovan.haimedia.ui.downloads.DownloadSettingsSection(onOpen = { nav.downloads() })
            }

            SectionLabel(Icons.Filled.Subtitles, tr("Ondertitels", "Subtitles"))
            SubtitleSettingsSection()

            SectionLabel(Icons.Filled.AddCircleOutline, tr("Aanvragen (Jellyseerr)", "Requests (Jellyseerr)"))
            nl.haidonovan.haimedia.ui.seerr.SeerrSettingsSection(session.userName, onMyRequests = { nav.myRequests() })

            if (!LocalIsTv.current) {
                SectionLabel(Icons.Filled.Notifications, tr("Meldingen", "Notifications"))
                SettingsCard { nl.haidonovan.haimedia.ui.announce.AnnounceNotifyRow() }
            }
            SectionLabel(Icons.Filled.Info, tr("Over", "About"))
            nl.haidonovan.haimedia.channel.Channel.UpdateSettings()   // alleen in "direct"
            SettingsCard {
                InfoRow(null, "Hai Media", tr("versie ${BuildConfig.VERSION_NAME} · Diepte", "version ${BuildConfig.VERSION_NAME} · Diepte"))
                InfoRow(null, tr("Licentie", "Licence"), "GPL-3.0")
                InfoRow(null, tr("Lettertypes", "Fonts"), "Bricolage Grotesque, Atkinson Hyperlegible Next & Mono (SIL OFL 1.1)")
                InfoRow(null, "Jellyfin SDK", "1.9.4")
                nl.haidonovan.haimedia.ui.licenses.LicensesRow()
                val ctx = androidx.compose.ui.platform.LocalContext.current
                fun open(uri: String) = runCatching {
                    ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                if (tv) {
                    // No mail app or browser on most TVs: show the addresses instead of dead links
                    InfoRow(null, tr("Hulp en contact", "Help and contact"), SUPPORT_EMAIL)
                    InfoRow(null, tr("Privacybeleid", "Privacy policy"), PRIVACY_URL.removePrefix("https://"))
                } else {
                    SettingsValueRow(tr("Hulp en contact", "Help and contact"), SUPPORT_EMAIL) {
                        open("mailto:$SUPPORT_EMAIL?subject=" + android.net.Uri.encode("Hai Media ${BuildConfig.VERSION_NAME}"))
                    }
                    SettingsValueRow(tr("Privacybeleid", "Privacy policy"), "haimedia.nl") { open(PRIVACY_URL) }
                }
            }
        }
    }
}

/** Contact en privacybeleid (ook in de Play Store-vermelding). */
const val SUPPORT_EMAIL = "support@haimedia.nl"
const val PRIVACY_URL = "https://haimedia.nl/privacy.html"

/**
 * Afspeelinstellingen (player/PlaybackPrefs.kt): standaardkwaliteit thuis en mobiel, passthrough,
 * originele taal. De speler kiest per start via ConnectivityManager welke standaard geldt.
 */
@Composable
fun PlaybackSettingsSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = androidx.compose.runtime.remember { nl.haidonovan.haimedia.player.PlaybackPrefs(context) }
    val settings by prefs.settings.collectAsState(initial = null)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // null = geen dialoog, false = thuis, true = mobiel
    var pick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Boolean?>(null) }
    val onMobile = androidx.compose.runtime.remember { nl.haidonovan.haimedia.player.Network.isOnMobileData(context) }
    var pickEngine by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var pickStill by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var pickBuffer by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    // Alleen tonen als het apparaat DV 8 kan maar geen DV 7 (zie player/DolbyVisionP7.kt)
    val dvToggle = androidx.compose.runtime.remember {
        runCatching { nl.haidonovan.haimedia.player.DolbyVisionP7.available(nl.haidonovan.haimedia.player.DeviceCapabilityProbe.dvDecoderProfiles()) }.getOrDefault(false)
    }
    val s = settings ?: return
    SettingsCard {
        val tv = LocalIsTv.current
        if (tv) {
            // TV: geen mobiele data, dus één standaardkwaliteit (de thuis-instelling)
            SettingsValueRow(tr("Standaardkwaliteit", "Default quality"), s.qualityWifi.fullLabel) { pick = false }
            Text(tr("In de speler kies je per keer een andere kwaliteit (Kwaliteit).", "In the player you can pick a different quality each time (Quality)."),
                style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
        } else {
            SettingsValueRow(tr("Standaardkwaliteit thuis (wifi)", "Default quality at home (Wi-Fi)"), s.qualityWifi.fullLabel) { pick = false }
            SettingsValueRow(tr("Standaardkwaliteit mobiel", "Default quality on mobile"), s.qualityMobile.fullLabel) { pick = true }
            Text(
                if (onMobile) tr("Nu op mobiele data. In de speler kies je per keer een andere kwaliteit (Kwaliteit).", "Now on mobile data. In the player you can pick a different quality each time (Quality).")
                else tr("Nu op wifi/ethernet. In de speler kies je per keer een andere kwaliteit (Kwaliteit).", "Now on Wi-Fi/ethernet. In the player you can pick a different quality each time (Quality)."),
                style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted,
            )
        }
        SettingsValueRow(tr("Speler", "Player"), s.engine.label) { pickEngine = true }
        SettingsValueRow("Buffer", s.buffer.label) { pickBuffer = true }
        if (tv) {
            val frPrefs = androidx.compose.runtime.remember { nl.haidonovan.haimedia.player.FrameRateMatch.Prefs(context) }
            val matchFps by frPrefs.enabled.collectAsState(initial = true)
            SettingsSwitchRow(tr("Beeldfrequentie aanpassen", "Match frame rate"),
                tr("Zet de tv op de verversing van de film (bv. 24 Hz) tegen haperen; het beeld kan bij de start even zwart worden",
                    "Switches the TV to the film's refresh rate (e.g. 24 Hz) to avoid judder; the picture may go black briefly at the start"), matchFps) {
                scope.launch { frPrefs.set(it) }
            }
        }
        SettingsSwitchRow("Audio-passthrough", tr("Dolby/DTS ongewijzigd naar receiver of tv (HDMI)", "Dolby/DTS sent unchanged to your receiver or TV (HDMI)"), s.passthrough) {
            scope.launch { prefs.setPassthrough(it) }
        }
        if (dvToggle) {
            SettingsSwitchRow(tr("Dolby Vision 7 omzetten naar 8.1", "Convert Dolby Vision 7 to 8.1"),
                tr("Speelt UHD Blu-ray-rips (DV profiel 7) direct af als Dolby Vision 8.1, zonder omzetten op de server. De verbeteringslaag valt weg.",
                    "Plays UHD Blu-ray rips (DV profile 7) directly as Dolby Vision 8.1, without converting on the server. The enhancement layer is dropped."), s.dv7To81) {
                scope.launch { prefs.setDv7To81(it) }
            }
        }
        SettingsSwitchRow(tr("Uitgebreide afspeelinfo", "Detailed playback info"),
            tr("Toon codecs, decoder en audio-uitvoer in de speler in plaats van alleen kwaliteit en direct/omgezet",
                "Show codecs, decoder and audio output in the player instead of just quality and direct/converted"), s.detailedSignal) {
            scope.launch { prefs.setDetailedSignal(it) }
        }
        SettingsSwitchRow(tr("Doorspelen op de achtergrond", "Keep playing in the background"), tr("Geluid loopt door als je de app verlaat (scherm uit speelt altijd door)", "Sound keeps playing when you leave the app (screen off always keeps playing)"), s.backgroundAudio) {
            scope.launch { prefs.setBackgroundAudio(it) }
        }
        SettingsValueRow(tr("Vraag of je nog kijkt", "Ask if you're still watching"), s.stillWatching.label) { pickStill = true }
        SettingsSwitchRow(tr("Originele taal voorkeur", "Prefer original language"), tr("Als de server geen taal instelt: audio in de originele taal", "If the server sets no language: audio in the original language"), s.preferOriginalLanguage) {
            scope.launch { prefs.setPreferOriginalLanguage(it) }
        }
        Text(tr("Geldt vanaf de volgende keer afspelen.", "Applies from the next time you play something."), style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
    }
    if (pickStill) {
        nl.haidonovan.haimedia.player.ui.ChoiceDialog(
            title = tr("Vraag of je nog kijkt", "Ask if you're still watching"),
            choices = nl.haidonovan.haimedia.player.osd.StillWatchingChoice.entries.map {
                nl.haidonovan.haimedia.player.ui.Choice(it, it.label, it.detail ?: tr("Altijd doorspelen naar de volgende aflevering", "Always continue to the next episode"))
            },
            selected = s.stillWatching,
            onPick = { c -> scope.launch { prefs.setStillWatching(c) } },
            onDismiss = { pickStill = false },
        )
    }
    if (pickBuffer) {
        nl.haidonovan.haimedia.player.ui.ChoiceDialog(
            title = "Buffer",
            choices = nl.haidonovan.haimedia.player.BufferChoice.entries.map { nl.haidonovan.haimedia.player.ui.Choice(it, it.label, it.detail) },
            selected = s.buffer,
            onPick = { c -> scope.launch { prefs.setBuffer(c) } },
            onDismiss = { pickBuffer = false },
        )
    }
    if (pickEngine) {
        nl.haidonovan.haimedia.player.ui.ChoiceDialog(
            title = tr("Speler", "Player"),
            choices = nl.haidonovan.haimedia.player.EngineChoice.entries.map { nl.haidonovan.haimedia.player.ui.Choice(it, it.label, it.detail) },
            selected = s.engine,
            onPick = { c -> scope.launch { prefs.setEngine(c) } },
            onDismiss = { pickEngine = false },
        )
    }
    pick?.let { mobile ->
        nl.haidonovan.haimedia.player.ui.ChoiceDialog(
            title = if (mobile) tr("Standaardkwaliteit mobiel", "Default quality on mobile") else tr("Standaardkwaliteit thuis", "Default quality at home"),
            choices = nl.haidonovan.haimedia.player.Quality.entries.map { nl.haidonovan.haimedia.player.ui.Choice(it, it.label, it.detail(showData = mobile)) },
            selected = if (mobile) s.qualityMobile else s.qualityWifi,
            onPick = { q -> scope.launch { prefs.setQuality(mobile, q) } },
            onDismiss = { pick = null },
        )
    }
}

/** Ik → Geen spoilers (zie [Spoilers]). */
@Composable
fun SpoilerSettingsSection() {
    SettingsCard {
        SettingsSwitchRow(
            tr("Geen spoilers", "No spoilers"),
            if (LocalIsTv.current) tr("Onbekeken afleveringen: beeld vaag, titel en samenvatting verborgen. Tonen kan per serie met \"Tonen\" op de seriepagina.",
                "Unwatched episodes: blurred image, title and summary hidden. Show a series with \"Show\" on its page.")
            else tr("Onbekeken afleveringen: beeld vaag, titel en samenvatting verborgen. Tik op het oogje om er één te tonen.",
                "Unwatched episodes: blurred image, title and summary hidden. Tap the eye to show one."),
            Spoilers.enabled,
        ) { Spoilers.update(it) }
    }
}

@Composable
internal fun SettingsValueRow(title: String, value: String, onClick: () -> Unit) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(onClick = onClick, color = androidx.compose.ui.graphics.Color.Transparent, shape = RoundedCornerShape(14.dp),
        interactionSource = interaction, modifier = Modifier.focusRing(interaction, RoundedCornerShape(14.dp), 1.02f)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f))
            Text(value, color = HaiColors.Biolicht, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun SettingsSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Surface(onClick = { onChange(!checked) }, color = androidx.compose.ui.graphics.Color.Transparent, shape = RoundedCornerShape(14.dp),
        interactionSource = interaction, modifier = Modifier.focusRing(interaction, RoundedCornerShape(14.dp), 1.02f)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
            }
            androidx.compose.material3.Switch(checked = checked, onCheckedChange = null)
        }
    }
}

/**
 * Ondertitels (player/SubtitlePrefs.kt): taal en wanneer tonen (anders zoals op de server), grootte en stijl
 * met live voorbeeld. De speler past grootte/stijl live toe; taal en modus gelden bij de volgende start.
 */
@Composable
fun SubtitleSettingsSection() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = androidx.compose.runtime.remember { nl.haidonovan.haimedia.player.SubtitlePrefs(context) }
    val settings by prefs.settings.collectAsState(initial = null)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var dialog by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val s = settings ?: return
    val rules = nl.haidonovan.haimedia.player.SubtitleRules
    val server = tr("Zoals op de server", "As on the server")
    SettingsCard {
        nl.haidonovan.haimedia.player.ui.SubtitlePreview(s, Modifier.padding(bottom = 6.dp))
        SettingsValueRow(tr("Voorkeurstaal", "Preferred language"), rules.languageName(s.language) ?: server) { dialog = "taal" }
        SettingsValueRow(tr("Wanneer tonen", "When to show"), s.mode?.label ?: server) { dialog = "modus" }
        SettingsSwitchRow(tr("Gebruik systeeminstellingen", "Use system settings"), tr("Stijl en grootte uit Android (Toegankelijkheid → Ondertiteling)", "Style and size from Android (Accessibility → Captions)"), s.useSystemStyle) {
            scope.launch { prefs.setUseSystemStyle(it) }
        }
        if (!s.useSystemStyle) {
            SettingsValueRow(tr("Grootte", "Size"), s.size.label) { dialog = "grootte" }
            SettingsValueRow(tr("Tekstkleur", "Text colour"), s.color.label) { dialog = "kleur" }
            SettingsValueRow(tr("Achtergrond", "Background"), s.background.label) { dialog = "achtergrond" }
        }
        Text(tr("ASS-ondertitels houden hun eigen opmaak; alleen de grootte schaalt mee.", "ASS subtitles keep their own styling; only the size scales."), style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
    }
    val close = { dialog = null }
    when (dialog) {
        "taal" -> nl.haidonovan.haimedia.player.ui.ChoiceDialog(
            tr("Voorkeurstaal ondertitels", "Preferred subtitle language"),
            listOf(nl.haidonovan.haimedia.player.ui.Choice<String?>(null, server, tr("Taal uit je Jellyfin-profiel; anders Nederlands, dan Engels", "Language from your Jellyfin profile; otherwise Dutch, then English"))) +
                rules.LANGUAGES.map { (code, name) -> nl.haidonovan.haimedia.player.ui.Choice<String?>(code, name) },
            s.language, { code -> scope.launch { prefs.setLanguage(code) } }, close,
        )
        "modus" -> nl.haidonovan.haimedia.player.ui.ChoiceDialog(
            tr("Wanneer tonen", "When to show"),
            listOf(nl.haidonovan.haimedia.player.ui.Choice<nl.haidonovan.haimedia.player.SubtitleMode?>(null, server, tr("Instelling uit je Jellyfin-profiel", "Setting from your Jellyfin profile"))) +
                nl.haidonovan.haimedia.player.SubtitleMode.entries.map { nl.haidonovan.haimedia.player.ui.Choice<nl.haidonovan.haimedia.player.SubtitleMode?>(it, it.label, it.detail) },
            s.mode, { m -> scope.launch { prefs.setMode(m) } }, close,
        )
        "grootte" -> nl.haidonovan.haimedia.player.ui.ChoiceDialog(
            tr("Grootte", "Size"), nl.haidonovan.haimedia.player.SubtitleSize.entries.map { nl.haidonovan.haimedia.player.ui.Choice(it, it.label, "${(it.scale * 100).toInt()} %") },
            s.size, { v -> scope.launch { prefs.setSize(v) } }, close,
        )
        "kleur" -> nl.haidonovan.haimedia.player.ui.ChoiceDialog(
            tr("Tekstkleur", "Text colour"), nl.haidonovan.haimedia.player.SubtitleColor.entries.map { nl.haidonovan.haimedia.player.ui.Choice(it, it.label) },
            s.color, { v -> scope.launch { prefs.setColor(v) } }, close,
        )
        "achtergrond" -> nl.haidonovan.haimedia.player.ui.ChoiceDialog(
            tr("Achtergrond", "Background"), nl.haidonovan.haimedia.player.SubtitleBackground.entries.map { nl.haidonovan.haimedia.player.ui.Choice(it, it.label) },
            s.background, { v -> scope.launch { prefs.setBackground(v) } }, close,
        )
    }
}

@Composable
fun SettingsCard(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = HaiColors.Diep, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@Composable
internal fun SectionLabel(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = HaiColors.Biolicht)
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun InfoRow(icon: ImageVector?, label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = HaiColors.TextMuted) else Spacer(Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = HaiColors.TextMuted, modifier = Modifier.padding(start = 12.dp).weight(0.4f))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
    }
}

@Composable
private fun PlaceholderRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = HaiColors.TextMuted)
    }
}

/** Taal van de app: volgt de telefoon, tenzij je hier iets kiest. */
@Composable
fun LanguageSection() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var pick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val mode = nl.haidonovan.haimedia.i18n.I18n.mode
    SettingsCard {
        SettingsValueRow(tr("Taal", "Language"), nl.haidonovan.haimedia.i18n.I18n.label(mode)) { pick = true }
    }
    if (pick) nl.haidonovan.haimedia.player.ui.ChoiceDialog(
        title = tr("Taal", "Language"),
        choices = nl.haidonovan.haimedia.i18n.AppLanguage.entries.map {
            nl.haidonovan.haimedia.player.ui.Choice(it, nl.haidonovan.haimedia.i18n.I18n.label(it))
        },
        selected = mode,
        onPick = { v ->
            if (v != mode) {
                nl.haidonovan.haimedia.i18n.I18n.set(ctx, v)
                // Alles opnieuw opbouwen in de nieuwe taal (ook schermen die hun tekst al hadden klaargezet)
                ctx.startActivity(android.content.Intent(ctx, nl.haidonovan.haimedia.MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
        },
        onDismiss = { pick = false },
    )
}

/**
 * Ik → Feedback: een mail met de app-, toestel- en serverversie al ingevuld, of een melding op GitHub (de broncode is
 * openbaar). Op TV (meestal geen mail-app of browser) een venster met beide adressen om op een ander toestel te gebruiken.
 */
@Composable
private fun FeedbackSection(shell: ShellData) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tv = LocalIsTv.current
    var showTv by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val issues = BuildConfig.SOURCE_URL.trimEnd('/') + "/issues"
    fun open(uri: String) = runCatching {
        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
    val info = feedbackInfo(tv, shell.server?.version)
    SettingsCard {
        SettingsValueRow(tr("Feedback sturen", "Send feedback"), tr("Mail →", "Email →")) {
            if (tv) showTv = true
            else if (!open("mailto:$SUPPORT_EMAIL?subject=" + android.net.Uri.encode("Hai Media ${BuildConfig.VERSION_NAME}: feedback") +
                    "&body=" + android.net.Uri.encode("\n\n\n---\n$info"))) showTv = true
        }
        SettingsValueRow(tr("Probleem of wens melden", "Report a problem or idea"), "GitHub →") {
            if (tv || !open(issues)) showTv = true
        }
        Text(tr("Wat kan beter, wat werkt niet, wat mis je? Elke reactie wordt gelezen.", "What could be better, what doesn't work, what are you missing? Every message gets read."),
            style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
    }
    if (showTv) androidx.compose.material3.AlertDialog(
        onDismissRequest = { showTv = false },
        title = { Text(tr("Feedback sturen", "Send feedback")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Mail naar", "Email"), style = MaterialTheme.typography.labelMedium, color = HaiColors.Nevel)
                Text(SUPPORT_EMAIL, style = MaterialTheme.typography.titleMedium)
                Text(tr("of meld het op GitHub", "or report it on GitHub"), style = MaterialTheme.typography.labelMedium, color = HaiColors.Nevel)
                Text(issues.removePrefix("https://"), style = MaterialTheme.typography.titleMedium)
                Text(tr("Zet dit erbij:", "Please include:"), style = MaterialTheme.typography.labelMedium, color = HaiColors.Nevel)
                Text(info, style = MaterialTheme.typography.bodySmall, color = HaiColors.TextMuted)
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { showTv = false }) { Text(tr("Sluiten", "Close")) } },
    )
}

/** De regels onder een feedbackmail (getest): app, kanaal, toestel, Android en Jellyfin-versie. Geen gebruikersnaam of serveradres. */
internal fun feedbackInfo(tv: Boolean, serverVersion: String?, model: String = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                          androidVersion: String = "${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})"): String =
    listOfNotNull(
        "Hai Media ${BuildConfig.VERSION_NAME} (${nl.haidonovan.haimedia.channel.Channel.NAME})",
        "${if (tv) "TV" else tr("Telefoon/tablet", "Phone/tablet")}: $model",
        "Android $androidVersion",
        serverVersion?.let { "Jellyfin $it" },
    ).joinToString("\n")
