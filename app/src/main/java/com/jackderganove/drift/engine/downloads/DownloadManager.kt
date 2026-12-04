package com.jackderganove.drift.engine.downloads

import android.content.Context
import android.net.Uri
import android.util.Log
import com.jackderganove.drift.engine.GeckoEngine
import com.jackderganove.drift.model.DriftJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Process-wide owner of all downloads (lives longer than the Activity/ViewModel; the
 * [DownloadService] keeps the process in the foreground while something is RUNNING).
 *
 * The copy loop reads the Gecko response in 64 KiB blocks and publishes progress at most
 * ~4×/s ([ProgressTracker]). Pause/retry resume with an HTTP Range request when the server
 * supports it (206), otherwise the file is written again from the start.
 */
class DownloadManager private constructor(context: Context) {
    private val app = context.applicationContext
    private val storage = DownloadStorage(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val historyFile = File(app.filesDir, "downloads.json")
    private val serializer = ListSerializer(DownloadItem.serializer())

    private val _items = MutableStateFlow(loadHistory())
    /** Newest first. */
    val items: StateFlow<List<DownloadItem>> = _items

    private val _finished = MutableSharedFlow<DownloadItem>(extraBufferCapacity = 16)
    /** Emits each download once when it completes. */
    val finished: SharedFlow<DownloadItem> = _finished

    private val jobs = ConcurrentHashMap<String, Job>()
    private val streams = ConcurrentHashMap<String, InputStream>()

    init {
        // Persist at most once per second (StateFlow conflates the rest)
        scope.launch {
            _items.collect { list ->
                runCatching { writeHistory(list) }.onFailure { Log.w(TAG, "Saving downloads.json failed", it) }
                delay(1000)
            }
        }
    }

    fun get(id: String): DownloadItem? = _items.value.firstOrNull { it.id == id }

    /** New download from a response Gecko already opened (onExternalResponse or a fetch). */
    fun start(response: WebResponse): String {
        val info = DownloadStorage.describe(response)
        val now = System.currentTimeMillis()
        val item = DownloadItem(
            id = UUID.randomUUID().toString(),
            fileName = info.fileName,
            mimeType = info.mimeType,
            sourceUrl = response.uri,
            totalBytes = info.sizeBytes,
            createdAt = now,
        )
        _items.update { listOf(item) + it }
        launchCopy(item.id, response)
        return item.id
    }

    fun pause(id: String) {
        val item = get(id) ?: return
        if (!item.status.canTransitionTo(DownloadStatus.PAUSED)) return
        update(id) { it.transition(DownloadStatus.PAUSED, now()) }
        stopJob(id)
    }

    /** Resume a paused download or retry a failed/cancelled one. */
    fun resume(id: String) {
        val item = get(id) ?: return
        if (!item.status.canTransitionTo(DownloadStatus.RUNNING)) return
        update(id) { it.transition(DownloadStatus.RUNNING, now()) }
        launchCopy(id, response = null)
    }

    fun cancel(id: String) {
        val item = get(id) ?: return
        if (!item.status.canTransitionTo(DownloadStatus.CANCELLED)) return
        update(id) { it.transition(DownloadStatus.CANCELLED, now()) }
        if (jobs.containsKey(id)) stopJob(id) else discardPartial(id)
    }

    fun cancelAll() = _items.value.filter { it.status == DownloadStatus.RUNNING }.forEach { cancel(it.id) }

    /** Removes the entry. A finished file stays in the Download folder; partial files are deleted. */
    fun remove(id: String) {
        val item = get(id) ?: return
        if (item.status == DownloadStatus.RUNNING) cancel(id)
        if (item.status != DownloadStatus.COMPLETED) item.targetUri?.let { storage.delete(Uri.parse(it)) }
        _items.update { list -> list.filterNot { it.id == id } }
    }

    /** "Liste leeren": everything except running/paused downloads. */
    fun clearFinished() {
        _items.value.filter { it.status != DownloadStatus.RUNNING && it.status != DownloadStatus.PAUSED }
            .forEach { remove(it.id) }
    }

    val hasRunning: Boolean get() = _items.value.any { it.status == DownloadStatus.RUNNING }

    // region copy loop

    private fun launchCopy(id: String, response: WebResponse?) {
        jobs.remove(id)?.cancel()
        DownloadService.start(app)
        jobs[id] = scope.launch {
            var tracker: ProgressTracker? = null
            var retryWithFreshRequest = false
            try {
                val before = get(id) ?: return@launch
                val existing = before.targetUri?.let(Uri::parse)?.takeIf { storage.exists(it) }
                val resp = response ?: fetch(before.sourceUrl, rangeFrom = before.downloadedBytes.takeIf { existing != null && it > 0 })
                if (resp.statusCode !in 200..299) error("Server antwortet mit HTTP ${resp.statusCode}")
                val append = response == null && existing != null && resp.statusCode == 206
                val info = DownloadStorage.describe(resp)

                val target = existing ?: storage.create(before.fileName, before.mimeType).let { t ->
                    update(id) { it.copy(targetUri = t.uri.toString(), fileName = t.displayName) }
                    t.uri
                }
                val startBytes = if (append) before.downloadedBytes else 0L
                update(id) { it.copy(downloadedBytes = startBytes, totalBytes = info.sizeBytes ?: it.totalBytes.takeIf { append }) }

                val body = resp.body ?: error("Leere Antwort")
                resp.setReadTimeoutMillis(READ_TIMEOUT_MS)
                streams[id] = body
                val t = ProgressTracker(startBytes).also { tracker = it }
                body.use { input ->
                    storage.openOutput(target, append).use { out ->
                        val buffer = ByteArray(BLOCK_SIZE)
                        while (true) {
                            ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            if (t.add(n)) {
                                update(id) { it.copy(downloadedBytes = t.bytes, bytesPerSecond = t.bytesPerSecond, updatedAt = now()) }
                            }
                        }
                    }
                }
                ensureActive()
                val total = get(id)?.totalBytes
                if (total != null && t.bytes < total) error("Verbindung abgebrochen")
                val finalName = storage.finish(target)
                update(id) { it.copy(downloadedBytes = t.bytes, fileName = finalName ?: it.fileName).transition(DownloadStatus.COMPLETED, now()) }
                get(id)?.let { _finished.tryEmit(it) }
            } catch (e: Exception) {
                val bytes = tracker?.bytes
                val current = get(id)
                if (current?.status == DownloadStatus.RUNNING && response != null && e is java.io.IOException) {
                    // Gecko's original stream died (e.g. the confirmation dialog stayed open too long):
                    // continue once with a fresh request (Range) before reporting a failure.
                    Log.i(TAG, "Download $id: original stream broke (${e.message}), retrying with a new request")
                    update(id) { it.copy(downloadedBytes = bytes ?: it.downloadedBytes) }
                    retryWithFreshRequest = true
                } else if (current?.status == DownloadStatus.RUNNING) {
                    // A real error (not pause/cancel, those already changed the status)
                    Log.w(TAG, "Download $id failed", e)
                    update(id) { it.copy(downloadedBytes = bytes ?: it.downloadedBytes).transition(DownloadStatus.FAILED, now(), e.userMessage()) }
                } else if (bytes != null && current?.status == DownloadStatus.PAUSED) {
                    update(id) { it.copy(downloadedBytes = bytes) }
                }
            } finally {
                streams.remove(id)
                jobs.remove(id)
                if (get(id)?.status == DownloadStatus.CANCELLED) discardPartial(id)
            }
            if (retryWithFreshRequest && get(id)?.status == DownloadStatus.RUNNING) launchCopy(id, response = null)
        }
    }

    private fun stopJob(id: String) {
        // The blocking read() does not react to coroutine cancellation – closing the stream does.
        streams.remove(id)?.let { s -> scope.launch { runCatching { s.close() } } }
        jobs[id]?.cancel()
    }

    private fun discardPartial(id: String) {
        get(id)?.targetUri?.let { storage.delete(Uri.parse(it)) }
        update(id) { it.copy(targetUri = null, downloadedBytes = 0, totalBytes = null) }
    }

    private suspend fun fetch(url: String, rangeFrom: Long?): WebResponse = withContext(Dispatchers.Main) {
        val request = WebRequest.Builder(url).apply {
            if (rangeFrom != null) header("Range", "bytes=$rangeFrom-")
        }.build()
        suspendCancellableCoroutine { cont ->
            GeckoWebExecutor(GeckoEngine.runtime(app)).fetch(request).accept(
                { r -> if (r != null) cont.resume(r) else cont.resumeWithException(IllegalStateException("Keine Antwort")) },
                { e -> cont.resumeWithException(e ?: IllegalStateException("Netzwerkfehler")) },
            )
        }
    }

    // endregion

    private fun update(id: String, block: (DownloadItem) -> DownloadItem) =
        _items.update { list -> list.map { if (it.id == id) block(it) else it } }

    private fun loadHistory(): List<DownloadItem> = runCatching {
        if (!historyFile.isFile) return emptyList()
        val now = now()
        DriftJson.decodeFromString(serializer, historyFile.readText()).map { it.afterRestart(now) }
    }.getOrElse {
        Log.w(TAG, "downloads.json unreadable", it)
        emptyList()
    }

    private fun writeHistory(list: List<DownloadItem>) {
        val tmp = File(historyFile.parentFile, historyFile.name + ".tmp")
        tmp.writeText(DriftJson.encodeToString(serializer, list))
        if (!tmp.renameTo(historyFile)) {
            historyFile.delete()
            tmp.renameTo(historyFile)
        }
    }

    private fun Exception.userMessage(): String = when {
        this is java.net.SocketTimeoutException || message?.contains("timeout", true) == true -> "Zeitüberschreitung"
        this is java.io.IOException && message.isNullOrBlank() -> "Verbindung abgebrochen"
        else -> message?.take(120) ?: javaClass.simpleName
    }

    companion object {
        private const val TAG = "DriftDownloads"
        private const val BLOCK_SIZE = 64 * 1024
        private const val READ_TIMEOUT_MS = 60_000L

        @Volatile
        private var instance: DownloadManager? = null

        fun get(context: Context): DownloadManager =
            instance ?: synchronized(this) { instance ?: DownloadManager(context).also { instance = it } }

        private fun now() = System.currentTimeMillis()
    }
}
