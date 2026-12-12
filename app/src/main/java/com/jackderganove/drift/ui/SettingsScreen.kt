package com.jackderganove.drift.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jackderganove.drift.BuildConfig
import com.jackderganove.drift.data.Settings
import com.jackderganove.drift.data.ThemeMode
import com.jackderganove.drift.engine.UboStatus
import com.jackderganove.drift.model.AUTO_ARCHIVE_CHOICES
import com.jackderganove.drift.search.Bang
import com.jackderganove.drift.search.BuiltInBangs
import com.jackderganove.drift.search.SearchEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsActions(
    val setEngine: (String) -> Unit,
    val setTheme: (ThemeMode) -> Unit,
    val setMaterialYou: (Boolean) -> Unit,
    val addBang: (Bang) -> Unit,
    val removeBang: (String) -> Unit,
    val openUblock: () -> Unit,
    val reinstallUblock: () -> Unit,
    val export: (android.net.Uri) -> Unit,
    val import: (android.net.Uri, replace: Boolean) -> Unit,
    val setAutoArchive: (Int?) -> Unit,
    val close: () -> Unit,
)

@Composable
fun SettingsScreen(settings: Settings, ubo: UboStatus, actions: SettingsActions) {
    val colors = MaterialTheme.colorScheme
    var addBang by remember { mutableStateOf(false) }
    var showBuiltIn by remember { mutableStateOf(false) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(actions.export)
    }
    var importUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> importUri = uri }

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding(),
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions.close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zurück") }
            Text("Einstellungen", style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section("Suchmaschine") {
                SearchEngine.builtIn.forEach { engine ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { actions.setEngine(engine.id) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = settings.searchEngineId == engine.id, onClick = { actions.setEngine(engine.id) })
                        Text(engine.name, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }

            Section("!Bangs") {
                Text(
                    "Bangs werden direkt auf dem Gerät aufgelöst – ohne Anfrage an einen Server. " +
                        "Schreibe z. B. „!yt lofi“ oder „lofi !yt“.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                TextButton(onClick = { showBuiltIn = !showBuiltIn }) {
                    Text(if (showBuiltIn) "Eingebaute ausblenden" else "${BuiltInBangs.all.size} eingebaute Bangs anzeigen")
                }
                if (showBuiltIn) {
                    BuiltInBangs.all.forEach { b -> BangRow(b, onDelete = null) }
                }
                if (settings.customBangs.isNotEmpty()) {
                    Text("Eigene", style = MaterialTheme.typography.labelLarge, color = colors.primary, modifier = Modifier.padding(top = 8.dp))
                    settings.customBangs.forEach { b -> BangRow(b, onDelete = { actions.removeBang(b.trigger) }) }
                }
                TextButton(onClick = { addBang = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Eigenen Bang hinzufügen")
                }
            }

            Section("Darstellung") {
                val modes = listOf(ThemeMode.DARK to "Dunkel", ThemeMode.LIGHT to "Hell", ThemeMode.SYSTEM to "System")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { i, (mode, label) ->
                        SegmentedButton(
                            selected = settings.themeMode == mode,
                            onClick = { actions.setTheme(mode) },
                            shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                        ) { Text(label) }
                    }
                }
                val dynamicAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Material You")
                        Text(
                            if (dynamicAvailable) "Farben aus dem Hintergrundbild übernehmen" else "Ab Android 12 verfügbar",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.materialYou && dynamicAvailable, onCheckedChange = actions.setMaterialYou, enabled = dynamicAvailable)
                }
            }

            Section("Werbeblocker") {
                val (statusText, statusColor) = when (ubo) {
                    UboStatus.Checking -> "Wird geprüft …" to colors.onSurfaceVariant
                    UboStatus.Installing -> "Wird installiert …" to colors.onSurfaceVariant
                    is UboStatus.Installed -> "Aktiv · Version ${ubo.version}" to colors.primary
                    is UboStatus.Failed -> "Nicht installiert: ${ubo.reason}" to colors.error
                }
                Text("uBlock Origin", fontWeight = FontWeight.SemiBold)
                Text(statusText, color = statusColor, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (ubo is UboStatus.Installed) TextButton(onClick = actions.openUblock) { Text("Einstellungen öffnen") }
                    if (ubo is UboStatus.Failed) TextButton(onClick = actions.reinstallUblock) { Text("Erneut installieren") }
                }
            }

            Section("Auto-Archiv") {
                Text(
                    "Nicht angepinnte Tabs, die so lange nicht angesehen wurden, wandern ins Archiv. Geprüft wird beim Öffnen der App.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                val choices = AUTO_ARCHIVE_CHOICES
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    choices.forEachIndexed { i, hours ->
                        SegmentedButton(
                            selected = settings.autoArchiveHours == hours,
                            onClick = { actions.setAutoArchive(hours) },
                            shape = SegmentedButtonDefaults.itemShape(i, choices.size),
                        ) {
                            Text(when (hours) { null -> "nie"; 24 * 7 -> "7 T"; else -> "$hours h" }, maxLines = 1)
                        }
                    }
                }
            }

            Section("Daten") {
                Text(
                    "Spaces, Tabs, Essentials und Lesezeichen als JSON – dasselbe Format liest später Drift für iPad und Linux.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                TextButton(onClick = {
                    val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
                    exporter.launch("drift-export-$stamp.json")
                }) { Text("Daten als JSON exportieren") }
                TextButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                    Text("Daten aus JSON importieren")
                }
            }

            Section("Über Drift") {
                Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium)
                Text("GeckoView ${BuildConfig.GECKOVIEW_VERSION}", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    importUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { importUri = null },
            title = { Text("Daten importieren") },
            text = {
                Text("Zusammenführen: Einträge aus der Datei kommen dazu, gleiche werden aktualisiert.\n\n" +
                    "Ersetzen: Alle aktuellen Spaces, Tabs und Essentials werden durch die Datei ersetzt.")
            },
            confirmButton = { TextButton(onClick = { importUri = null; actions.import(uri, false) }) { Text("Zusammenführen") } },
            dismissButton = { TextButton(onClick = { importUri = null; actions.import(uri, true) }) { Text("Ersetzen") } },
        )
    }

    if (addBang) {
        AddBangDialog(onDismiss = { addBang = false }, onAdd = { actions.addBang(it); addBang = false })
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun BangRow(bang: Bang, onDelete: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("!${bang.trigger}", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(80.dp))
        Text(bang.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (onDelete != null) {
            IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, contentDescription = "Löschen") }
        }
    }
}

@Composable
private fun AddBangDialog(onDismiss: () -> Unit, onAdd: (Bang) -> Unit) {
    var trigger by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var template by remember { mutableStateOf("https://") }
    val cleanTrigger = trigger.trim().removePrefix("!").lowercase()
    val valid = cleanTrigger.matches(Regex("[a-z0-9._-]{1,20}")) &&
        (template.startsWith("https://") || template.startsWith("http://")) && "{q}" in template
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Eigener Bang") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(trigger, { trigger = it }, label = { Text("Kürzel (z. B. mdn)") }, singleLine = true, prefix = { Text("!") })
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(template, { template = it }, label = { Text("URL mit {q} für den Suchbegriff") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                val home = Regex("^(https?://[^/]+)").find(template)?.value?.plus("/") ?: template
                onAdd(Bang(cleanTrigger, name.ifBlank { cleanTrigger }, template.trim(), home))
            }) { Text("Hinzufügen") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
