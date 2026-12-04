package com.jackderganove.drift.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jackderganove.drift.engine.UiPrompt

/** Renders the first queued [UiPrompt]. Each dialog answers its prompt exactly once. */
@Composable
fun PromptHost(prompt: UiPrompt?) {
    when (prompt) {
        null -> Unit
        is UiPrompt.Alert -> AlertDialog(
            onDismissRequest = prompt.onDone,
            title = prompt.title?.takeIf { it.isNotBlank() }?.let { { Text(it) } },
            text = { Text(prompt.message) },
            confirmButton = { TextButton(onClick = prompt.onDone) { Text("OK") } },
        )

        is UiPrompt.Confirm -> AlertDialog(
            onDismissRequest = { prompt.onResult(false) },
            title = prompt.title?.takeIf { it.isNotBlank() }?.let { { Text(it) } },
            text = { Text(prompt.message) },
            confirmButton = { TextButton(onClick = { prompt.onResult(true) }) { Text(prompt.confirmLabel) } },
            dismissButton = { TextButton(onClick = { prompt.onResult(false) }) { Text(prompt.dismissLabel) } },
        )

        is UiPrompt.TextInput -> key(prompt.id) {
            var text by remember { mutableStateOf(prompt.initial) }
            AlertDialog(
                onDismissRequest = { prompt.onResult(null) },
                title = prompt.title?.takeIf { it.isNotBlank() }?.let { { Text(it) } },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        prompt.message?.let { Text(it) }
                        OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = { TextButton(onClick = { prompt.onResult(text) }) { Text("OK") } },
                dismissButton = { TextButton(onClick = { prompt.onResult(null) }) { Text("Abbrechen") } },
            )
        }

        is UiPrompt.Login -> key(prompt.id) {
            var user by remember { mutableStateOf(prompt.initialUser) }
            var pass by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = prompt.onCancel,
                title = { Text(prompt.title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        prompt.message?.let { Text(it) }
                        if (!prompt.passwordOnly) {
                            OutlinedTextField(user, { user = it }, label = { Text("Benutzername") }, singleLine = true)
                        }
                        OutlinedTextField(
                            pass, { pass = it }, label = { Text("Passwort") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { prompt.onResult(user, pass) }) { Text("Anmelden") } },
                dismissButton = { TextButton(onClick = prompt.onCancel) { Text("Abbrechen") } },
            )
        }

        is UiPrompt.Choice -> key(prompt.id) { ChoiceDialog(prompt) }

        is UiPrompt.SitePermission -> AlertDialog(
            onDismissRequest = { prompt.onResult(false) },
            title = { Text(prompt.host) },
            text = { Text("möchte ${prompt.what}.") },
            confirmButton = { TextButton(onClick = { prompt.onResult(true) }) { Text("Erlauben") } },
            dismissButton = { TextButton(onClick = { prompt.onResult(false) }) { Text("Blockieren") } },
        )

        is UiPrompt.Media -> {
            val what = listOfNotNull(
                "die Kamera".takeIf { prompt.video.isNotEmpty() },
                "das Mikrofon".takeIf { prompt.audio.isNotEmpty() },
            ).joinToString(" und ")
            AlertDialog(
                onDismissRequest = { prompt.onResult(null, null, false) },
                title = { Text(prompt.host) },
                text = { Text("möchte $what verwenden.") },
                confirmButton = {
                    TextButton(onClick = { prompt.onResult(prompt.video.firstOrNull(), prompt.audio.firstOrNull(), true) }) { Text("Erlauben") }
                },
                dismissButton = { TextButton(onClick = { prompt.onResult(null, null, false) }) { Text("Blockieren") } },
            )
        }

        is UiPrompt.Download -> {
            val context = LocalContext.current
            val size = prompt.sizeBytes?.let { Formatter.formatShortFileSize(context, it) }
            AlertDialog(
                onDismissRequest = { prompt.onResult(false) },
                title = { Text("Datei herunterladen?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(prompt.fileName, fontWeight = FontWeight.SemiBold)
                        Text(listOfNotNull(size, prompt.host).joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                confirmButton = { TextButton(onClick = { prompt.onResult(true) }) { Text("Herunterladen") } },
                dismissButton = { TextButton(onClick = { prompt.onResult(false) }) { Text("Abbrechen") } },
            )
        }

        is UiPrompt.ExtensionInstall -> AlertDialog(
            onDismissRequest = { prompt.onResult(false) },
            title = { Text("${prompt.name} hinzufügen?") },
            text = {
                Column {
                    Text("Die Erweiterung verlangt:")
                    prompt.permissions.take(8).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = { prompt.onResult(true) }) { Text("Hinzufügen") } },
            dismissButton = { TextButton(onClick = { prompt.onResult(false) }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun key(id: Long, content: @Composable () -> Unit) = androidx.compose.runtime.key(id) { content() }

@Composable
private fun ChoiceDialog(prompt: UiPrompt.Choice) {
    var selected by remember { mutableStateOf(prompt.items.filter { it.selected && !it.isHeader }.map { it.id }.toSet()) }
    AlertDialog(
        onDismissRequest = { prompt.onResult(null) },
        title = prompt.title?.takeIf { it.isNotBlank() }?.let { { Text(it) } },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(prompt.items, key = { it.id + it.isHeader }) { item ->
                    if (item.isHeader) {
                        Text(
                            item.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    } else {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = item.enabled) {
                                    if (prompt.multiple) {
                                        selected = if (item.id in selected) selected - item.id else selected + item.id
                                    } else {
                                        prompt.onResult(listOf(item.id))
                                    }
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (prompt.multiple) {
                                Checkbox(checked = item.id in selected, onCheckedChange = null, enabled = item.enabled)
                            } else {
                                RadioButton(selected = item.id in selected, onClick = null, enabled = item.enabled)
                            }
                            Text(
                                item.label,
                                modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
                                color = if (item.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (prompt.multiple) TextButton(onClick = { prompt.onResult(selected.toList()) }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = { prompt.onResult(null) }) { Text("Abbrechen") } },
    )
}
