package com.jackderganove.drift.ui.tabs

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.jackderganove.drift.engine.FaviconStore
import com.jackderganove.drift.engine.hostOf
import com.jackderganove.drift.model.Essential
import com.jackderganove.drift.model.Space
import com.jackderganove.drift.model.Tab
import com.jackderganove.drift.model.MAX_ESSENTIALS
import kotlin.math.abs

fun spaceColor(hex: String?, fallback: Color): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)

/** Round site icon: favicon if we have one, otherwise the host's first letter. */
@Composable
fun SiteIcon(url: String, favicons: Map<String, Bitmap>, size: Dp, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary) {
    val icon = FaviconStore.hostKey(url)?.let { favicons[it] }
    Box(
        modifier.size(size).clip(CircleShape).background(if (icon != null) Color.White.copy(alpha = 0.92f) else tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) {
            Image(icon.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size * 0.72f).clip(RoundedCornerShape(size * 0.18f)))
        } else {
            Text(
                hostOf(url).firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•",
                color = tint, fontWeight = FontWeight.Bold,
                style = if (size >= 40.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/** Key of the divider between the pinned and the today section in the drag list. */
private const val DIVIDER = "§divider"

/**
 * Arc/Zen sidebar: Essentials → space name → pinned tabs → divider → today → space switcher + new tab.
 * Tabs: tap = select, swipe sideways = close, long press = menu, long press + move = drag & drop
 * (dropping above the divider pins the tab).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Sidebar(state: TabOverviewState, actions: TabActions, modifier: Modifier = Modifier, onCollapse: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val space = state.activeSpace
    var spaceMenu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Space?>(null) }
    var creating by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Space?>(null) }
    var tabMenu by remember { mutableStateOf<Tab?>(null) }

    LaunchedEffect(state.tabs.map { it.url }, state.essentials.map { it.url }) {
        (state.tabs.map { it.url } + state.essentials.map { it.url }).forEach(actions::requestFavicon)
    }

    Column(modifier.fillMaxHeight().padding(horizontal = 12.dp)) {
        // Essentials
        if (state.essentials.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                maxItemsInEachRow = 4,
            ) {
                state.essentials.forEach { e -> EssentialTile(e, state, actions, Modifier.weight(1f)) }
                repeat((4 - state.essentials.size % 4) % 4) { Spacer(Modifier.weight(1f)) }
            }
        }

        // Space name
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(space?.icon ?: "🌊", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(10.dp))
            Text(
                space?.name ?: "",
                style = MaterialTheme.typography.titleMedium,
                color = spaceColor(space?.color, colors.primary),
                modifier = Modifier.weight(1f),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Box {
                IconButton(onClick = { spaceMenu = true }) { Icon(Icons.Rounded.MoreHoriz, contentDescription = "Space-Menü") }
                DropdownMenu(spaceMenu, onDismissRequest = { spaceMenu = false }) {
                    DropdownMenuItem({ Text("Space bearbeiten") }, onClick = { spaceMenu = false; editing = space }, leadingIcon = { Icon(Icons.Rounded.Edit, null) })
                    DropdownMenuItem({ Text("Neuer Space") }, onClick = { spaceMenu = false; creating = true }, leadingIcon = { Icon(Icons.Rounded.Add, null) })
                    if (state.spaces.size > 1) {
                        DropdownMenuItem({ Text("Spaces sortieren") }, onClick = { spaceMenu = false; managing = true }, leadingIcon = { Icon(Icons.Rounded.SwapVert, null) })
                        DropdownMenuItem({ Text("Space löschen") }, onClick = { spaceMenu = false; confirmDelete = space }, leadingIcon = { Icon(Icons.Rounded.Delete, null) })
                    }
                    DropdownMenuItem({ Text("Archiv (${state.archivedCount})") }, onClick = { spaceMenu = false; actions.openArchive() }, leadingIcon = { Icon(Icons.Rounded.Inventory2, null) })
                }
            }
            if (onCollapse != null) {
                IconButton(onClick = onCollapse) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Sidebar einklappen") }
            }
        }

        TabList(state, actions, onMenu = { tabMenu = it }, modifier = Modifier.weight(1f))

        // Bottom: space switcher + new tab
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                state.spaces.forEach { s -> SpaceDot(s, s.id == state.activeSpaceId) { actions.switchSpace(s.id) } }
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable { creating = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Add, contentDescription = "Neuer Space", tint = colors.onSurfaceVariant) }
            }
            IconButton(onClick = actions::openArchive) { Icon(Icons.Rounded.Inventory2, contentDescription = "Archiv", tint = colors.onSurfaceVariant) }
        }
        Box(
            Modifier.fillMaxWidth().padding(bottom = 12.dp).height(50.dp).clip(RoundedCornerShape(25.dp))
                .background(colors.primary).clickable { actions.newTab() },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.onPrimary)
                Spacer(Modifier.width(8.dp))
                Text("Neuer Tab", color = colors.onPrimary, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    tabMenu?.let { tab -> TabMenu(tab, state, actions) { tabMenu = null } }
    if (creating) SpaceEditorDialog(null, onDismiss = { creating = false }) { n, i, c -> creating = false; actions.createSpace(n, i, c) }
    editing?.let { s -> SpaceEditorDialog(s, onDismiss = { editing = null }) { n, i, c -> editing = null; actions.editSpace(s.id, n, i, c) } }
    if (managing) SpaceOrderDialog(state.spaces, actions) { managing = false }
    confirmDelete?.let { s ->
        val count = state.tabs.size
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("„${s.name}“ löschen?") },
            text = { Text(if (count == 0) "Der Space ist leer." else "$count Tabs wandern ins Archiv. Essentials nur dieses Space werden entfernt.") },
            confirmButton = { TextButton(onClick = { confirmDelete = null; actions.deleteSpace(s.id) }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Abbrechen") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EssentialTile(e: Essential, state: TabOverviewState, actions: TabActions, modifier: Modifier) {
    var menu by remember { mutableStateOf(false) }
    val selected = e.id == state.selectedEssentialId
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                .combinedClickable(onClick = { actions.openEssential(e.id) }, onLongClick = { menu = true }),
            contentAlignment = Alignment.Center,
        ) {
            SiteIcon(e.url, state.favicons, 36.dp)
        }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            Text(e.title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), maxLines = 1)
            DropdownMenuItem({ Text("Aus Essentials entfernen") }, onClick = { menu = false; actions.removeEssential(e.id) }, leadingIcon = { Icon(Icons.Rounded.Close, null) })
        }
    }
}

@Composable
private fun SpaceDot(space: Space, active: Boolean, onClick: () -> Unit) {
    val color = spaceColor(space.color, MaterialTheme.colorScheme.primary)
    val bg by animateColorAsState(if (active) color.copy(alpha = 0.25f) else Color.Transparent, label = "spaceDot")
    Box(
        Modifier.size(38.dp).clip(CircleShape).background(bg)
            .border(if (active) 2.dp else 0.dp, if (active) color else Color.Transparent, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(space.icon, style = MaterialTheme.typography.titleMedium) }
}

/**
 * Tab list with drag & drop. Implementation: a local copy of the keys (tabs + divider) is reordered
 * while dragging; on drop the new position is translated into (pinned, beforeTabId) for the ViewModel.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabList(state: TabOverviewState, actions: TabActions, onMenu: (Tab) -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val byId = state.tabs.associateBy { it.id }
    // Gesture lambdas outlive recompositions – always read the latest state/actions through these
    val currentState by rememberUpdatedState(state)
    val currentActions by rememberUpdatedState(actions)
    val currentOnMenu by rememberUpdatedState(onMenu)
    /** Local order while a drag is running; otherwise the model order is shown. */
    val keys = remember { mutableStateListOf<String>() }
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var moved by remember { mutableFloatStateOf(0f) }
    val listState = rememberLazyListState()
    val touchSlop = with(LocalDensity.current) { 10.dp.toPx() }

    val modelKeys = state.pinned.map { it.id } + DIVIDER + state.today.map { it.id }
    val shownKeys = if (draggingId != null) keys.toList() else modelKeys

    LazyColumn(modifier.fillMaxWidth(), state = listState, contentPadding = PaddingValues(vertical = 4.dp)) {
        items(shownKeys, key = { it }) { key ->
            if (key == DIVIDER) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant)
                    Text("  Heute  ", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant)
                    if (state.today.isNotEmpty()) {
                        TextButton(onClick = actions::closeAll, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("Leeren", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                return@items
            }
            val tab = byId[key] ?: return@items
            val isDragging = draggingId == key
            val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
                if (v != SwipeToDismissBoxValue.Settled) actions.close(tab.id)
                v != SwipeToDismissBoxValue.Settled
            })
            Box(
                Modifier
                    .zIndex(if (isDragging) 1f else 0f)
                    .graphicsLayer { translationY = if (isDragging) dragOffset else 0f }
                    .then(if (isDragging) Modifier.shadow(8.dp, RoundedCornerShape(16.dp)) else Modifier.animateItem())
                    .pointerInput(key) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                val s = currentState
                                keys.clear(); keys.addAll(s.pinned.map { it.id } + DIVIDER + s.today.map { it.id })
                                draggingId = key; dragOffset = 0f; moved = 0f
                            },
                            onDragEnd = {
                                val id = draggingId
                                draggingId = null
                                dragOffset = 0f
                                if (id != null) {
                                    val tab = currentState.tabs.firstOrNull { it.id == id }
                                    if (moved < touchSlop) tab?.let(currentOnMenu) else commitDrop(id, keys.toList(), currentState, currentActions)
                                }
                            },
                            onDragCancel = { draggingId = null; dragOffset = 0f },
                        ) { change, amount ->
                            change.consume()
                            dragOffset += amount.y
                            moved += abs(amount.y) + abs(amount.x)
                            reorderWhileDragging(key, keys, listState, dragOffset) { shift -> dragOffset += shift }
                        }
                    },
            ) {
                SwipeToDismissBox(
                    state = dismiss,
                    gesturesEnabled = draggingId == null,
                    backgroundContent = {
                        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(colors.error.copy(alpha = 0.18f)).padding(horizontal = 16.dp),
                            contentAlignment = Alignment.CenterEnd) {
                            Icon(Icons.Rounded.Close, contentDescription = null, tint = colors.error)
                        }
                    },
                ) {
                    TabRow(tab, selected = tab.id == state.selectedTabId, favicons = state.favicons, onClick = { actions.select(tab.id) }, onClose = { actions.close(tab.id) })
                }
            }
        }
        if (state.tabs.isEmpty()) {
            item(key = "§empty") {
                Text("Noch keine Tabs in diesem Space", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(16.dp))
            }
        }
    }
}

/** Swaps the dragged key with its neighbour once the dragged row's centre passes the neighbour's centre. */
private fun reorderWhileDragging(key: String, keys: MutableList<String>, listState: LazyListState, dragOffset: Float, onShift: (Float) -> Unit) {
    val info = listState.layoutInfo.visibleItemsInfo
    val current = info.firstOrNull { it.key == key } ?: return
    val index = keys.indexOf(key)
    // The row is only translated (graphicsLayer), so its visual centre is layout centre + drag offset
    val centre = current.offset + current.size / 2 + dragOffset
    val next = info.firstOrNull { it.index == current.index + 1 }
    val prev = info.firstOrNull { it.index == current.index - 1 }
    if (next != null && centre > next.offset + next.size / 2 && index < keys.lastIndex) {
        keys.add(index + 1, keys.removeAt(index))
        onShift(-next.size.toFloat())
    } else if (prev != null && centre < prev.offset + prev.size / 2 && index > 0) {
        keys.add(index - 1, keys.removeAt(index))
        onShift(prev.size.toFloat())
    }
}

private fun commitDrop(id: String, keys: List<String>, state: TabOverviewState, actions: TabActions) {
    val index = keys.indexOf(id)
    val dividerIndex = keys.indexOf(DIVIDER)
    val pinned = index < dividerIndex
    val before = keys.drop(index + 1).firstOrNull()?.takeIf { it != DIVIDER }
    actions.move(id, state.activeSpaceId, pinned, before)
}

@Composable
private fun TabRow(tab: Tab, selected: Boolean, favicons: Map<String, Bitmap>, onClick: () -> Unit, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) colors.surfaceContainerHigh else colors.surfaceContainerLow, label = "tabRow")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SiteIcon(tab.url, favicons, 28.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            tab.title.ifBlank { hostOf(tab.url) },
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) colors.onSurface else colors.onSurface.copy(alpha = 0.85f),
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (tab.pinned) Icon(Icons.Rounded.PushPin, contentDescription = "Angepinnt", tint = colors.onSurfaceVariant, modifier = Modifier.size(14.dp))
        IconButton(onClick = onClose, modifier = Modifier.size(36.dp).alpha(if (selected) 1f else 0.55f)) {
            Icon(Icons.Rounded.Close, contentDescription = "Tab schließen", modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun TabMenu(tab: Tab, state: TabOverviewState, actions: TabActions, onDismiss: () -> Unit) {
    var moveTo by remember { mutableStateOf(false) }
    val full = state.essentials.size >= MAX_ESSENTIALS
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tab.title.ifBlank { hostOf(tab.url) }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                if (!moveTo) {
                    MenuLine(Icons.Rounded.Star, if (full) "Essentials sind voll ($MAX_ESSENTIALS)" else "Zu Essentials (alle Spaces)", enabled = !full) {
                        onDismiss(); actions.addEssential(tab.id, global = true)
                    }
                    MenuLine(Icons.Rounded.Star, "Zu Essentials (nur dieser Space)", enabled = !full) {
                        onDismiss(); actions.addEssential(tab.id, global = false)
                    }
                    MenuLine(Icons.Rounded.PushPin, if (tab.pinned) "Lösen" else "Anpinnen") { onDismiss(); actions.setPinned(tab.id, !tab.pinned) }
                    if (state.spaces.size > 1) {
                        MenuLine(Icons.AutoMirrored.Rounded.DriveFileMove, "In Space verschieben …") { moveTo = true }
                    }
                    MenuLine(Icons.Rounded.Close, "Schließen") { onDismiss(); actions.close(tab.id) }
                } else {
                    state.spaces.filter { it.id != state.activeSpaceId }.forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                onDismiss(); actions.move(tab.id, s.id, pinned = false, beforeTabId = null)
                            }.padding(vertical = 12.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(s.icon); Spacer(Modifier.width(12.dp)); Text(s.name)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (moveTo) moveTo = false else onDismiss() }) { Text(if (moveTo) "Zurück" else "Abbrechen") } },
    )
}

@Composable
private fun MenuLine(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 8.dp).alpha(if (enabled) 1f else 0.4f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(14.dp))
        Text(label)
    }
}

/**
 * Wide screens, collapsed (≈56 dp): only icons – essentials, tabs, current space, new tab, expand.
 */
@Composable
fun CollapsedSidebar(state: TabOverviewState, actions: TabActions, onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(state.tabs.map { it.url }) { state.tabs.forEach { actions.requestFavicon(it.url) } }
    Column(modifier.fillMaxHeight().width(56.dp).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onExpand) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Sidebar ausklappen") }
        LazyColumn(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.essentials, key = { "e" + it.id }) { e ->
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { actions.openEssential(e.id) }, contentAlignment = Alignment.Center) {
                    SiteIcon(e.url, state.favicons, 32.dp)
                }
            }
            if (state.essentials.isNotEmpty()) item { HorizontalDivider(Modifier.width(28.dp).padding(vertical = 4.dp), color = colors.outlineVariant) }
            items(state.tabs, key = { it.id }) { t ->
                val selected = t.id == state.selectedTabId
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (selected) colors.surfaceContainerHigh else Color.Transparent)
                        .clickable { actions.select(t.id) },
                    contentAlignment = Alignment.Center,
                ) { SiteIcon(t.url, state.favicons, 26.dp) }
            }
        }
        state.activeSpace?.let { s ->
            Box(Modifier.size(40.dp).clip(CircleShape).clickable {
                val i = state.spaces.indexOfFirst { it.id == s.id }
                if (state.spaces.size > 1) actions.switchSpace(state.spaces[(i + 1) % state.spaces.size].id)
            }, contentAlignment = Alignment.Center) { Text(s.icon, style = MaterialTheme.typography.titleMedium) }
        }
        IconButton(onClick = actions::newTab) { Icon(Icons.Rounded.Add, contentDescription = "Neuer Tab") }
    }
}
