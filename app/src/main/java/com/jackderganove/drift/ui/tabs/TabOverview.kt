package com.jackderganove.drift.ui.tabs

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jackderganove.drift.engine.hostOf
import com.jackderganove.drift.model.Tab

/**
 * Everything a tab overview needs. Phase 1 renders it as [TabGrid]; phase 2 renders the same
 * state/actions as the Arc/Zen sidebar (plus spaces & essentials), without touching the ViewModel.
 */
data class TabOverviewState(
    val tabs: List<Tab>,
    val selectedTabId: String?,
    val thumbnails: Map<String, Bitmap>,
)

interface TabActions {
    fun select(id: String)
    fun close(id: String)
    fun newTab()
    fun closeAll()
    fun dismiss()
}

/** Phase 1 tab overview: a calm two-column grid of cards. */
@Composable
fun TabGrid(state: TabOverviewState, actions: TabActions, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    var confirmCloseAll by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    LaunchedEffect(Unit) {
        val index = state.tabs.indexOfFirst { it.id == state.selectedTabId }
        if (index > 0) gridState.scrollToItem(index)
    }

    Column(
        modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Tabs", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = colors.onBackground)
            Spacer(Modifier.width(10.dp))
            Text("${state.tabs.size}", style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            if (state.tabs.isNotEmpty()) {
                TextButton(onClick = { confirmCloseAll = true }) { Text("Alle schließen") }
            }
        }

        if (state.tabs.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Keine offenen Tabs", color = colors.onSurfaceVariant)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                state = gridState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(state.tabs, key = { it.id }) { tab ->
                    TabCard(
                        tab = tab,
                        selected = tab.id == state.selectedTabId,
                        thumbnail = state.thumbnails[tab.id],
                        onClick = { actions.select(tab.id) },
                        onClose = { actions.close(tab.id) },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(colors.primary)
                    .clickable { actions.newTab() },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text("Neuer Tab", color = colors.onPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
            Box(
                Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceContainer)
                    .clickable { actions.dismiss() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Schließen", tint = colors.onSurface)
            }
        }
    }

    if (confirmCloseAll) {
        AlertDialog(
            onDismissRequest = { confirmCloseAll = false },
            title = { Text("Alle Tabs schließen?") },
            text = { Text("${state.tabs.size} Tabs werden geschlossen.") },
            confirmButton = { TextButton(onClick = { confirmCloseAll = false; actions.closeAll() }) { Text("Schließen") } },
            dismissButton = { TextButton(onClick = { confirmCloseAll = false }) { Text("Abbrechen") } },
        )
    }
}

@Composable
private fun TabCard(
    tab: Tab,
    selected: Boolean,
    thumbnail: Bitmap?,
    onClick: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .clip(shape)
            .background(colors.surfaceContainer)
            .border(if (selected) 2.dp else 0.dp, if (selected) colors.primary else colors.surfaceContainer, shape)
            .clickable(onClick = onClick),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 2.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                tab.title.ifBlank { hostOf(tab.url) },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Tab schließen", tint = colors.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.78f)
                .padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(colors.background),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbnail != null) {
                Image(
                    thumbnail.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val host = hostOf(tab.url)
                Box(
                    Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(colors.primary.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        host.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•",
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
