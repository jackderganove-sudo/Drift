package com.jackderganove.drift.browser

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.graphics.scale
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jackderganove.drift.DriftApp
import com.jackderganove.drift.data.SessionStore
import com.jackderganove.drift.data.Settings
import com.jackderganove.drift.data.SettingsRepository
import com.jackderganove.drift.data.ThemeMode
import com.jackderganove.drift.engine.ActivityBridge
import com.jackderganove.drift.engine.downloads.DownloadItem
import com.jackderganove.drift.engine.downloads.DownloadManager
import com.jackderganove.drift.engine.downloads.DownloadStorage
import com.jackderganove.drift.engine.ExtensionManager
import com.jackderganove.drift.engine.FaviconStore
import com.jackderganove.drift.engine.GeckoEngine
import com.jackderganove.drift.engine.PermissionHandler
import com.jackderganove.drift.engine.PromptHandler
import com.jackderganove.drift.engine.PromptQueue
import com.jackderganove.drift.engine.TabEvents
import com.jackderganove.drift.engine.TabSessionManager
import com.jackderganove.drift.engine.UiPrompt
import com.jackderganove.drift.engine.hostOf
import com.jackderganove.drift.model.DriftData
import com.jackderganove.drift.model.EssentialResult
import com.jackderganove.drift.model.MAX_ESSENTIALS
import com.jackderganove.drift.model.UnsupportedSchemaException
import com.jackderganove.drift.model.addEssentialFromTab
import com.jackderganove.drift.model.addSpace
import com.jackderganove.drift.model.adjacentSpace
import com.jackderganove.drift.model.archiveStale
import com.jackderganove.drift.model.clearArchive
import com.jackderganove.drift.model.deleteSpace
import com.jackderganove.drift.model.essentialTab
import com.jackderganove.drift.model.mergedWith
import com.jackderganove.drift.model.moveSpace
import com.jackderganove.drift.model.moveTab
import com.jackderganove.drift.model.normalized
import com.jackderganove.drift.model.orderedTabs
import com.jackderganove.drift.model.parseDriftData
import com.jackderganove.drift.model.removeEssential
import com.jackderganove.drift.model.restoreTab
import com.jackderganove.drift.model.select
import com.jackderganove.drift.model.setPinned
import com.jackderganove.drift.model.switchSpace
import com.jackderganove.drift.model.todayTabs
import com.jackderganove.drift.model.updateSpace
import com.jackderganove.drift.model.Tab
import com.jackderganove.drift.model.nextOrder
import com.jackderganove.drift.search.Bang
import com.jackderganove.drift.search.BangRegistry
import com.jackderganove.drift.search.InputResolver
import com.jackderganove.drift.search.SearchEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * The single source of truth for the browser UI. Compose reads [state] and calls the action methods;
 * Gecko reports back through [TabEvents]. Tab overview (phase 1 grid, phase 2 sidebar) only needs
 * [BrowserState.openTabs] plus selectTab/closeTab/openNewTab.
 */
@OptIn(FlowPreview::class)
class BrowserViewModel(app: Application) : AndroidViewModel(app), TabEvents {
    private val context: Context get() = getApplication()
    private val runtime = GeckoEngine.runtime(app)
    private val store = SessionStore(app)
    private val settingsRepo = SettingsRepository(app)
    val downloads = DownloadManager.get(app)
    val favicons = FaviconStore(app, runtime)

    val prompts = PromptQueue()

    @Volatile
    var activityBridge: ActivityBridge? = null

    private val sessions = TabSessionManager(
        runtime = runtime,
        events = this,
        promptDelegate = PromptHandler(app, prompts, viewModelScope) { activityBridge },
        permissionDelegate = PermissionHandler(prompts, viewModelScope) { activityBridge },
    )

    val extensions = ExtensionManager(runtime, prompts) { url, select ->
        openTabForEngine(url ?: "about:blank", select, parentId = null, geckoOpens = url == null)
    }

    private val _state = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = _state

    val settings: StateFlow<Settings> = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    val resolver: StateFlow<InputResolver> = settings.map { s ->
        InputResolver(SearchEngine.byId(s.searchEngineId), BangRegistry(s.customBangs), Locale.getDefault().language.ifEmpty { "en" })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, InputResolver())

    private val _thumbnails = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val thumbnails: StateFlow<Map<String, Bitmap>> = _thumbnails

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 8)
    val messages: SharedFlow<UiMessage> = _messages

    /** Gecko history per tab, persisted separately from the portable model. */
    private val engineState = mutableMapOf<String, String>()
    private val engineStateVersion = MutableStateFlow(0)

    /** Tabs opened by another app: back at the start of their history closes them and returns there. */
    private val externalTabs = mutableSetOf<String>()
    private var lastClosed: Pair<Tab, String?>? = null
    private val pendingUrls = mutableListOf<String>()
    private var geckoView = WeakReference<GeckoView>(null)

    init {
        viewModelScope.launch {
            val (loaded, engine) = store.load()
            engineState.putAll(engine)
            val data = loaded.normalized()
            _state.update { it.copy(ready = true, data = data) }
            runAutoArchive(settingsRepo.settings.first().autoArchiveHours)
            _state.value.selectedTab?.let(::ensureSession)
            sessions.setActive(_state.value.data.selectedTabId)
            pendingUrls.toList().also { pendingUrls.clear() }.forEach { openTab(it, external = true) }

            val s = settingsRepo.settings.first()
            val dayAgo = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            extensions.start(checkForUpdate = s.lastExtensionUpdateCheck < dayAgo)
            if (s.lastExtensionUpdateCheck < dayAgo) settingsRepo.markExtensionUpdateCheck()

            // Persist: portable model + engine state, throttled
            combine(_state.map { it.data }.distinctUntilChanged(), engineStateVersion) { d, _ -> d }
                .debounce(500)
                .collect { d -> runCatching { store.save(d, engineState.toMap()) } }
        }
        viewModelScope.launch {
            downloads.finished.collect { item ->
                message("${item.fileName} heruntergeladen", "Öffnen") { openDownload(item) }
            }
        }
        viewModelScope.launch {
            settings.map { it.themeMode }.distinctUntilChanged().collect { mode ->
                GeckoEngine.setDarkWebContent(context, when (mode) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; ThemeMode.SYSTEM -> null })
            }
        }
    }

    // region helpers

    private fun updateData(block: (DriftData) -> DriftData) = _state.update { it.copy(data = block(it.data)) }

    private fun updateTab(id: String, block: (Tab) -> Tab) =
        updateData { d -> d.copy(tabs = d.tabs.map { if (it.id == id) block(it) else it }) }

    private fun updateLive(id: String, block: (LiveTab) -> LiveTab) =
        _state.update { s -> s.copy(live = s.live + (id to block(s.live[id] ?: LiveTab()))) }

    private fun message(text: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        _messages.tryEmit(UiMessage(text, actionLabel, action))
    }

    /** Session for [tab], restoring it lazily after an app restart. */
    private fun ensureSession(tab: Tab): GeckoSession =
        sessions[tab.id] ?: sessions.restore(tab.id, tab.url, engineState[tab.id]).also {
            if (tab.title.isBlank()) restoredBlankTabs += tab.id
        }

    /** Restored tabs that never showed a page – if they turn out to be a download link, drop them silently. */
    private val restoredBlankTabs = mutableSetOf<String>()

    fun sessionFor(tabId: String?): GeckoSession? = tabId?.let { sessions[it] }

    fun attachView(view: GeckoView?) {
        geckoView = WeakReference(view)
    }

    // endregion

    // region tab actions

    fun openTab(url: String, select: Boolean = true, parentId: String? = null, external: Boolean = false) {
        if (!_state.value.ready) {
            pendingUrls += url
            return
        }
        val tab = newTabModel(url, parentId)
        sessions.create(tab.id).loadUri(url)
        if (external) externalTabs += tab.id
        addTab(tab, select)
    }

    private fun newTabModel(url: String, parentId: String?): Tab {
        val d = _state.value.data
        return Tab(
            spaceId = d.activeSpaceId,
            url = url,
            order = nextOrder(d.todayTabs(d.activeSpaceId).map { it.order }),
            parentId = parentId,
        )
    }

    private fun addTab(tab: Tab, select: Boolean) {
        if (select) captureThumbnail() // preview of the tab we are leaving
        val now = System.currentTimeMillis()
        updateData { d -> d.copy(tabs = d.tabs + tab).let { if (select) it.select(tab.id, now) else it } }
        if (select) {
            sessions.setActive(tab.id)
            _state.update { it.copy(overviewOpen = false) }
        } else {
            message("Tab im Hintergrund geöffnet", "Anzeigen") { selectTab(tab.id) }
        }
    }

    /**
     * Tab requested by Gecko itself. With [geckoOpens] (window.open, extension tabs.create) Gecko
     * opens the returned session and loads the page; otherwise we load [url] ourselves.
     */
    private fun openTabForEngine(url: String, select: Boolean, parentId: String?, geckoOpens: Boolean): GeckoSession {
        val tab = newTabModel(url, parentId)
        val session = sessions.create(tab.id, open = !geckoOpens)
        if (!geckoOpens) session.loadUri(url)
        addTab(tab, select)
        return session
    }

    fun selectTab(id: String) {
        val tab = _state.value.data.tabs.firstOrNull { it.id == id } ?: return
        captureThumbnail()
        if (_state.value.liveOf(id).crashed) {
            sessions.close(id)
            updateLive(id) { it.copy(crashed = false) }
        }
        ensureSession(tab)
        updateData { it.select(id, System.currentTimeMillis()) }
        sessions.setActive(id)
        _state.update { it.copy(overviewOpen = false, archiveOpen = false) }
    }

    // region spaces

    /** Swipe left/right on the address bar: +1 = next space, -1 = previous space (wraps around). */
    fun switchSpaceAdjacent(direction: Int) {
        _state.value.data.adjacentSpace(direction)?.let { switchSpace(it.id) }
    }

    fun switchSpace(spaceId: String) {
        if (spaceId == _state.value.data.activeSpaceId) return
        captureThumbnail()
        updateData { it.switchSpace(spaceId) }
        afterSelectionChanged()
    }

    fun createSpace(name: String, icon: String, color: String) {
        val (data, space) = _state.value.data.addSpace(name, icon, color, System.currentTimeMillis())
        _state.update { it.copy(data = data) }
        switchSpace(space.id)
    }

    fun updateSpace(spaceId: String, name: String, icon: String, color: String) =
        updateData { it.updateSpace(spaceId, name, icon, color) }

    fun moveSpace(spaceId: String, toIndex: Int) = updateData { it.moveSpace(spaceId, toIndex) }

    /** Deletes a space after the UI asked; its tabs go to the archive. */
    fun deleteSpace(spaceId: String) {
        val (data, closed) = _state.value.data.deleteSpace(spaceId, System.currentTimeMillis())
        if (data === _state.value.data) return
        val removed = closed.filter { id -> data.tabs.none { it.id == id } }
        closed.forEach { sessions.close(it) }
        removed.forEach { engineState.remove(it) }
        _thumbnails.update { it - closed }
        _state.update { it.copy(data = data, live = it.live - closed) }
        afterSelectionChanged()
        message("Space gelöscht – ${closed.size - removed.size} Tabs im Archiv")
    }

    // endregion

    // region tab organisation

    /** Drag & drop in the sidebar or "In Space verschieben". */
    fun moveTab(tabId: String, toSpaceId: String, pinned: Boolean, beforeTabId: String?) {
        val selectedBefore = _state.value.data.selectedTabId
        updateData { it.moveTab(tabId, toSpaceId, pinned, beforeTabId) }
        if (_state.value.data.selectedTabId != selectedBefore) afterSelectionChanged()
    }

    fun setPinned(tabId: String, pinned: Boolean) = updateData { it.setPinned(tabId, pinned) }

    /** Makes the selected tab's session exist and be the active one (after space switch, delete …). */
    private fun afterSelectionChanged() {
        _state.value.selectedTab?.let(::ensureSession)
        sessions.setActive(_state.value.data.selectedTabId)
    }

    // endregion

    // region essentials

    fun addEssential(tabId: String, global: Boolean) {
        when (val r = _state.value.data.addEssentialFromTab(tabId, global)) {
            is EssentialResult.Added -> {
                _state.update { it.copy(data = r.data) }
                favicons.request(r.essential.url)
                message("${r.essential.title.take(40)} ist jetzt ein Essential")
            }
            EssentialResult.Full -> message("Höchstens $MAX_ESSENTIALS Essentials pro Space")
            EssentialResult.NotFound -> Unit
        }
    }

    fun removeEssential(essentialId: String) = updateData { it.removeEssential(essentialId) }

    /** Tap on an Essential: jump to its tab, or open it. */
    fun openEssential(essentialId: String) {
        val d = _state.value.data
        val essential = d.essentials.firstOrNull { it.id == essentialId } ?: return
        val existing = d.essentialTab(essentialId)
        if (existing != null) return selectTab(existing.id)
        val tab = Tab(spaceId = d.activeSpaceId, url = essential.url, title = essential.title,
            faviconUrl = essential.faviconUrl, essentialId = essentialId)
        sessions.create(tab.id).loadUri(essential.url)
        addTab(tab, select = true)
    }

    // endregion

    // region archive

    fun setArchiveOpen(open: Boolean) = _state.update { it.copy(archiveOpen = open) }

    /** Called on app start and whenever the app comes back to the foreground. */
    fun onAppForeground() {
        if (_state.value.ready) runAutoArchive(settings.value.autoArchiveHours)
    }

    private fun runAutoArchive(hours: Int?) {
        val d = _state.value.data
        val (data, archived) = d.archiveStale(System.currentTimeMillis(), hours?.let { it * 3_600_000L }, keepTabId = d.selectedTabId)
        if (archived.isEmpty()) return
        archived.forEach { sessions.close(it) }   // engine state stays for a later restore
        _thumbnails.update { it - archived }
        _state.update { it.copy(data = data, live = it.live - archived) }
        afterSelectionChanged()
        Log.i("Drift", "Auto-archived ${archived.size} tabs")
    }

    fun restoreTab(tabId: String) {
        updateData { it.restoreTab(tabId, System.currentTimeMillis()) }
        afterSelectionChanged()
        _state.update { it.copy(archiveOpen = false, overviewOpen = false) }
    }

    fun deleteArchivedTab(tabId: String) {
        engineState.remove(tabId)
        updateData { d -> d.copy(tabs = d.tabs.filterNot { it.id == tabId && it.isArchived }) }
    }

    fun clearArchive() {
        val (data, removed) = _state.value.data.clearArchive()
        removed.forEach { engineState.remove(it) }
        _state.update { it.copy(data = data) }
        engineStateVersion.update { it + 1 }
    }

    fun setAutoArchiveHours(hours: Int?) = viewModelScope.launch {
        settingsRepo.setAutoArchiveHours(hours)
        runAutoArchive(hours)
    }

    fun setSidebarCollapsed(collapsed: Boolean) = viewModelScope.launch { settingsRepo.setSidebarCollapsed(collapsed) }

    // endregion

    fun closeTab(id: String, undoable: Boolean = true) {
        val s = _state.value
        val tab = s.data.tabs.firstOrNull { it.id == id } ?: return
        val ordered = s.openTabs
        val index = ordered.indexOfFirst { it.id == id }
        val nextSelected = if (s.data.selectedTabId != id) s.data.selectedTabId else {
            ordered.firstOrNull { it.id == tab.parentId }?.id
                ?: ordered.getOrNull(index + 1)?.id
                ?: ordered.getOrNull(index - 1)?.id
        }
        lastClosed = tab to engineState[id]
        sessions.close(id)
        engineState.remove(id)
        externalTabs.remove(id)
        _thumbnails.update { it - id }
        _state.update { st ->
            st.copy(
                live = st.live - id,
                fullscreen = if (st.data.selectedTabId == id) false else st.fullscreen,
                data = st.data.copy(
                    tabs = st.data.tabs.filterNot { it.id == id },
                    selectedTabId = nextSelected,
                    spaces = st.data.spaces.map { sp -> if (sp.lastActiveTabId == id) sp.copy(lastActiveTabId = nextSelected) else sp },
                ),
            )
        }
        nextSelected?.let { next -> s.data.tabs.firstOrNull { it.id == next }?.let(::ensureSession) }
        sessions.setActive(nextSelected)
        if (undoable) message("Tab geschlossen", "Rückgängig") { undoClose() }
    }

    private fun undoClose() {
        val (tab, state) = lastClosed ?: return
        lastClosed = null
        state?.let { engineState[tab.id] = it }
        updateData { d -> d.copy(tabs = d.tabs + tab, selectedTabId = tab.id) }
        ensureSession(tab)
        sessions.setActive(tab.id)
    }

    /** "Heute leeren": closes the unpinned tabs of the active space (pinned tabs and Essentials stay). */
    fun closeAllTabs() {
        val d = _state.value.data
        val ids = d.todayTabs(d.activeSpaceId).map { it.id }.toSet()
        ids.forEach { sessions.close(it); engineState.remove(it); externalTabs.remove(it) }
        _thumbnails.update { it - ids }
        _state.update { st ->
            val tabs = st.data.tabs.filterNot { it.id in ids }
            st.copy(live = st.live - ids, data = st.data.copy(tabs = tabs,
                selectedTabId = st.data.selectedTabId.takeUnless { it in ids },
                spaces = st.data.spaces.map { if (it.lastActiveTabId in ids) it.copy(lastActiveTabId = null) else it },
            ).let { data -> if (data.selectedTabId == null) data.copy(selectedTabId = data.orderedTabs(data.activeSpaceId).firstOrNull()?.id) else data })
        }
        afterSelectionChanged()
    }

    fun setOverviewOpen(open: Boolean) {
        if (open) captureThumbnail()
        _state.update { it.copy(overviewOpen = open) }
    }

    /** Address bar submit. [newTab] = the bar was opened via "Neuer Tab". */
    fun submit(input: String, newTab: Boolean) {
        val resolution = resolver.value.resolve(input) ?: return
        val selected = _state.value.selectedTab
        if (newTab || selected == null) {
            openTab(resolution.url)
        } else {
            ensureSession(selected).loadUri(resolution.url)
            updateTab(selected.id) { it.copy(url = resolution.url) }
        }
    }

    // endregion

    // region navigation

    private val selectedSession: GeckoSession? get() = _state.value.selectedTab?.let { sessions[it.id] }

    fun goBack() = selectedSession?.goBack()
    fun goForward() = selectedSession?.goForward()

    fun reloadOrStop() {
        val s = _state.value
        val tab = s.selectedTab ?: return
        val live = s.liveOf(tab.id)
        when {
            live.crashed -> selectTab(tab.id)
            live.loading -> sessions[tab.id]?.stop()
            else -> sessions[tab.id]?.reload()
        }
    }

    fun exitFullscreen() = selectedSession?.exitFullScreen()

    /** System back. Returns false when the app should go to the background. */
    fun onBack(): Boolean {
        val s = _state.value
        when {
            s.contextMenu != null -> dismissContextMenu()
            s.downloadsOpen -> setDownloadsOpen(false)
            s.archiveOpen -> setArchiveOpen(false)
            s.fullscreen -> exitFullscreen()
            s.overviewOpen -> setOverviewOpen(false)
            else -> {
                val tab = s.selectedTab ?: return false
                if (s.liveOf(tab.id).canGoBack) {
                    goBack()
                } else if (tab.parentId != null && s.data.tabs.any { it.id == tab.parentId }) {
                    // Opened from a link: back closes it and returns to the opener (like Chrome/Arc)
                    closeTab(tab.id)
                } else if (tab.id in externalTabs) {
                    closeTab(tab.id)
                    return false
                } else {
                    return false
                }
            }
        }
        return true
    }

    // endregion

    // region context menu & downloads

    fun dismissContextMenu() = _state.update { it.copy(contextMenu = null) }

    fun copyToClipboard(text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("Link", text))
    }

    fun shareCurrent() {
        val tab = _state.value.selectedTab ?: return
        activityBridge?.share(tab.title, null, tab.url)
    }

    fun shareUrl(url: String) = activityBridge?.share(null, null, url)

    /** "Link/Bild herunterladen" from the context menu: fetched with the tab's cookies via Gecko. */
    fun downloadUrl(url: String) {
        GeckoWebExecutor(runtime).fetch(WebRequest.Builder(url).build()).accept({ response ->
            if (response != null) startDownload(response, askFirst = false)
        }, { e -> message("Download fehlgeschlagen: ${e?.message ?: "?"}") })
    }

    private fun startDownload(response: WebResponse, askFirst: Boolean, tabId: String? = null) {
        fun go() {
            downloads.start(response)
            tabId?.let(::closeIfOnlyDownload)
            message("Download gestartet", "Anzeigen") { setDownloadsOpen(true) }
            viewModelScope.launch { askForNotificationsOnce() }
        }
        if (!askFirst) return go()
        val info = DownloadStorage.describe(response)
        val id = prompts.nextId()
        prompts.show(
            UiPrompt.Download(id, info.fileName, info.sizeBytes, hostOf(response.uri)) { ok ->
                prompts.answer(id)
                if (ok) go() else runCatching { response.body?.close() }
            },
        )
    }

    /**
     * A tab that was opened just for this download (link with target=_blank, link from another app)
     * shows nothing – close it like Chrome does. Tabs with a real page stay open.
     */
    private fun closeIfOnlyDownload(tabId: String) {
        val s = _state.value
        val tab = s.data.tabs.firstOrNull { it.id == tabId } ?: return
        if (tab.title.isBlank() && !s.liveOf(tabId).canGoBack) {
            closeTab(tabId, undoable = false)
        }
    }

    /** Android 13+: progress notifications need POST_NOTIFICATIONS – asked once, at the first download. */
    private suspend fun askForNotificationsOnce() {
        if (Build.VERSION.SDK_INT < 33 || settings.value.notificationsAsked) return
        settingsRepo.markNotificationsAsked()
        activityBridge?.requestAndroidPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
    }

    fun setDownloadsOpen(open: Boolean) = _state.update { it.copy(downloadsOpen = open) }

    fun pauseDownload(id: String) = downloads.pause(id)
    fun resumeDownload(id: String) = downloads.resume(id)
    fun cancelDownload(id: String) = downloads.cancel(id)
    fun removeDownload(id: String) = downloads.remove(id)
    fun clearDownloads() = downloads.clearFinished()

    fun openDownload(item: DownloadItem) {
        val uri = item.targetUri?.let(Uri::parse) ?: return message("Datei nicht mehr vorhanden")
        openFile(uri, item.mimeType)
    }

    fun shareDownload(item: DownloadItem) {
        val uri = item.targetUri?.let(Uri::parse) ?: return
        val send = Intent(Intent.ACTION_SEND).setType(item.mimeType)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(
            Intent.createChooser(send, item.fileName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    /** Opens the system's Downloads app ("Im Ordner anzeigen"). */
    fun showDownloadFolder() {
        try {
            context.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            message("Keine Datei-App gefunden")
        }
    }

    private fun openFile(uri: Uri, mime: String) {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            message("Keine App zum Öffnen gefunden")
        } catch (_: SecurityException) {
            message("Datei nicht mehr vorhanden")
        }
    }

    // endregion

    // region settings & data

    fun setSearchEngine(id: String) = viewModelScope.launch { settingsRepo.setSearchEngine(id) }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { settingsRepo.setThemeMode(mode) }
    fun setMaterialYou(enabled: Boolean) = viewModelScope.launch { settingsRepo.setMaterialYou(enabled) }
    fun addCustomBang(bang: Bang) = viewModelScope.launch {
        settingsRepo.setCustomBangs(settings.value.customBangs.filterNot { it.trigger == bang.trigger } + bang)
    }
    fun removeCustomBang(trigger: String) = viewModelScope.launch {
        settingsRepo.setCustomBangs(settings.value.customBangs.filterNot { it.trigger == trigger })
    }

    fun openUblockSettings() {
        val url = extensions.settingsUrl
        if (url == null) {
            message("uBlock Origin ist noch nicht installiert", "Erneut versuchen") { extensions.install() }
        } else {
            openTab(url)
        }
    }

    fun exportData(target: Uri) = viewModelScope.launch {
        runCatching {
            context.contentResolver.openOutputStream(target, "wt")!!.use { out ->
                out.write(store.exportJson(_state.value.data).toByteArray())
            }
        }.onSuccess { message("Daten exportiert") }
            .onFailure { message("Export fehlgeschlagen: ${it.message}") }
    }

    /** Import of an exported JSON file: [replace] = replace everything, otherwise merge by id. */
    fun importData(source: Uri, replace: Boolean) = viewModelScope.launch {
        val result = runCatching {
            val text = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(source)!!.use { it.readBytes().toString(Charsets.UTF_8) }
            }
            parseDriftData(text)
        }
        val imported = result.getOrElse { e ->
            message(if (e is UnsupportedSchemaException) e.message!! else "Import fehlgeschlagen: keine gültige Drift-Datei")
            return@launch
        }
        if (replace) {
            sessions.closeAll()
            engineState.clear()
            externalTabs.clear()
            _thumbnails.value = emptyMap()
            _state.update { it.copy(data = imported, live = emptyMap()) }
        } else {
            _state.update { it.copy(data = it.data.mergedWith(imported)) }
        }
        afterSelectionChanged()
        val d = _state.value.data
        message("Importiert: ${d.spaces.size} Spaces, ${d.tabs.count { !it.isArchived }} Tabs, ${d.essentials.size} Essentials")
    }

    /** Called from Activity.onStop: write immediately, independent of the ViewModel's lifetime. */
    fun flush() {
        val data = _state.value.data
        val engine = engineState.toMap()
        DriftApp.appScope.launch { runCatching { store.save(data, engine) } }
    }

    private fun captureThumbnail() {
        val id = _state.value.data.selectedTabId ?: return
        val view = geckoView.get() ?: return
        if (view.session == null) return
        runCatching {
            view.capturePixels().accept({ bmp ->
                if (bmp != null && bmp.width > 0) {
                    val w = (bmp.width / 3).coerceAtLeast(1)
                    val h = (bmp.height / 3).coerceAtLeast(1)
                    val small = bmp.scale(w, h)
                    if (small !== bmp) bmp.recycle()
                    _thumbnails.update { it + (id to small) }
                }
            }, { })
        }
    }

    // endregion

    // region TabEvents (from Gecko)

    override fun onLocationChange(tabId: String, url: String) {
        if (url == "about:blank" && _state.value.data.tabs.firstOrNull { it.id == tabId }?.url?.let { it != "about:blank" } == true) return
        updateTab(tabId) { it.copy(url = url) }
    }

    override fun onTitleChange(tabId: String, title: String) {
        if (title.isNotBlank()) restoredBlankTabs.remove(tabId)
        updateTab(tabId) { it.copy(title = title) }
    }

    override fun onProgress(tabId: String, progress: Int, loading: Boolean) {
        updateLive(tabId) { it.copy(progress = progress, loading = loading) }
        if (!loading) _state.value.data.tabs.firstOrNull { it.id == tabId }?.let { requestFavicon(it.url) }
    }

    /** Loads the site icon and remembers its URL on every tab/essential of that host (portable field). */
    fun requestFavicon(url: String) {
        if (!url.startsWith("http")) return
        favicons.request(url) { host, iconUrl ->
            updateData { d ->
                d.copy(
                    tabs = d.tabs.map { if (it.faviconUrl == null && FaviconStore.hostKey(it.url) == host) it.copy(faviconUrl = iconUrl) else it },
                    essentials = d.essentials.map { if (it.faviconUrl == null && FaviconStore.hostKey(it.url) == host) it.copy(faviconUrl = iconUrl) else it },
                )
            }
        }
    }

    override fun onNavigationState(tabId: String, canGoBack: Boolean?, canGoForward: Boolean?) =
        updateLive(tabId) { it.copy(canGoBack = canGoBack ?: it.canGoBack, canGoForward = canGoForward ?: it.canGoForward) }

    override fun onSecurityChange(tabId: String, secure: Boolean) = updateLive(tabId) { it.copy(secure = secure) }

    override fun onSessionState(tabId: String, state: String) {
        engineState[tabId] = state
        engineStateVersion.update { it + 1 }
    }

    override fun onFullScreen(tabId: String, fullScreen: Boolean) {
        if (tabId != _state.value.data.selectedTabId && fullScreen) return
        _state.update { it.copy(fullscreen = fullScreen, fullscreenLandscape = if (fullScreen) it.fullscreenLandscape else null) }
    }

    override fun onMediaFullscreen(tabId: String, landscape: Boolean?) {
        if (tabId == _state.value.data.selectedTabId) _state.update { it.copy(fullscreenLandscape = landscape) }
    }

    override fun onNewWindow(parentTabId: String, uri: String): GeckoSession =
        openTabForEngine(uri.ifBlank { "about:blank" }, select = true, parentId = parentTabId, geckoOpens = true)

    override fun onCloseRequest(tabId: String) = closeTab(tabId)

    override fun onDownload(tabId: String, response: WebResponse) {
        if (restoredBlankTabs.remove(tabId)) {
            // Session restore re-requested a download URL: never start/ask again, just tidy up
            runCatching { response.body?.close() }
            closeTab(tabId, undoable = false)
            return
        }
        startDownload(response, askFirst = true, tabId = tabId)
    }

    override fun onContextMenu(tabId: String, element: GeckoSession.ContentDelegate.ContextElement) {
        val media = element.srcUri?.takeIf { element.type != GeckoSession.ContentDelegate.ContextElement.TYPE_NONE }
        if (element.linkUri == null && media == null) return
        _state.update {
            it.copy(
                contextMenu = ContextMenuState(
                    tabId = tabId,
                    linkUrl = element.linkUri,
                    mediaUrl = media,
                    isImage = element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE,
                    title = element.title ?: element.linkText ?: element.altText,
                ),
            )
        }
    }

    override fun onCrash(tabId: String) {
        Log.w("Drift", "Content process of tab $tabId crashed")
        sessions.close(tabId)
        updateLive(tabId) { LiveTab(crashed = true) }
    }

    override fun onExternalLink(tabId: String, uri: String): Boolean {
        val intent = try {
            if (uri.startsWith("intent:")) {
                Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                    // Never let a web page target a specific (possibly non-exported) component
                    component = null
                    selector = null
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
            }
        } catch (_: Exception) {
            return true
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            val fallback = intent.getStringExtra("browser_fallback_url")
            if (fallback != null && (fallback.startsWith("https://") || fallback.startsWith("http://"))) {
                sessions[tabId]?.loadUri(fallback)
            } else {
                message("Keine App für diesen Link gefunden")
            }
        }
        return true
    }

    // endregion

    override fun onCleared() {
        sessions.closeAll()
        super.onCleared()
    }
}
