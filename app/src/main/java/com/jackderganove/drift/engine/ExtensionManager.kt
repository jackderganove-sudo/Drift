package com.jackderganove.drift.engine

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

sealed interface UboStatus {
    data object Checking : UboStatus
    data object Installing : UboStatus
    data class Installed(val version: String) : UboStatus
    data class Failed(val reason: String) : UboStatus
}

/**
 * Installs uBlock Origin from addons.mozilla.org on first start – silently, the permission prompt
 * is answered by us – and keeps it updated. Other extensions still get a confirmation dialog.
 */
class ExtensionManager(
    private val runtime: GeckoRuntime,
    private val queue: PromptQueue,
    /** Opens a new Drift tab for an extension (tabs.create / options page) and returns its session. */
    private val openTab: (url: String?, select: Boolean) -> GeckoSession,
) {
    private val controller: WebExtensionController get() = runtime.webExtensionController

    private val _status = MutableStateFlow<UboStatus>(UboStatus.Checking)
    val status: StateFlow<UboStatus> = _status

    var ublock: WebExtension? = null
        private set

    fun start(checkForUpdate: Boolean) {
        controller.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                dataCollectionPermissions: Array<out String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse> {
                if (extension.id == UBO_ID) {
                    // Allowed in private tabs too (Fire tabs in phase 3), no data collection
                    return GeckoResult.fromValue(WebExtension.PermissionPromptResponse(true, true, false))
                }
                val result = GeckoResult<WebExtension.PermissionPromptResponse>()
                val id = queue.nextId()
                queue.show(
                    UiPrompt.ExtensionInstall(
                        id,
                        extension.metaData.name ?: extension.id,
                        (permissions.toList() + origins.toList()),
                    ) { ok ->
                        queue.answer(id)
                        result.complete(WebExtension.PermissionPromptResponse(ok, false, false))
                    },
                )
                return result
            }

            override fun onUpdatePrompt(
                extension: WebExtension,
                newPermissions: Array<out String>,
                newOrigins: Array<out String>,
                newDataCollectionPermissions: Array<out String>,
            ): GeckoResult<AllowOrDeny> =
                GeckoResult.fromValue(if (extension.id == UBO_ID) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
        })

        controller.list().accept({ list ->
            val existing = list?.firstOrNull { it.id == UBO_ID }
            if (existing != null) {
                register(existing)
                if (checkForUpdate) update(existing)
            } else {
                install()
            }
        }, { e ->
            Log.w(TAG, "Listing extensions failed", e)
            install()
        })
    }

    fun install() {
        _status.value = UboStatus.Installing
        controller.install(UBO_XPI, WebExtensionController.INSTALLATION_METHOD_MANAGER).accept({ ext ->
            if (ext != null) register(ext)
        }, { e ->
            Log.w(TAG, "uBlock Origin install failed", e)
            val code = (e as? WebExtension.InstallException)?.code
            _status.value = UboStatus.Failed(
                if (code == WebExtension.InstallException.ErrorCodes.ERROR_NETWORK_FAILURE) "Keine Verbindung" else (e?.message ?: "Unbekannter Fehler"),
            )
        })
    }

    private fun update(ext: WebExtension) {
        controller.update(ext).accept({ updated -> if (updated != null) register(updated) }, { e ->
            Log.i(TAG, "uBO update check failed: ${e?.message}")
        })
    }

    private fun register(ext: WebExtension) {
        ublock = ext
        _status.value = UboStatus.Installed(ext.metaData.version)
        ext.setTabDelegate(object : WebExtension.TabDelegate {
            override fun onNewTab(source: WebExtension, createDetails: WebExtension.CreateTabDetails): GeckoResult<GeckoSession> =
                GeckoResult.fromValue(openTab(null, createDetails.active != false))

            override fun onOpenOptionsPage(source: WebExtension) {
                source.metaData.optionsPageUrl?.let { url -> openTab(url, true) }
            }
        })
    }

    /** uBO's dashboard ("Einstellungen von uBlock Origin"). */
    val settingsUrl: String? get() = ublock?.metaData?.optionsPageUrl

    companion object {
        private const val TAG = "DriftExtensions"
        const val UBO_ID = "uBlock0@raymondhill.net"
        const val UBO_XPI = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
    }
}
