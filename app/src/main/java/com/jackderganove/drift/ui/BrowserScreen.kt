package com.jackderganove.drift.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jackderganove.drift.R
import com.jackderganove.drift.browser.BrowserViewModel
import com.jackderganove.drift.engine.UboStatus
import com.jackderganove.drift.engine.downloads.DownloadStatus
import com.jackderganove.drift.engine.downloads.progressFraction
import com.jackderganove.drift.ui.tabs.TabActions
import com.jackderganove.drift.ui.tabs.TabGrid
import com.jackderganove.drift.ui.tabs.TabOverviewState
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

@Composable
fun BrowserScreen(vm: BrowserViewModel, onExitApp: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val resolver by vm.resolver.collectAsStateWithLifecycle()
    val prompts by vm.prompts.prompts.collectAsStateWithLifecycle()
    val thumbnails by vm.thumbnails.collectAsStateWithLifecycle()
    val ubo by vm.extensions.status.collectAsStateWithLifecycle()
    val downloads by vm.downloads.items.collectAsStateWithLifecycle()
    val running = downloads.filter { it.status == DownloadStatus.RUNNING }
    val downloadProgress: Float? = when {
        running.isEmpty() -> null
        running.any { it.totalBytes == null } -> Float.NaN
        else -> progressFraction(running.sumOf { it.downloadedBytes }, running.sumOf { it.totalBytes!! }) ?: Float.NaN
    }

    var edit by remember { mutableStateOf(AddressEditState()) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.messages.collect { msg ->
            // With an action Material 3 would default to "indefinite" – Drift's hints never stay forever
            val result = snackbar.showSnackbar(
                msg.text, msg.actionLabel, withDismissAction = false,
                duration = if (msg.actionLabel == null) SnackbarDuration.Short else SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) msg.action?.invoke()
        }
    }

    val selected = state.selectedTab
    val live = state.liveOf(selected?.id)

    fun startNewTab() {
        vm.setOverviewOpen(false)
        edit = AddressEditState(editing = true, newTab = true)
    }

    // Back: address bar → settings → browser (fullscreen, overview, history …) → leave app
    BackHandler {
        when {
            edit.editing -> edit = AddressEditState()
            settingsOpen -> settingsOpen = false
            !vm.onBack() -> onExitApp()
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .then(
                    if (state.fullscreen) Modifier else Modifier.windowInsetsPadding(
                        WindowInsets.ime.union(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom),
                    ),
                ),
        ) {
            if (!state.fullscreen) Spacer(Modifier.statusBarsPadding())
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (selected != null) {
                    GeckoHost(
                        session = vm.sessionFor(selected.id),
                        clearColor = MaterialTheme.colorScheme.background.toArgb(),
                        onView = vm::attachView,
                    )
                    if (live.crashed) CrashedOverlay(onReload = vm::reloadOrStop)
                } else if (state.ready) {
                    StartPage(ubo, onStart = { startNewTab() })
                }
            }
            if (!state.fullscreen) {
                AddressBar(
                    url = selected?.url,
                    secure = live.secure,
                    progress = live.progress,
                    loading = live.loading,
                    tabCount = state.openTabs.size,
                    edit = edit,
                    pendingBang = if (edit.editing) resolver.pendingBang(edit.text.text) else null,
                    onEditChange = { edit = it },
                    onSubmit = vm::submit,
                    onReloadOrStop = vm::reloadOrStop,
                    onTabsClick = { vm.setOverviewOpen(true) },
                    onMenuClick = { menuOpen = true },
                    onSwipeTab = vm::switchSpaceAdjacent,
                    downloadProgress = downloadProgress,
                    onDownloadsClick = { vm.setDownloadsOpen(true) },
                )
            }
        }

        AnimatedVisibility(
            visible = state.overviewOpen,
            enter = slideInVertically { it / 3 } + fadeIn(),
            exit = slideOutVertically { it / 3 } + fadeOut(),
        ) {
            TabGrid(
                state = TabOverviewState(state.openTabs, state.data.selectedTabId, thumbnails),
                actions = object : TabActions {
                    override fun select(id: String) = vm.selectTab(id)
                    override fun close(id: String) = vm.closeTab(id)
                    override fun newTab() = startNewTab()
                    override fun closeAll() = vm.closeAllTabs()
                    override fun dismiss() = vm.setOverviewOpen(false)
                },
            )
        }

        AnimatedVisibility(
            visible = state.downloadsOpen,
            enter = slideInVertically { it / 3 } + fadeIn(),
            exit = slideOutVertically { it / 3 } + fadeOut(),
        ) {
            DownloadsScreen(
                items = downloads,
                actions = DownloadActions(
                    open = vm::openDownload,
                    share = vm::shareDownload,
                    showFolder = vm::showDownloadFolder,
                    pause = vm::pauseDownload,
                    resume = vm::resumeDownload,
                    cancel = vm::cancelDownload,
                    remove = vm::removeDownload,
                    clear = vm::clearDownloads,
                    close = { vm.setDownloadsOpen(false) },
                ),
            )
        }

        AnimatedVisibility(visible = settingsOpen, enter = fadeIn(), exit = fadeOut()) {
            SettingsScreen(
                settings = settings,
                ubo = ubo,
                actions = SettingsActions(
                    setEngine = { vm.setSearchEngine(it) },
                    setTheme = { vm.setThemeMode(it) },
                    setMaterialYou = { vm.setMaterialYou(it) },
                    addBang = { vm.addCustomBang(it) },
                    removeBang = { vm.removeCustomBang(it) },
                    openUblock = { settingsOpen = false; vm.openUblockSettings() },
                    reinstallUblock = { vm.extensions.install() },
                    export = { vm.exportData(it) },
                    close = { settingsOpen = false },
                ),
            )
        }

        SnackbarHost(
            snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(bottom = 72.dp),
        ) { data ->
            Snackbar(
                data,
                shape = MaterialTheme.shapes.large,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                actionColor = MaterialTheme.colorScheme.primary,
            )
        }

        PromptHost(prompts.firstOrNull())

        if (menuOpen) {
            MenuSheet(
                canGoBack = live.canGoBack,
                canGoForward = live.canGoForward,
                hasPage = selected != null,
                actions = MenuActions(
                    back = { vm.goBack() },
                    forward = { vm.goForward() },
                    reload = vm::reloadOrStop,
                    share = vm::shareCurrent,
                    newTab = { startNewTab() },
                    tabs = { vm.setOverviewOpen(true) },
                    downloads = { vm.setDownloadsOpen(true) },
                    copyLink = { selected?.url?.let(vm::copyToClipboard) },
                    ublock = vm::openUblockSettings,
                    settings = { settingsOpen = true },
                ),
                onDismiss = { menuOpen = false },
            )
        }

        state.contextMenu?.let { menu ->
            ContextMenuSheet(
                menu = menu,
                actions = ContextActions(
                    openInNewTab = { url, background -> vm.openTab(url, select = !background, parentId = menu.tabId) },
                    copy = vm::copyToClipboard,
                    share = vm::shareUrl,
                    download = vm::downloadUrl,
                ),
                onDismiss = vm::dismissContextMenu,
            )
        }
    }
}

/** The one GeckoView of the app; the selected tab's session is swapped in. */
@Composable
private fun GeckoHost(session: GeckoSession?, clearColor: Int, onView: (GeckoView?) -> Unit) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            GeckoView(ctx).apply {
                setBackgroundColor(clearColor)
                onView(this)
            }
        },
        update = { view ->
            if (view.session !== session) {
                if (session == null) {
                    view.releaseSession()
                } else {
                    view.setSession(session)
                    session.compositorController.setClearColor(clearColor)
                }
            }
        },
        onRelease = { view ->
            view.releaseSession()
            onView(null)
        },
    )
}

@Composable
private fun StartPage(ubo: UboStatus, onStart: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.size(140.dp))
        Text("Drift", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.SemiBold, color = colors.onBackground)
        Spacer(Modifier.height(8.dp))
        Text(
            "Tippe unten auf die Leiste, um zu suchen.\n!yt, !w, !gh und Co. funktionieren offline.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onStart) { Text("Los geht's") }
        Spacer(Modifier.height(32.dp))
        val status = when (ubo) {
            UboStatus.Checking -> null
            UboStatus.Installing -> "uBlock Origin wird eingerichtet …"
            is UboStatus.Installed -> "uBlock Origin aktiv"
            is UboStatus.Failed -> "uBlock Origin: ${ubo.reason}"
        }
        status?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant) }
    }
}

@Composable
private fun CrashedOverlay(onReload: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Dieser Tab ist abgestürzt", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onReload) { Text("Neu laden") }
    }
}
