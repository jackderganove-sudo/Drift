package com.jackderganove.drift.browser

import com.jackderganove.drift.model.DriftData
import com.jackderganove.drift.model.Tab

/** Runtime-only state of a tab (never persisted). */
data class LiveTab(
    val progress: Int = 0,
    val loading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val secure: Boolean = false,
    val crashed: Boolean = false,
)

data class ContextMenuState(
    val tabId: String,
    val linkUrl: String?,
    val mediaUrl: String?,
    val isImage: Boolean,
    val title: String?,
)

data class BrowserState(
    val ready: Boolean = false,
    val data: DriftData = DriftData.initial(),
    val live: Map<String, LiveTab> = emptyMap(),
    val fullscreen: Boolean = false,
    /** Orientation hint for fullscreen video: true = landscape, false = portrait, null = free. */
    val fullscreenLandscape: Boolean? = null,
    val overviewOpen: Boolean = false,
    val downloadsOpen: Boolean = false,
    val contextMenu: ContextMenuState? = null,
) {
    val selectedTab: Tab? get() = data.tabs.firstOrNull { it.id == data.selectedTabId }

    /** Tabs of the active space, in display order (what the tab overview / later the sidebar shows). */
    val openTabs: List<Tab>
        get() = data.tabs
            .filter { it.spaceId == data.activeSpaceId && !it.isArchived }
            .sortedBy { it.order }

    fun liveOf(tabId: String?): LiveTab = tabId?.let { live[it] } ?: LiveTab()
}

data class UiMessage(val text: String, val actionLabel: String? = null, val action: (() -> Unit)? = null)
