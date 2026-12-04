package com.jackderganove.drift.engine.downloads

import kotlinx.serialization.Serializable

/**
 * Download history entry. Stored in downloads.json (device-local, NOT part of the portable
 * DriftData model – downloads are files on this device and are never synced).
 */
@Serializable
enum class DownloadStatus {
    RUNNING, PAUSED, COMPLETED, FAILED, CANCELLED;

    val isActive: Boolean get() = this == RUNNING
    val canRetry: Boolean get() = this == FAILED || this == CANCELLED
    val canResume: Boolean get() = this == PAUSED

    /** Allowed state machine edges. COMPLETED is terminal. */
    fun canTransitionTo(next: DownloadStatus): Boolean = when (this) {
        RUNNING -> next == PAUSED || next == COMPLETED || next == FAILED || next == CANCELLED
        PAUSED -> next == RUNNING || next == CANCELLED || next == FAILED
        FAILED, CANCELLED -> next == RUNNING
        COMPLETED -> false
    }
}

@Serializable
data class DownloadItem(
    val id: String,
    val fileName: String,
    val mimeType: String,
    /** Final URL of the response; used to retry/resume. */
    val sourceUrl: String,
    /** null = server did not send a Content-Length */
    val totalBytes: Long? = null,
    val downloadedBytes: Long = 0,
    /** Bytes per second, smoothed. Only meaningful while RUNNING. */
    val bytesPerSecond: Long = 0,
    val status: DownloadStatus = DownloadStatus.RUNNING,
    /** content:// (MediaStore) or FileProvider URI of the target file; set once the file exists. */
    val targetUri: String? = null,
    val error: String? = null,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val completedAt: Long? = null,
) {
    /** 0..1, or null if the total size is unknown. */
    val fraction: Float?
        get() = progressFraction(downloadedBytes, totalBytes)

    val percent: Int?
        get() = fraction?.let { (it * 100).toInt().coerceIn(0, 100) }

    /** Moves to [next] if the state machine allows it, otherwise returns this unchanged. */
    fun transition(next: DownloadStatus, now: Long, error: String? = null): DownloadItem {
        if (!status.canTransitionTo(next)) return this
        return copy(
            status = next,
            updatedAt = now,
            bytesPerSecond = if (next == DownloadStatus.RUNNING) bytesPerSecond else 0,
            error = if (next == DownloadStatus.FAILED) error ?: "Unbekannter Fehler" else null,
            completedAt = if (next == DownloadStatus.COMPLETED) now else completedAt,
            totalBytes = if (next == DownloadStatus.COMPLETED) downloadedBytes else totalBytes,
        )
    }

    /** After an app restart nothing is running any more: RUNNING becomes FAILED (retry resumes it). */
    fun afterRestart(now: Long): DownloadItem =
        if (status == DownloadStatus.RUNNING) transition(DownloadStatus.FAILED, now, "Unterbrochen") else this
}

fun progressFraction(downloaded: Long, total: Long?): Float? {
    if (total == null || total <= 0) return null
    return (downloaded.toDouble() / total).coerceIn(0.0, 1.0).toFloat()
}

/** Remaining time in seconds, or null if unknown. */
fun etaSeconds(downloaded: Long, total: Long?, bytesPerSecond: Long): Long? {
    if (total == null || bytesPerSecond <= 0 || downloaded >= total) return null
    return (total - downloaded + bytesPerSecond - 1) / bytesPerSecond
}

/**
 * Measures copy progress in blocks and decides when to report it: at most every [intervalMs]
 * (default 250 ms ≈ 4×/s). Speed is the average over a sliding window of [windowMs].
 */
class ProgressTracker(
    startBytes: Long = 0,
    private val clock: () -> Long = System::currentTimeMillis,
    private val intervalMs: Long = 250,
    private val windowMs: Long = 2000,
) {
    var bytes: Long = startBytes
        private set

    private var lastEmit = Long.MIN_VALUE
    private val samples = ArrayDeque<Pair<Long, Long>>() // (time, bytes)

    init {
        samples.addLast(clock() to startBytes)
    }

    /** Adds a block of [count] bytes. Returns true if a progress update should be published now. */
    fun add(count: Int): Boolean {
        bytes += count
        val now = clock()
        samples.addLast(now to bytes)
        while (samples.size > 2 && now - samples.first().first > windowMs) samples.removeFirst()
        if (lastEmit == Long.MIN_VALUE || now - lastEmit >= intervalMs) {
            lastEmit = now
            return true
        }
        return false
    }

    val bytesPerSecond: Long
        get() {
            val first = samples.firstOrNull() ?: return 0
            val last = samples.lastOrNull() ?: return 0
            val dt = last.first - first.first
            if (dt <= 0) return 0
            return (last.second - first.second) * 1000 / dt
        }
}
