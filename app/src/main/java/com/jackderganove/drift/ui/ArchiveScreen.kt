package com.jackderganove.drift.ui

import android.graphics.Bitmap
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jackderganove.drift.engine.hostOf
import com.jackderganove.drift.model.Space
import com.jackderganove.drift.model.Tab
import com.jackderganove.drift.ui.tabs.SiteIcon

class ArchiveActions(
    val restore: (String) -> Unit,
    val delete: (String) -> Unit,
    val clear: () -> Unit,
    val close: () -> Unit,
)

/** Archived tabs of all spaces: search, tap to restore, remove single entries, clear all. */
@Composable
fun ArchiveScreen(tabs: List<Tab>, spaces: List<Space>, favicons: Map<String, Bitmap>, actions: ArchiveActions) {
    val colors = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val shown = if (query.isBlank()) tabs else tabs.filter {
        it.title.contains(query, ignoreCase = true) || it.url.contains(query, ignoreCase = true)
    }
    val spaceById = spaces.associateBy { it.id }

    Column(Modifier.fillMaxSize().background(colors.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions.close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zurück") }
            Text("Archiv", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (tabs.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text("Archiv leeren") }
        }
        OutlinedTextField(
            query, { query = it },
            placeholder = { Text("Im Archiv suchen") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (tabs.isEmpty()) "Das Archiv ist leer" else "Nichts gefunden", color = colors.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(shown, key = { it.id }) { tab ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainer)
                            .clickable { actions.restore(tab.id) }.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SiteIcon(tab.url, favicons, 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tab.title.ifBlank { hostOf(tab.url) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val space = spaceById[tab.spaceId]
                            val ago = tab.archivedAt?.let { DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) }
                            Text(
                                listOfNotNull(hostOf(tab.url), space?.let { "${it.icon} ${it.name}" }, ago?.let { "archiviert $it" }).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { actions.delete(tab.id) }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Endgültig entfernen", modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Archiv leeren?") },
            text = { Text("${tabs.size} archivierte Tabs werden endgültig gelöscht.") },
            confirmButton = { TextButton(onClick = { confirmClear = false; actions.clear() }) { Text("Leeren") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Abbrechen") } },
        )
    }
}
