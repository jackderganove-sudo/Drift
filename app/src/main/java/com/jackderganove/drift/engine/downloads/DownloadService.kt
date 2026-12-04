package com.jackderganove.drift.engine.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.jackderganove.drift.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch

/**
 * Foreground service (type dataSync) that keeps Drift alive while downloads run in the
 * background and shows their progress. Stops itself when nothing is running any more and
 * leaves a "fertig – Öffnen" / "fehlgeschlagen – Erneut versuchen" notification per download.
 */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collector: Job? = null
    private lateinit var manager: DownloadManager
    private val seenStatus = mutableMapOf<String, DownloadStatus>()
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        manager = DownloadManager.get(this)
        createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        val id = intent?.getStringExtra(EXTRA_ID)
        when (intent?.action) {
            ACTION_CANCEL -> id?.let(manager::cancel)
            ACTION_CANCEL_ALL -> manager.cancelAll()
            ACTION_RETRY -> id?.let { NotificationManagerCompat.from(this).cancel(notificationId(it)); manager.resume(it) }
        }
        // Must be called after every startForegroundService(), even if we stop right away.
        try {
            ServiceCompat.startForeground(
                this, PROGRESS_ID, progressNotification(manager.items.value.filter { it.status == DownloadStatus.RUNNING }),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        } catch (e: Exception) {
            // e.g. ForegroundServiceStartNotAllowedException – downloads keep running while the process lives
            Log.w(TAG, "startForeground failed", e)
        }
        if (collector == null) collector = scope.launch { observe() }
        return START_NOT_STICKY
    }

    private suspend fun observe() {
        val nm = NotificationManagerCompat.from(this)
        manager.items.value.forEach { seenStatus[it.id] = it.status }
        manager.items
            .transformWhile { list -> emit(list); list.any { it.status == DownloadStatus.RUNNING } }
            .collect { list ->
                for (item in list) {
                    if (seenStatus[item.id] == item.status) continue
                    seenStatus[item.id] = item.status
                    when (item.status) {
                        DownloadStatus.COMPLETED -> notifySafe(nm, notificationId(item.id), doneNotification(item))
                        DownloadStatus.FAILED -> notifySafe(nm, notificationId(item.id), failedNotification(item))
                        DownloadStatus.RUNNING, DownloadStatus.CANCELLED, DownloadStatus.PAUSED -> nm.cancel(notificationId(item.id))
                    }
                }
                val running = list.filter { it.status == DownloadStatus.RUNNING }
                if (running.isNotEmpty()) {
                    notifySafe(nm, PROGRESS_ID, progressNotification(running))
                    delay(NOTIFICATION_INTERVAL_MS) // the system drops faster updates anyway
                }
            }
        // Nothing running any more
        collector = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        // Only stops if no newer start request arrived in the meantime
        stopSelf(lastStartId)
    }

    private fun notifySafe(nm: NotificationManagerCompat, id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT < 33 || nm.areNotificationsEnabled()) {
            try {
                nm.notify(id, n)
            } catch (_: SecurityException) {
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+: dataSync budget used up. Downloads continue while the process lives.
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    // region notifications

    private fun progressNotification(running: List<DownloadItem>): Notification {
        val b = NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(showDownloadsIntent())
        when (running.size) {
            0 -> b.setContentTitle("Downloads").setContentText("Wird vorbereitet …").setProgress(0, 0, true)
            1 -> {
                val item = running.single()
                b.setContentTitle(item.fileName)
                    .setContentText(item.statusLine(this))
                    .setProgress(100, item.percent ?: 0, item.percent == null)
                    .addAction(0, "Abbrechen", serviceIntent(ACTION_CANCEL, item.id))
                item.percent?.let { b.setSubText("$it %") }
            }
            else -> {
                val known = running.filter { it.totalBytes != null }
                val total = known.sumOf { it.totalBytes!! }
                val done = known.sumOf { it.downloadedBytes }
                val percent = progressFraction(done, total)?.let { (it * 100).toInt() }
                b.setContentTitle("${running.size} Downloads")
                    .setContentText(running.joinToString(", ") { it.fileName })
                    .setProgress(100, percent ?: 0, percent == null)
                    .addAction(0, "Alle abbrechen", serviceIntent(ACTION_CANCEL_ALL, null))
                percent?.let { b.setSubText("$it %") }
            }
        }
        return b.build()
    }

    private fun doneNotification(item: DownloadItem): Notification {
        val open = item.targetUri?.let { openFileIntent(Uri.parse(it), item.mimeType, item.id) } ?: showDownloadsIntent()
        return NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(item.fileName)
            .setContentText("Heruntergeladen · ${formatBytes(this, item.downloadedBytes)}")
            .setContentIntent(open)
            .addAction(0, "Öffnen", open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
    }

    private fun failedNotification(item: DownloadItem): Notification =
        NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(item.fileName)
            .setContentText("Fehlgeschlagen: ${item.error ?: "Unbekannter Fehler"}")
            .setContentIntent(showDownloadsIntent())
            .addAction(0, "Erneut versuchen", serviceIntent(ACTION_RETRY, item.id))
            .setAutoCancel(true)
            .build()

    private fun serviceIntent(action: String, id: String?): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).setAction(action).putExtra(EXTRA_ID, id)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val code = (action + id).hashCode()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, code, intent, flags)
        } else {
            PendingIntent.getService(this, code, intent, flags)
        }
    }

    private fun showDownloadsIntent(): PendingIntent = PendingIntent.getActivity(
        this, 1,
        Intent(this, MainActivity::class.java).setAction(ACTION_SHOW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openFileIntent(uri: Uri, mime: String, id: String): PendingIntent = PendingIntent.getActivity(
        this, id.hashCode(),
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    // endregion

    companion object {
        private const val TAG = "DriftDownloadService"
        const val ACTION_SHOW_DOWNLOADS = "com.jackderganove.drift.SHOW_DOWNLOADS"
        private const val ACTION_CANCEL = "com.jackderganove.drift.download.CANCEL"
        private const val ACTION_CANCEL_ALL = "com.jackderganove.drift.download.CANCEL_ALL"
        private const val ACTION_RETRY = "com.jackderganove.drift.download.RETRY"
        private const val EXTRA_ID = "id"
        private const val CHANNEL_PROGRESS = "downloads_progress"
        private const val CHANNEL_DONE = "downloads_done"
        private const val PROGRESS_ID = 4711
        private const val NOTIFICATION_INTERVAL_MS = 750L

        fun notificationId(downloadId: String) = downloadId.hashCode().let { if (it == PROGRESS_ID) it + 1 else it }

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "Could not start download service", e)
            }
        }

        private fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_PROGRESS, "Laufende Downloads", NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, "Abgeschlossene Downloads", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }
}
