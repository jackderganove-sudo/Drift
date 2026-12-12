package com.jackderganove.drift.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jackderganove.drift.engine.hostOf
import com.jackderganove.drift.search.Bang
import kotlin.math.abs

/** Address bar editing state, hoisted to the browser screen. */
data class AddressEditState(val editing: Boolean = false, val newTab: Boolean = false, val text: TextFieldValue = TextFieldValue())

fun displayUrl(url: String?): String = when {
    url.isNullOrBlank() || url == "about:blank" -> ""
    url.startsWith("moz-extension://") -> "Erweiterung"
    url.startsWith("http://") || url.startsWith("https://") -> hostOf(url)
    else -> url
}

/**
 * Minimal Zen-style bottom bar: [tabs] ( site pill ) [menu].
 * Gestures on the pill: swipe left/right = previous/next space, swipe up = sidebar.
 * On the tab counter: tap or swipe right = sidebar. (Never the screen edge: that is Android's back gesture.)
 */
@Composable
fun AddressBar(
    url: String?,
    secure: Boolean,
    progress: Int,
    loading: Boolean,
    tabCount: Int,
    edit: AddressEditState,
    pendingBang: Bang?,
    onEditChange: (AddressEditState) -> Unit,
    onSubmit: (String, Boolean) -> Unit,
    onReloadOrStop: () -> Unit,
    onTabsClick: () -> Unit,
    onMenuClick: () -> Unit,
    onSwipeTab: (direction: Int) -> Unit,
    modifier: Modifier = Modifier,
    /** Shown as a small ring while downloads run: null = none, NaN = size unknown, else 0..1 */
    downloadProgress: Float? = null,
    onDownloadsClick: () -> Unit = {},
    /** Swipe right starting on the tab counter (opens the sidebar). */
    onTabsSwipeRight: () -> Unit = onTabsClick,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        AnimatedVisibility(visible = edit.editing && pendingBang != null, enter = fadeIn(), exit = fadeOut()) {
            pendingBang?.let { bang ->
                Row(
                    Modifier
                        .padding(start = 8.dp, bottom = 8.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.16f))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("!${bang.trigger}", color = colors.primary, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.width(8.dp))
                    Text("→ ${bang.name}", color = colors.onSurface, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!edit.editing) {
                TabCountButton(tabCount, onTabsClick, onTabsSwipeRight)
            }
            Box(
                Modifier
                    .weight(1f)
                    .height(50.dp)
                    .clip(RoundedCornerShape(25.dp))
                    .background(colors.surfaceContainer)
                    .animateContentSize(),
            ) {
                if (edit.editing) {
                    EditField(edit, onEditChange, onSubmit)
                } else {
                    DisplayPill(url, secure, loading, onReloadOrStop, onEditChange, onSwipeTab, onTabsClick)
                }
                ProgressLine(progress, loading && !edit.editing, Modifier.align(Alignment.BottomCenter))
            }
            if (!edit.editing && downloadProgress != null) {
                DownloadRing(downloadProgress, onDownloadsClick)
            }
            if (!edit.editing) {
                IconButton(onClick = onMenuClick, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.MoreHoriz, contentDescription = "Menü", tint = colors.onSurface)
                }
            }
        }
    }
}

@Composable
private fun DownloadRing(progress: Float, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (progress.isNaN()) {
            CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 2.5.dp, color = colors.primary, trackColor = colors.surfaceContainerHigh)
        } else {
            val animated by animateFloatAsState(progress, label = "downloadRing")
            CircularProgressIndicator(
                progress = { animated },
                modifier = Modifier.size(30.dp),
                strokeWidth = 2.5.dp,
                color = colors.primary,
                trackColor = colors.surfaceContainerHigh,
                gapSize = 0.dp,
            )
        }
        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Downloads", tint = colors.onSurface, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun TabCountButton(count: Int, onClick: () -> Unit, onSwipeRight: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                var dx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onDragEnd = { if (dx > 40.dp.toPx()) onSwipeRight() },
                ) { change, amount -> change.consume(); dx += amount }
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(26.dp)
                .border(2.dp, colors.onSurface.copy(alpha = 0.85f), RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (count > 99) "∞" else count.toString(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
            )
        }
    }
}

@Composable
private fun DisplayPill(
    url: String?,
    secure: Boolean,
    loading: Boolean,
    onReloadOrStop: () -> Unit,
    onEditChange: (AddressEditState) -> Unit,
    onSwipeTab: (Int) -> Unit,
    onSwipeUp: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shown = displayUrl(url)
    Row(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .pointerInput(Unit) {
                var dx = 0f
                var dy = 0f
                detectDragGestures(
                    onDragStart = { dx = 0f; dy = 0f },
                    onDragEnd = {
                        val threshold = 60.dp.toPx()
                        when {
                            -dy > threshold && abs(dy) > abs(dx) -> onSwipeUp()
                            abs(dx) > threshold && abs(dx) > abs(dy) -> onSwipeTab(if (dx < 0) 1 else -1)
                        }
                    },
                ) { change, amount ->
                    change.consume()
                    dx += amount.x
                    dy += amount.y
                }
            }
            .clickable {
                val full = url?.takeIf { it != "about:blank" }.orEmpty()
                onEditChange(AddressEditState(editing = true, newTab = false, text = TextFieldValue(full, TextRange(0, full.length))))
            }
            .padding(start = 18.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = when {
            shown.isEmpty() -> Icons.Rounded.Search
            url?.startsWith("moz-extension://") == true -> Icons.Rounded.Extension
            url?.startsWith("http://") == true -> Icons.Rounded.WarningAmber
            secure || url?.startsWith("https://") == true -> Icons.Rounded.Lock
            else -> Icons.Rounded.Public
        }
        Icon(icon, contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            shown.ifEmpty { "Suchen oder Adresse eingeben" },
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = if (shown.isEmpty()) colors.onSurfaceVariant else colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (shown.isNotEmpty()) {
            IconButton(onClick = onReloadOrStop, modifier = Modifier.size(42.dp)) {
                Icon(
                    if (loading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                    contentDescription = if (loading) "Stopp" else "Neu laden",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun EditField(
    edit: AddressEditState,
    onEditChange: (AddressEditState) -> Unit,
    onSubmit: (String, Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(18.dp))
        Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (edit.text.text.isEmpty()) {
                Text(
                    if (edit.newTab) "Neuer Tab – suchen oder Adresse" else "Suchen oder Adresse eingeben",
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                )
            }
            BasicTextField(
                value = edit.text,
                onValueChange = { onEditChange(edit.copy(text = it)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Go,
                    autoCorrectEnabled = false,
                ),
                keyboardActions = KeyboardActions(onGo = {
                    if (edit.text.text.isNotBlank()) {
                        onSubmit(edit.text.text, edit.newTab)
                        keyboard?.hide()
                        onEditChange(AddressEditState())
                    }
                }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        IconButton(onClick = {
            if (edit.text.text.isEmpty()) onEditChange(AddressEditState()) else onEditChange(edit.copy(text = TextFieldValue()))
        }) {
            Icon(Icons.Rounded.Close, contentDescription = "Leeren", tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun ProgressLine(progress: Int, visible: Boolean, modifier: Modifier) {
    val fraction by animateFloatAsState(if (visible) progress.coerceIn(5, 100) / 100f else 0f, label = "progress")
    if (fraction > 0f && visible) {
        Box(
            modifier
                .fillMaxWidth(fraction)
                .height(2.5.dp)
                .padding(horizontal = 0.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}
