package com.jackderganove.drift

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jackderganove.drift.browser.BrowserViewModel
import com.jackderganove.drift.engine.ActivityBridge
import com.jackderganove.drift.engine.downloads.DownloadService
import com.jackderganove.drift.engine.downloads.DownloadStorage
import com.jackderganove.drift.ui.BrowserScreen
import com.jackderganove.drift.ui.theme.DriftTheme
import com.jackderganove.drift.ui.theme.isDarkTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoSession.PromptDelegate.DateTimePrompt
import java.io.File
import java.util.Calendar
import java.util.Locale

class MainActivity : ComponentActivity(), ActivityBridge {
    private companion object {
        const val EXTRA_HANDLED = "drift.intent_handled"
    }

    private val vm: BrowserViewModel by viewModels()

    private var permissionResult: CompletableDeferred<Boolean>? = null
    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionResult?.complete(result.values.all { it })
        permissionResult = null
    }

    private var fileResult: CompletableDeferred<ActivityResult>? = null
    private val fileLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        fileResult?.complete(result)
        fileResult = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm.activityBridge = this

        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val state by vm.state.collectAsStateWithLifecycle()
            val dark = isDarkTheme(settings.themeMode)

            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            LaunchedEffect(state.fullscreen, state.fullscreenLandscape) {
                applyFullscreen(state.fullscreen, state.fullscreenLandscape)
            }

            DriftTheme(themeMode = settings.themeMode, materialYou = settings.materialYou, accentHex = state.activeSpace.color) {
                BrowserScreen(vm, onExitApp = { moveTaskToBack(true) })
            }
        }

        if (savedInstanceState == null) handleIntent(intent, fromOnCreate = true)
        else intent?.putExtra(EXTRA_HANDLED, true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        vm.onAppForeground()
    }

    override fun onStop() {
        super.onStop()
        vm.flush()
    }

    override fun onDestroy() {
        if (vm.activityBridge === this) vm.activityBridge = null
        permissionResult?.complete(false)
        fileResult?.cancel()
        super.onDestroy()
    }

    private fun handleIntent(intent: Intent?, fromOnCreate: Boolean = false) {
        intent ?: return
        // Relaunch from recents (or after an app update) re-delivers the original intent – ignore it,
        // the session restore already has that tab.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent.getBooleanExtra(EXTRA_HANDLED, false)) return
        intent.putExtra(EXTRA_HANDLED, true)
        // After an app update/process death Android re-delivers the task's original VIEW intent
        // without the history flag – recognise it by the link we already opened last time.
        val prefs = getSharedPreferences("intents", MODE_PRIVATE)
        if (intent.action == Intent.ACTION_VIEW) {
            val link = intent.dataString
            if (fromOnCreate && link != null && link == prefs.getString("last_view", null)) return
            prefs.edit().putString("last_view", link).apply()
        }
        when (intent.action) {
            DownloadService.ACTION_SHOW_DOWNLOADS -> vm.setDownloadsOpen(true)
            Intent.ACTION_VIEW -> intent.dataString?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?.let { vm.openTab(it, external = true) }
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra("query")?.let { vm.submit(it, newTab = true) }
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.let { text ->
                // Shared text often is "Title https://…": prefer the link if there is one
                val link = Regex("https?://\\S+").find(text)?.value
                if (link != null) vm.openTab(link) else vm.submit(text, newTab = true)
            }
        }
    }

    private fun applyFullscreen(fullscreen: Boolean, landscape: Boolean?) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = when (landscape) {
                true -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                false -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                null -> ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            }
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // region ActivityBridge

    override suspend fun requestAndroidPermissions(permissions: Array<String>): Boolean {
        val missing = permissions.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) return true
        permissionResult?.complete(false)
        val deferred = CompletableDeferred<Boolean>()
        permissionResult = deferred
        permissionLauncher.launch(missing.toTypedArray())
        return deferred.await()
    }

    override suspend fun pickFiles(mimeTypes: Array<String>, multiple: Boolean, capture: Boolean): List<Uri> {
        val types = mimeTypes.map { it.trim().lowercase(Locale.ROOT) }.filter { '/' in it }.ifEmpty { listOf("*/*") }
        val pick = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (types.size == 1) types.first() else "*/*"
            if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        }

        // Offer the camera when images are accepted and we may use it (camera intents need the
        // CAMERA permission because the app declares it).
        val acceptsImages = types.any { it == "*/*" || it.startsWith("image/") }
        val cameraAllowed = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        var photoUri: Uri? = null
        val chooser = Intent.createChooser(pick, "Datei auswählen")
        if (acceptsImages && (cameraAllowed || capture && requestAndroidPermissions(arrayOf(Manifest.permission.CAMERA)))) {
            val dir = File(cacheDir, "uploads").apply { mkdirs() }
            val photo = File(dir, "foto-${System.currentTimeMillis()}.jpg")
            photoUri = FileProvider.getUriForFile(this, "$packageName.files", photo)
            val camera = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .putExtra(MediaStore.EXTRA_OUTPUT, photoUri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, arrayOf(camera))
        }

        val deferred = CompletableDeferred<ActivityResult>()
        fileResult = deferred
        fileLauncher.launch(chooser)
        val result = deferred.await()
        if (result.resultCode != RESULT_OK) return emptyList()

        val data = result.data
        val picked = buildList {
            data?.clipData?.let { clip -> for (i in 0 until clip.itemCount) add(clip.getItemAt(i).uri) }
            if (isEmpty()) data?.data?.let(::add)
        }
        if (picked.isEmpty() && photoUri != null) {
            val photoFile = File(File(cacheDir, "uploads"), photoUri.lastPathSegment.orEmpty())
            return if (photoFile.length() > 0) listOf(Uri.fromFile(photoFile)) else emptyList()
        }
        return copyToCache(picked)
    }

    /** Gecko reads uploads from files; copy picked documents into our cache (like Firefox does). */
    private suspend fun copyToCache(uris: List<Uri>): List<Uri> = withContext(Dispatchers.IO) {
        val dir = File(cacheDir, "uploads").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 24 * 3600_000L }?.forEach { it.delete() }
        uris.mapNotNull { uri ->
            runCatching {
                val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: uri.lastPathSegment ?: "datei"
                val target = File(File(dir, System.nanoTime().toString()).apply { mkdirs() }, DownloadStorage.sanitize(name))
                contentResolver.openInputStream(uri)!!.use { input -> target.outputStream().use { input.copyTo(it) } }
                Uri.fromFile(target)
            }.getOrNull()
        }
    }

    override suspend fun pickDateTime(type: Int, initial: String?): String? {
        val cal = Calendar.getInstance()
        fun parseDate(s: String) = runCatching {
            val p = s.split('-').map { it.toInt() }
            cal.set(p[0], p.getOrElse(1) { 1 } - 1, p.getOrElse(2) { 1 })
        }
        fun parseTime(s: String) = runCatching {
            val p = s.split(':').map { it.substringBefore('.').toInt() }
            cal.set(Calendar.HOUR_OF_DAY, p[0]); cal.set(Calendar.MINUTE, p.getOrElse(1) { 0 })
        }
        initial?.takeIf { it.isNotBlank() }?.let { v ->
            when (type) {
                DateTimePrompt.Type.TIME -> parseTime(v)
                DateTimePrompt.Type.DATETIME_LOCAL -> { parseDate(v.substringBefore('T')); parseTime(v.substringAfter('T', "00:00")) }
                DateTimePrompt.Type.WEEK -> Unit
                else -> parseDate(v)
            }
        }

        suspend fun askDate(): Triple<Int, Int, Int>? {
            val d = CompletableDeferred<Triple<Int, Int, Int>?>()
            DatePickerDialog(this, { _, y, m, day -> d.complete(Triple(y, m + 1, day)) },
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
                setOnCancelListener { d.complete(null) }
            }.show()
            return d.await()
        }

        suspend fun askTime(): Pair<Int, Int>? {
            val d = CompletableDeferred<Pair<Int, Int>?>()
            TimePickerDialog(this, { _, h, min -> d.complete(h to min) },
                cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).apply {
                setOnCancelListener { d.complete(null) }
            }.show()
            return d.await()
        }

        fun date(t: Triple<Int, Int, Int>) = String.format(Locale.ROOT, "%04d-%02d-%02d", t.first, t.second, t.third)
        fun time(t: Pair<Int, Int>) = String.format(Locale.ROOT, "%02d:%02d", t.first, t.second)

        return when (type) {
            DateTimePrompt.Type.TIME -> askTime()?.let(::time)
            DateTimePrompt.Type.MONTH -> askDate()?.let { String.format(Locale.ROOT, "%04d-%02d", it.first, it.second) }
            DateTimePrompt.Type.WEEK -> askDate()?.let { (y, m, d) ->
                val c = Calendar.getInstance(Locale.GERMANY).apply { minimalDaysInFirstWeek = 4; firstDayOfWeek = Calendar.MONDAY; set(y, m - 1, d) }
                String.format(Locale.ROOT, "%04d-W%02d", c.getWeekYear(), c.get(Calendar.WEEK_OF_YEAR))
            }
            DateTimePrompt.Type.DATETIME_LOCAL -> {
                val d = askDate() ?: return null
                val t = askTime() ?: return null
                "${date(d)}T${time(t)}"
            }
            else -> askDate()?.let(::date)
        }
    }

    override fun share(title: String?, text: String?, url: String?) {
        val body = listOfNotNull(text?.takeIf { it.isNotBlank() }, url).joinToString("\n")
        if (body.isEmpty()) return
        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, body)
            .apply { title?.let { putExtra(Intent.EXTRA_SUBJECT, it) } }
        startActivity(Intent.createChooser(send, title ?: "Teilen"))
    }

    // endregion
}
