package com.jackderganove.drift.engine.downloads

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.URLUtil
import androidx.core.content.FileProvider
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.OutputStream
import java.net.URLDecoder

data class ResponseInfo(val fileName: String, val mimeType: String, val sizeBytes: Long?)

/**
 * Where download bytes go: MediaStore "Download" collection (Android 10+, kept IS_PENDING until
 * finished) or the public Download folder via FileProvider (Android 8/9).
 */
class DownloadStorage(private val context: Context) {

    data class Target(val uri: Uri, val displayName: String)

    fun create(fileName: String, mimeType: String): Target {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Download-Ordner nicht verfügbar")
            // MediaStore renames duplicates ("a (1).zip") – show the real name
            val actual = context.contentResolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: fileName
            return Target(uri, actual)
        }
        @Suppress("DEPRECATION")
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        val file = uniqueFile(dir, fileName).apply { createNewFile() }
        return Target(FileProvider.getUriForFile(context, "${context.packageName}.files", file), file.name)
    }

    fun exists(uri: Uri): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    fun openOutput(uri: Uri, append: Boolean): OutputStream =
        context.contentResolver.openOutputStream(uri, if (append) "wa" else "wt") ?: error("Datei nicht beschreibbar")

    /**
     * Makes a finished file visible to other apps. Returns the final display name – MediaStore only
     * resolves duplicates ("a (1).zip") when the item stops being pending.
     */
    fun finish(uri: Uri): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.authority == MediaStore.AUTHORITY) {
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            return context.contentResolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }
        return null
    }

    fun delete(uri: Uri) {
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var file = File(dir, name)
        var n = 1
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        while (file.exists()) file = File(dir, "$base (${n++})$ext")
        return file
    }

    companion object {
        private val FILENAME_STAR = Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE)
        private val FILENAME = Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
        private val CONTENT_RANGE_TOTAL = Regex("/\\s*(\\d+)\\s*$")

        fun describe(response: WebResponse): ResponseInfo {
            val headers = response.headers.mapKeys { it.key.lowercase() }
            val disposition = headers["content-disposition"]
            val mime = headers["content-type"]?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() }
                ?: "application/octet-stream"
            val name = fileNameFrom(disposition) ?: URLUtil.guessFileName(response.uri, disposition, mime)
            val size = totalFrom(headers)
            return ResponseInfo(sanitize(name), mime, size)
        }

        /** Total size from Content-Range ("bytes 0-99/1234") or Content-Length. */
        fun totalFrom(lowercaseHeaders: Map<String, String>): Long? =
            lowercaseHeaders["content-range"]?.let { CONTENT_RANGE_TOTAL.find(it)?.groupValues?.get(1)?.toLongOrNull() }
                ?: lowercaseHeaders["content-length"]?.trim()?.toLongOrNull()?.takeIf { it >= 0 }

        fun fileNameFrom(disposition: String?): String? {
            if (disposition == null) return null
            FILENAME_STAR.find(disposition)?.let { m ->
                val charset = m.groupValues[1].ifBlank { "UTF-8" }
                return runCatching { URLDecoder.decode(m.groupValues[2].trim(), charset) }.getOrNull()
            }
            return FILENAME.find(disposition)?.groupValues?.get(1)?.trim()
        }

        fun sanitize(name: String): String {
            val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().trimStart('.')
            return cleaned.ifEmpty { "download" }.take(120)
        }
    }
}
