package com.jackderganove.drift.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.jackderganove.drift.engine.GeckoEngine
import com.jackderganove.drift.engine.downloads.DownloadManager
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest

/**
 * Debug-only test hook (not in release builds):
 *   adb shell am broadcast -n com.jackderganove.drift.debug/com.jackderganove.drift.debug.DebugDownloadReceiver \
 *       --es cmd start --es url https://…        (also: pause | resume | cancel | remove, acting on the newest download)
 */
class DebugDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = DownloadManager.get(context)
        val target = intent.getStringExtra("id") ?: manager.items.value.firstOrNull()?.id
        val cmd = intent.getStringExtra("cmd")
        Log.i("DriftDebug", "cmd=$cmd target=$target")
        when (cmd) {
            "start" -> {
                val url = intent.getStringExtra("url") ?: return
                Handler(Looper.getMainLooper()).post {
                    GeckoWebExecutor(GeckoEngine.runtime(context)).fetch(WebRequest.Builder(url).build())
                        .accept({ r -> if (r != null) manager.start(r) }, { e -> Log.w("DriftDebug", "fetch failed", e) })
                }
            }
            "pause" -> target?.let(manager::pause)
            "resume" -> target?.let(manager::resume)
            "cancel" -> target?.let(manager::cancel)
            "remove" -> target?.let(manager::remove)
        }
    }
}
