package com.jackderganove.drift.engine

import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission
import org.mozilla.geckoview.GeckoSession.PermissionDelegate.MediaSource

/**
 * Website permissions: first Gecko asks for the Android runtime permission (camera, mic, location),
 * then for the per-site decision, which we ask the user with a Drift dialog. Gecko persists the
 * answer per site (except in private sessions).
 */
class PermissionHandler(
    private val queue: PromptQueue,
    private val scope: CoroutineScope,
    private val bridge: () -> ActivityBridge?,
) : PermissionDelegate {

    override fun onAndroidPermissionsRequest(
        session: GeckoSession,
        permissions: Array<out String>?,
        callback: PermissionDelegate.Callback,
    ) {
        val activity = bridge()
        if (permissions.isNullOrEmpty() || activity == null) {
            callback.reject()
            return
        }
        scope.launch {
            val granted = runCatching { activity.requestAndroidPermissions(arrayOf(*permissions)) }.getOrDefault(false)
            if (granted) callback.grant() else callback.reject()
        }
    }

    override fun onContentPermissionRequest(session: GeckoSession, perm: ContentPermission): GeckoResult<Int> {
        val what = when (perm.permission) {
            PermissionDelegate.PERMISSION_GEOLOCATION -> "deinen Standort verwenden"
            PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> "dir Benachrichtigungen senden"
            PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> "geschützte Inhalte (DRM) abspielen"
            PermissionDelegate.PERMISSION_STORAGE_ACCESS -> "auf ihre Cookies zugreifen, während du ${perm.thirdPartyOrigin?.let(::hostOf) ?: "eine andere Seite"} besuchst"
            PermissionDelegate.PERMISSION_XR -> "Virtual Reality verwenden"
            PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS,
            PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> "auf Geräte in deinem lokalen Netzwerk zugreifen"
            // Silent decisions – no dialog for these
            PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW)
            PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> return GeckoResult.fromValue(ContentPermission.VALUE_ALLOW)
            PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE -> return GeckoResult.fromValue(ContentPermission.VALUE_DENY)
            else -> return GeckoResult.fromValue(ContentPermission.VALUE_PROMPT)
        }
        val result = GeckoResult<Int>()
        val id = queue.nextId()
        queue.show(
            UiPrompt.SitePermission(id, hostOf(perm.uri), what) { allow ->
                queue.answer(id)
                result.complete(if (allow) ContentPermission.VALUE_ALLOW else ContentPermission.VALUE_DENY)
            },
        )
        return result
    }

    override fun onMediaPermissionRequest(
        session: GeckoSession,
        uri: String,
        video: Array<out MediaSource>?,
        audio: Array<out MediaSource>?,
        callback: PermissionDelegate.MediaCallback,
    ) {
        val videoDevices = video.orEmpty().map { UiPrompt.MediaDevice(it.id, it.name ?: deviceLabel(it)) }
        val audioDevices = audio.orEmpty().map { UiPrompt.MediaDevice(it.id, it.name ?: deviceLabel(it)) }
        val id = queue.nextId()
        queue.show(
            UiPrompt.Media(id, hostOf(uri), videoDevices, audioDevices) { v, a, granted ->
                queue.answer(id)
                if (granted && (v != null || a != null)) callback.grant(v?.id, a?.id) else callback.reject()
            },
        )
    }

    private fun deviceLabel(source: MediaSource) = when (source.source) {
        MediaSource.SOURCE_CAMERA -> "Kamera"
        MediaSource.SOURCE_SCREEN -> "Bildschirm"
        MediaSource.SOURCE_MICROPHONE -> "Mikrofon"
        else -> "Gerät"
    }
}

fun hostOf(url: String): String = runCatching { Uri.parse(url).host }.getOrNull()?.removePrefix("www.") ?: url
