package com.jackderganove.drift.ui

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
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jackderganove.drift.engine.downloads.DownloadItem
import com.jackderganove.drift.engine.downloads.DownloadStatus
import com.jackderganove.drift.engine.downloads.statusLine

class DownloadActions(
    val open: (DownloadItem) -> Unit,
    val share: (DownloadItem) -> Unit,
    val showFolder: () -> Unit,
    val pause: (String) -> Unit,
    val resume: (String) -> Unit,
    val cancel: (String) -> Unit,
    val remove: (String) -> Unit,
    val clear: () -> Unit,
    val close: () -> Unit,
)

@Composable
fun DownloadsScreen(items: List<DownloadItem>, actions: DownloadActions) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().background(colors.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = actions.close) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zurück") }
            Text("Downloads", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = actions.showFolder) { Icon(Icons.Rounded.Folder, contentDescription = "Download-Ordner öffnen") }
            if (items.any { it.status != DownloadStatus.RUNNING && it.status != DownloadStatus.PAUSED }) {
                TextButton(onClick = actions.clear) { Text("Liste leeren") }
            }
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Noch keine Downloads", color = colors.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items, key = { it.id }) { item -> DownloadRow(item, actions, Modifier.animateItem()) }
            }
        }
    }
}

@Composable
private fun DownloadRow(item: DownloadItem, actions: DownloadActions, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val completed = item.status == DownloadStatus.COMPLETED
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(colors.surfaceContainer)
            .clickable(enabled = completed) { actions.open(item) }
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(colors.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(iconFor(item.mimeType, item.fileName), contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.fileName, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                Text(
                    item.statusLine(context),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.status == DownloadStatus.FAILED) colors.error else colors.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            IconButton(onClick = { actions.remove(item.id) }) {
                Icon(Icons.Rounded.Close, contentDescription = "Eintrag entfernen", tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }

        if (item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.PAUSED) {
            Spacer(Modifier.height(10.dp))
            val fraction = item.fraction
            val barModifier = Modifier.fillMaxWidth().padding(end = 12.dp).height(6.dp).clip(RoundedCornerShape(3.dp))
            if (fraction == null && item.status == DownloadStatus.RUNNING) {
                LinearProgressIndicator(barModifier, strokeCap = StrokeCap.Round)
            } else {
                LinearProgressIndicator(
                    progress = { fraction ?: 0f },
                    modifier = barModifier,
                    strokeCap = StrokeCap.Round,
                    color = if (item.status == DownloadStatus.PAUSED) colors.onSurfaceVariant else colors.primary,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
            when (item.status) {
                DownloadStatus.RUNNING -> {
                    ActionButton(Icons.Rounded.Pause, "Pause") { actions.pause(item.id) }
                    ActionButton(Icons.Rounded.Close, "Abbrechen") { actions.cancel(item.id) }
                }
                DownloadStatus.PAUSED -> {
                    ActionButton(Icons.Rounded.PlayArrow, "Fortsetzen") { actions.resume(item.id) }
                    ActionButton(Icons.Rounded.Close, "Abbrechen") { actions.cancel(item.id) }
                }
                DownloadStatus.COMPLETED -> {
                    ActionButton(Icons.Rounded.Share, "Teilen") { actions.share(item) }
                    ActionButton(Icons.Rounded.Folder, "Im Ordner") { actions.showFolder() }
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                    ActionButton(Icons.Rounded.Refresh, "Erneut versuchen") { actions.resume(item.id) }
                }
            }
        }
    }
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
}

private fun iconFor(mime: String, name: String): ImageVector = when {
    mime.startsWith("image/") -> Icons.Rounded.Image
    mime.startsWith("video/") -> Icons.Rounded.Movie
    mime.startsWith("audio/") -> Icons.Rounded.AudioFile
    mime == "application/pdf" -> Icons.Rounded.PictureAsPdf
    mime == "application/vnd.android.package-archive" || name.endsWith(".apk") -> Icons.Rounded.Android
    mime.contains("zip") || mime.contains("compressed") || mime.contains("tar") || name.endsWith(".7z") -> Icons.Rounded.Archive
    mime.startsWith("text/") || mime.contains("document") -> Icons.Rounded.Description
    else -> Icons.Rounded.InsertDriveFile
}
