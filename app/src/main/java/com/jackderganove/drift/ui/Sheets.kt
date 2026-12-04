package com.jackderganove.drift.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jackderganove.drift.browser.ContextMenuState

class MenuActions(
    val back: () -> Unit,
    val forward: () -> Unit,
    val reload: () -> Unit,
    val share: () -> Unit,
    val newTab: () -> Unit,
    val tabs: () -> Unit,
    val downloads: () -> Unit,
    val copyLink: () -> Unit,
    val ublock: () -> Unit,
    val settings: () -> Unit,
)

@Composable
fun MenuSheet(canGoBack: Boolean, canGoForward: Boolean, hasPage: Boolean, actions: MenuActions, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun run(a: () -> Unit) = { onDismiss(); a() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NavTile(Icons.AutoMirrored.Rounded.ArrowBack, "Zurück", canGoBack, run(actions.back), Modifier.weight(1f))
                NavTile(Icons.AutoMirrored.Rounded.ArrowForward, "Vor", canGoForward, run(actions.forward), Modifier.weight(1f))
                NavTile(Icons.Rounded.Refresh, "Neu laden", hasPage, run(actions.reload), Modifier.weight(1f))
                NavTile(Icons.Rounded.Share, "Teilen", hasPage, run(actions.share), Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            SheetItem(Icons.Rounded.Add, "Neuer Tab", onClick = run(actions.newTab))
            SheetItem(Icons.Rounded.GridView, "Alle Tabs", onClick = run(actions.tabs))
            SheetItem(Icons.Rounded.Download, "Downloads", onClick = run(actions.downloads))
            if (hasPage) SheetItem(Icons.Rounded.ContentCopy, "Link kopieren", onClick = run(actions.copyLink))
            SheetItem(Icons.Rounded.Shield, "uBlock Origin", onClick = run(actions.ublock))
            SheetItem(Icons.Rounded.Settings, "Einstellungen", onClick = run(actions.settings))
        }
    }
}

@Composable
private fun NavTile(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(colors.surfaceContainerHigh)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp)
            .alpha(if (enabled) 1f else 0.35f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = colors.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
fun SheetItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
    }
}

class ContextActions(
    val openInNewTab: (url: String, background: Boolean) -> Unit,
    val copy: (String) -> Unit,
    val share: (String) -> Unit,
    val download: (String) -> Unit,
)

@Composable
fun ContextMenuSheet(menu: ContextMenuState, actions: ContextActions, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun run(a: () -> Unit) = { onDismiss(); a() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            val headline = menu.title?.takeIf { it.isNotBlank() } ?: menu.linkUrl ?: menu.mediaUrl.orEmpty()
            Text(
                headline,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            (menu.linkUrl ?: menu.mediaUrl)?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            menu.linkUrl?.let { link ->
                SheetItem(Icons.AutoMirrored.Rounded.OpenInNew, "In neuem Tab öffnen", run { actions.openInNewTab(link, false) })
                SheetItem(Icons.Rounded.GridView, "Im Hintergrund öffnen", run { actions.openInNewTab(link, true) })
                SheetItem(Icons.Rounded.ContentCopy, "Link kopieren", run { actions.copy(link) })
                SheetItem(Icons.Rounded.Share, "Link teilen", run { actions.share(link) })
                SheetItem(Icons.Rounded.Download, "Link herunterladen", run { actions.download(link) })
            }
            menu.mediaUrl?.let { media ->
                if (menu.isImage) {
                    SheetItem(Icons.Rounded.Image, "Bild in neuem Tab öffnen", run { actions.openInNewTab(media, false) })
                    SheetItem(Icons.Rounded.Download, "Bild herunterladen", run { actions.download(media) })
                    SheetItem(Icons.Rounded.ContentCopy, "Bildadresse kopieren", run { actions.copy(media) })
                } else {
                    SheetItem(Icons.Rounded.Download, "Medium herunterladen", run { actions.download(media) })
                }
            }
        }
    }
}
