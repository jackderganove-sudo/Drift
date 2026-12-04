package com.jackderganove.drift.engine.downloads

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter

fun formatBytes(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

private fun formatEta(seconds: Long): String = when {
    seconds < 60 -> "noch $seconds s"
    seconds < 3600 -> "noch ${seconds / 60} min"
    else -> "noch ${seconds / 3600} h ${(seconds % 3600) / 60} min"
}

/** "45 % · 12 MB von 100 MB · 5,2 MB/s · noch 17 s", "Fertig · 100 MB · 10:12", "Fehlgeschlagen: …" */
fun DownloadItem.statusLine(context: Context): String {
    val done = formatBytes(context, downloadedBytes)
    val total = totalBytes?.let { formatBytes(context, it) }
    return when (status) {
        DownloadStatus.RUNNING -> listOfNotNull(
            percent?.let { "$it %" },
            if (total != null) "$done von $total" else done,
            bytesPerSecond.takeIf { it > 0 }?.let { "${formatBytes(context, it)}/s" },
            etaSeconds(downloadedBytes, totalBytes, bytesPerSecond)?.let(::formatEta),
        ).joinToString(" · ")
        DownloadStatus.PAUSED -> listOfNotNull("Pausiert", if (total != null) "$done von $total" else done).joinToString(" · ")
        DownloadStatus.COMPLETED -> listOfNotNull(
            "Fertig",
            total ?: done,
            (completedAt ?: updatedAt).let { DateUtils.formatSameDayTime(it, System.currentTimeMillis(), java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).toString() },
        ).joinToString(" · ")
        DownloadStatus.FAILED -> "Fehlgeschlagen: ${error ?: "Unbekannter Fehler"}"
        DownloadStatus.CANCELLED -> "Abgebrochen"
    }
}
