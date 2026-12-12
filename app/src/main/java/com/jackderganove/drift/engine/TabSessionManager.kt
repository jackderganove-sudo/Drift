package com.jackderganove.drift.engine

import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.ContentDelegate
import org.mozilla.geckoview.GeckoSession.NavigationDelegate
import org.mozilla.geckoview.GeckoSession.ProgressDelegate
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebResponse

/** Callbacks from Gecko, always on the main thread, already mapped to Drift tab ids. */
interface TabEvents {
    fun onLocationChange(tabId: String, url: String)
    fun onTitleChange(tabId: String, title: String)
    fun onProgress(tabId: String, progress: Int, loading: Boolean)
    fun onNavigationState(tabId: String, canGoBack: Boolean? = null, canGoForward: Boolean? = null)
    fun onSecurityChange(tabId: String, secure: Boolean)
    fun onSessionState(tabId: String, state: String)
    fun onFullScreen(tabId: String, fullScreen: Boolean)
    fun onMediaFullscreen(tabId: String, landscape: Boolean?)
    fun onNewWindow(parentTabId: String, uri: String): GeckoSession?
    fun onCloseRequest(tabId: String)
    fun onDownload(tabId: String, response: WebResponse)
    fun onContextMenu(tabId: String, element: ContentDelegate.ContextElement)
    fun onCrash(tabId: String)
    /** Links to other apps (mailto:, tel:, intent:, market: …). Returns true if handled. */
    fun onExternalLink(tabId: String, uri: String): Boolean
}

/**
 * Owns the GeckoSession of every open tab (tab id → session). The UI never touches sessions directly.
 */
class TabSessionManager(
    private val runtime: GeckoRuntime,
    private val events: TabEvents,
    private val promptDelegate: GeckoSession.PromptDelegate,
    private val permissionDelegate: GeckoSession.PermissionDelegate,
) {
    private val sessions = LinkedHashMap<String, GeckoSession>()

    operator fun get(tabId: String): GeckoSession? = sessions[tabId]

    fun has(tabId: String) = sessions.containsKey(tabId)

    /** New session for [tabId]. Opened unless Gecko wants to open it itself (window.open, tabs.create). */
    fun create(tabId: String, open: Boolean = true, privateMode: Boolean = false): GeckoSession {
        sessions.remove(tabId)?.close()
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(privateMode)
            .useTrackingProtection(true)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            .suspendMediaWhenInactive(false)
            .allowJavascript(true)
            .build()
        val session = GeckoSession(settings)
        attachDelegates(tabId, session)
        if (open) session.open(runtime)
        sessions[tabId] = session
        return session
    }

    /** Opens a session for a tab restored from disk: Gecko history if we have it, else just the URL. */
    fun restore(tabId: String, url: String, engineState: String?): GeckoSession {
        val session = create(tabId)
        val state = engineState?.let { runCatching { GeckoSession.SessionState.fromString(it) }.getOrNull() }
        if (state != null) session.restoreState(state) else session.loadUri(url)
        return session
    }

    fun close(tabId: String) {
        sessions.remove(tabId)?.close()
    }

    fun closeAll() {
        sessions.values.forEach { it.close() }
        sessions.clear()
    }

    fun setActive(selectedTabId: String?) {
        sessions.forEach { (id, s) -> if (s.isOpen) s.setActive(id == selectedTabId) }
    }

    private fun attachDelegates(tabId: String, session: GeckoSession) {
        session.promptDelegate = promptDelegate
        session.permissionDelegate = permissionDelegate

        session.navigationDelegate = object : NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                if (url != null) events.onLocationChange(tabId, url)
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) =
                events.onNavigationState(tabId, canGoBack = canGoBack)

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) =
                events.onNavigationState(tabId, canGoForward = canGoForward)

            override fun onLoadRequest(session: GeckoSession, request: NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                val scheme = request.uri.substringBefore(':').lowercase()
                if (scheme in WEB_SCHEMES) return null
                return GeckoResult.fromValue(
                    if (events.onExternalLink(tabId, request.uri)) AllowOrDeny.DENY else AllowOrDeny.ALLOW,
                )
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? =
                events.onNewWindow(tabId, uri)?.let { GeckoResult.fromValue(it) }
        }

        session.progressDelegate = object : ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) = events.onProgress(tabId, 5, true)
            override fun onPageStop(session: GeckoSession, success: Boolean) {
                // No URL in the log; the CI smoke test waits for this line
                android.util.Log.i("DriftPage", "stop success=$success")
                events.onProgress(tabId, 100, false)
            }
            override fun onProgressChange(session: GeckoSession, progress: Int) =
                events.onProgress(tabId, progress, progress < 100)

            override fun onSecurityChange(session: GeckoSession, securityInfo: ProgressDelegate.SecurityInformation) =
                events.onSecurityChange(tabId, securityInfo.isSecure)

            override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) =
                events.onSessionState(tabId, sessionState.toString())
        }

        session.contentDelegate = object : ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) = events.onTitleChange(tabId, title.orEmpty())
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) = events.onFullScreen(tabId, fullScreen)
            override fun onCloseRequest(session: GeckoSession) = events.onCloseRequest(tabId)
            override fun onExternalResponse(session: GeckoSession, response: WebResponse) = events.onDownload(tabId, response)
            override fun onContextMenu(session: GeckoSession, screenX: Int, screenY: Int, element: ContentDelegate.ContextElement) =
                events.onContextMenu(tabId, element)

            override fun onCrash(session: GeckoSession) = events.onCrash(tabId)
            override fun onKill(session: GeckoSession) = events.onCrash(tabId)
        }

        session.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onFullscreen(
                session: GeckoSession,
                mediaSession: MediaSession,
                enabled: Boolean,
                meta: MediaSession.ElementMetadata?,
            ) {
                val landscape = if (enabled && meta != null && meta.width > 0 && meta.height > 0) meta.width > meta.height else null
                events.onMediaFullscreen(tabId, landscape)
            }
        }
    }

    companion object {
        private val WEB_SCHEMES = setOf(
            "http", "https", "about", "data", "blob", "file", "moz-extension", "resource", "chrome", "view-source", "javascript",
        )
    }
}
