package com.jackderganove.drift.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.InputStream
import java.net.URLDecoder

data class DownloadInfo(val fileName: String, val mimeType: String, val sizeBytes: Long?)

data class SavedDownload(val fileName: String, val uri: Uri, val mimeType: String)

/** Streams a [WebResponse] body into the public "Download" folder. */
class DownloadHandler(private val context: Context) {

    fun describe(response: WebResponse): DownloadInfo {
        val headers = response.headers.mapKeys { it.key.lowercase() }
        val disposition = headers["content-disposition"]
        val mime = headers["content-type"]?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() }
            ?: "application/octet-stream"
        val name = fileNameFrom(disposition)
            ?: URLUtil.guessFileName(response.uri, disposition, mime)
        val size = headers["content-length"]?.toLongOrNull()
        return DownloadInfo(sanitize(name), mime, size)
    }

    suspend fun save(response: WebResponse, info: DownloadInfo = describe(response)): SavedDownload =
        withContext(Dispatchers.IO) {
            val body = response.body ?: error("Leere Antwort")
            body.use { save(it, info) }
        }

    private fun save(input: InputStream, info: DownloadInfo): SavedDownload {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, info.fileName)
                put(MediaStore.Downloads.MIME_TYPE, info.mimeType)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Download-Ordner nicht verfügbar")
            try {
                resolver.openOutputStream(uri)!!.use { out -> input.copyTo(out, 64 * 1024) }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return SavedDownload(info.fileName, uri, info.mimeType)
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
            val file = uniqueFile(dir, info.fileName)
            file.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            return SavedDownload(file.name, uri, info.mimeType)
        }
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

        fun mimeFromName(name: String): String =
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"
    }
}
