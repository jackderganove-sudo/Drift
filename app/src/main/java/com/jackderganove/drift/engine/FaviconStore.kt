package com.jackderganove.drift.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.core.graphics.scale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Site icons for the sidebar and Essentials, keyed by host. Fetched straight from the site
 * (apple-touch-icon, then favicon.ico) through Gecko – no third-party favicon service that would
 * learn the browsing history – and cached as small PNGs in filesDir/favicons.
 */
class FaviconStore(context: Context, private val runtime: GeckoRuntime) {
    private val dir = File(context.filesDir, "favicons").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _icons = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val icons: StateFlow<Map<String, Bitmap>> = _icons

    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    /** host → time of the last failed attempt (retry after a day) */
    private val misses = ConcurrentHashMap<String, Long>()

    /** Makes sure the icon for [url]'s host gets loaded; [onFound] receives the icon URL that worked. */
    fun request(url: String, onFound: (host: String, iconUrl: String) -> Unit = { _, _ -> }) {
        val host = hostKey(url) ?: return
        if (_icons.value.containsKey(host)) return
        if ((misses[host] ?: 0L) > System.currentTimeMillis() - 24 * 3600_000L) return
        if (!inFlight.add(host)) return
        scope.launch {
            try {
                val cached = File(dir, "$host.png")
                if (cached.isFile) {
                    BitmapFactory.decodeFile(cached.path)?.let { bmp -> _icons.update { it + (host to bmp) }; return@launch }
                }
                val scheme = if (url.startsWith("http://")) "http" else "https"
                val siteHost = Uri.parse(url).host ?: host
                for (path in listOf("/apple-touch-icon.png", "/favicon.ico")) {
                    val iconUrl = "$scheme://$siteHost$path"
                    val bmp = fetchBitmap(iconUrl) ?: continue
                    val small = if (bmp.width > SIZE || bmp.height > SIZE) bmp.scale(SIZE, SIZE) else bmp
                    runCatching { cached.outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) } }
                    _icons.update { it + (host to small) }
                    withContext(Dispatchers.Main) { onFound(host, iconUrl) }
                    return@launch
                }
                misses[host] = System.currentTimeMillis()
            } finally {
                inFlight.remove(host)
            }
        }
    }

    private suspend fun fetchBitmap(url: String): Bitmap? = withTimeoutOrNull(10_000) {
        val response: WebResponse = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<WebResponse?> { cont ->
                GeckoWebExecutor(runtime).fetch(WebRequest.Builder(url).build())
                    .accept({ cont.resume(it) }, { cont.resume(null) })
            }
        } ?: return@withTimeoutOrNull null
        if (response.statusCode !in 200..299) return@withTimeoutOrNull null
        runCatching {
            response.body?.use { input ->
                val bytes = input.readBytes()
                if (bytes.size > MAX_BYTES) null else BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        }.onFailure { Log.d(TAG, "icon $url: ${it.message}") }.getOrNull()?.takeIf { it.width >= 16 }
    }

    companion object {
        private const val TAG = "DriftFavicons"
        private const val SIZE = 96
        private const val MAX_BYTES = 512 * 1024

        fun hostKey(url: String): String? = runCatching { Uri.parse(url).host }.getOrNull()
            ?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotBlank() && it.all { c -> c.isLetterOrDigit() || c == '.' || c == '-' } }
    }
}
