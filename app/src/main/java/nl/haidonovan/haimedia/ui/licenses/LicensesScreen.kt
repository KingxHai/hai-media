package nl.haidonovan.haimedia.ui.licenses

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import nl.haidonovan.haimedia.BuildConfig
import nl.haidonovan.haimedia.i18n.tr
import nl.haidonovan.haimedia.ui.HaiColors
import nl.haidonovan.haimedia.ui.SettingsCard
import nl.haidonovan.haimedia.ui.SettingsValueRow
import org.json.JSONObject

/**
 * Ik → Over → Open-sourcelicenties. Handmatig bijgehouden lijst in assets/licenses/libraries.json met de
 * volledige licentieteksten ernaast (geen Google oss-licenses-plugin). Hai Media zelf is GPL-3.0; de broncode
 * staat op BuildConfig.SOURCE_URL.
 */
data class Library(
    val name: String, val version: String, val by: String, val license: String, val url: String,
    val noteNl: String?, val noteEn: String?,
)
data class LicenseText(val id: String, val name: String, val file: String)
data class LicenseCatalog(val libraries: List<Library>, val licenses: Map<String, LicenseText>)

object Licenses {
    const val DIR = "licenses"

    /** Pure parser (los te testen). */
    fun parse(json: String): LicenseCatalog {
        val o = JSONObject(json)
        val lic = o.getJSONObject("licenses").let { l ->
            l.keys().asSequence().associateWith { id -> l.getJSONObject(id).let { LicenseText(id, it.getString("name"), it.getString("file")) } }
        }
        val libs = o.getJSONArray("libraries").let { a ->
            List(a.length()) { i ->
                val x = a.getJSONObject(i)
                Library(
                    name = x.getString("name"), version = x.optString("version"), by = x.optString("by"),
                    license = x.getString("license"), url = x.optString("url"),
                    noteNl = x.optString("note_nl").takeIf { it.isNotBlank() }, noteEn = x.optString("note_en").takeIf { it.isNotBlank() },
                )
            }
        }
        return LicenseCatalog(libs, lic)
    }

    fun load(ctx: Context): LicenseCatalog =
        parse(ctx.assets.open("$DIR/libraries.json").bufferedReader().use { it.readText() })

    fun text(ctx: Context, l: LicenseText): String =
        runCatching { ctx.assets.open("$DIR/${l.file}").bufferedReader().use { it.readText() } }.getOrElse { l.name }
}

/** Rij voor in de "Over"-kaart; opent het licentiescherm. */
@Composable
fun LicensesRow() {
    var open by remember { mutableStateOf(false) }
    SettingsValueRow(tr("Open-sourcelicenties", "Open source licences"), "→") { open = true }
    if (open) LicensesDialog { open = false }
}

@Composable
fun LicensesDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val catalog = remember { runCatching { Licenses.load(ctx) }.getOrNull() }
    var shown by remember { mutableStateOf<LicenseText?>(null) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = HaiColors.Abyss) {
            val current = shown
            if (current != null) {
                BackHandler { shown = null }
                LicenseTextView(current) { shown = null }
            } else {
                LibraryList(catalog, onOpenLicense = { shown = it }, onClose = onClose)
            }
        }
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Terug", "Back")) }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun LibraryList(catalog: LicenseCatalog?, onOpenLicense: (LicenseText) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(tr("Open-sourcelicenties", "Open source licences"), onClose)
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SettingsCard {
                    Text(
                        tr("Hai Media is vrije software onder de GNU General Public License v3.0. Je mag hem gebruiken, bestuderen, delen en aanpassen onder de voorwaarden van die licentie.",
                            "Hai Media is free software under the GNU General Public License v3.0. You may use, study, share and change it under the terms of that licence."),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    SettingsValueRow(tr("Broncode", "Source code"), BuildConfig.SOURCE_URL.removePrefix("https://")) { openUrl(ctx, BuildConfig.SOURCE_URL) }
                    catalog?.licenses?.get("GPL-3.0")?.let { gpl ->
                        SettingsValueRow(tr("Volledige licentietekst", "Full licence text"), "GPL-3.0 →") { onOpenLicense(gpl) }
                    }
                }
            }
            if (catalog == null) {
                item { Text(tr("Kan de lijst niet laden.", "Can't load the list."), color = MaterialTheme.colorScheme.error) }
            } else {
                item {
                    Text(tr("Gebruikt in deze app", "Used in this app"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                }
                items(catalog.libraries.distinctBy { it.name }, key = { it.name }) { lib ->
                    LibraryCard(lib, catalog.licenses[lib.license], onOpenLicense)
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun LibraryCard(lib: Library, license: LicenseText?, onOpenLicense: (LicenseText) -> Unit) {
    val ctx = LocalContext.current
    SettingsCard {
        Text(lib.name + if (lib.version.isNotBlank()) "  ${lib.version}" else "", style = MaterialTheme.typography.titleSmall)
        if (lib.by.isNotBlank()) Text(lib.by, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel)
        val note = tr(lib.noteNl ?: lib.noteEn ?: "", lib.noteEn ?: lib.noteNl ?: "")
        if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall, color = HaiColors.Nevel, modifier = Modifier.padding(top = 2.dp))
        if (license != null) SettingsValueRow(license.name, tr("Lees →", "Read →")) { onOpenLicense(license) }
        if (lib.url.isNotBlank()) SettingsValueRow(tr("Website", "Website"), lib.url.removePrefix("https://").removeSuffix("/")) { openUrl(ctx, lib.url) }
    }
}

@Composable
private fun LicenseTextView(l: LicenseText, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val lines = remember(l) { Licenses.text(ctx, l).split("\n") }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(l.name, onBack)
        // Per regel in een LazyColumn: de GPL is ~35 kB, één Text daarvan scrolt traag
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            items(lines.chunked(LINE_CHUNK)) { chunk ->
                Column(Modifier.widthIn(max = 760.dp)) {
                    chunk.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, color = HaiColors.Schuim) }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

private const val LINE_CHUNK = 40

private fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        // TVs often have no browser: say so instead of doing nothing (the address is on screen)
        .onFailure { android.widget.Toast.makeText(ctx, tr("Geen browser op dit apparaat", "No browser on this device"), android.widget.Toast.LENGTH_SHORT).show() }
}
