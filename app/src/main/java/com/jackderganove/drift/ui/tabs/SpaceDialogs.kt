package com.jackderganove.drift.ui.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.jackderganove.drift.model.SPACE_COLORS
import com.jackderganove.drift.model.Space
import java.text.BreakIterator

private val EMOJI_SUGGESTIONS = listOf("🌊", "🏠", "💼", "🎓", "🎮", "🎵", "🛒", "✈️", "💡", "📚", "🧪", "❤️", "🌱", "🎨", "⚽", "🍳")

/** First user-perceived character (an emoji can be several code points). */
private fun firstGrapheme(text: String): String {
    if (text.isEmpty()) return ""
    val it = BreakIterator.getCharacterInstance()
    it.setText(text)
    val end = it.next()
    return if (end == BreakIterator.DONE) text else text.substring(0, end)
}

/** Create ([space] = null) or edit a space: name, emoji, one of the eight colours. */
@Composable
fun SpaceEditorDialog(space: Space?, onDismiss: () -> Unit, onSave: (name: String, icon: String, color: String) -> Unit) {
    var name by remember { mutableStateOf(space?.name ?: "") }
    var icon by remember { mutableStateOf(space?.icon ?: EMOJI_SUGGESTIONS.first()) }
    var color by remember { mutableStateOf(space?.color ?: SPACE_COLORS.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (space == null) "Neuer Space" else "Space bearbeiten") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        icon, { typed -> firstGrapheme(typed.removePrefix(icon).ifEmpty { typed }).takeIf { it.isNotBlank() }?.let { icon = it } },
                        label = { Text("Emoji") }, singleLine = true, modifier = Modifier.width(96.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("eigenes Emoji eintippen oder unten wählen", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    EMOJI_SUGGESTIONS.forEach { e ->
                        Box(
                            Modifier.size(40.dp).clip(CircleShape)
                                .background(if (e == icon) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else Color.Transparent)
                                .clickable { icon = e },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, style = MaterialTheme.typography.titleMedium) }
                    }
                }
                Text("Farbe", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SPACE_COLORS.forEach { hex ->
                        val c = spaceColor(hex, MaterialTheme.colorScheme.primary)
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(c)
                                .border(if (hex == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                .clickable { color = hex },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (hex == color) Icon(Icons.Rounded.Check, contentDescription = "Ausgewählt", tint = Color(0xFF1A1B26), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onSave(name, icon, color) }) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

/** Reorder spaces with up/down buttons (there are only a handful). */
@Composable
fun SpaceOrderDialog(spaces: List<Space>, actions: TabActions, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Spaces sortieren") },
        text = {
            Column {
                spaces.forEachIndexed { i, s ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.icon, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.width(12.dp))
                        Text(s.name, modifier = Modifier.weight(1f), color = spaceColor(s.color, MaterialTheme.colorScheme.primary))
                        IconButton(enabled = i > 0, onClick = { actions.moveSpace(s.id, i - 1) }) { Icon(Icons.Rounded.KeyboardArrowUp, "Nach oben") }
                        IconButton(enabled = i < spaces.lastIndex, onClick = { actions.moveSpace(s.id, i + 1) }) { Icon(Icons.Rounded.KeyboardArrowDown, "Nach unten") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fertig") } },
    )
}
