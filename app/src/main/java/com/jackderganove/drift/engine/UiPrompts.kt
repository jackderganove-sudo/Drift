package com.jackderganove.drift.engine

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/**
 * Engine-independent description of a dialog the UI has to show. The engine layer creates them
 * (JS alerts, permission requests, downloads …), the Compose layer renders the first one in the queue.
 * Every prompt is answered exactly once via [PromptQueue.answer].
 */
sealed interface UiPrompt {
    val id: Long

    data class Alert(override val id: Long, val title: String?, val message: String, val onDone: () -> Unit) : UiPrompt

    data class Confirm(
        override val id: Long,
        val title: String?,
        val message: String,
        val confirmLabel: String = "OK",
        val dismissLabel: String = "Abbrechen",
        val onResult: (Boolean) -> Unit,
    ) : UiPrompt

    data class TextInput(
        override val id: Long,
        val title: String?,
        val message: String?,
        val initial: String,
        val onResult: (String?) -> Unit,
    ) : UiPrompt

    data class Login(
        override val id: Long,
        val title: String,
        val message: String?,
        val passwordOnly: Boolean,
        val initialUser: String,
        val onResult: (user: String, password: String) -> Unit,
        val onCancel: () -> Unit,
    ) : UiPrompt

    data class ChoiceItem(val id: String, val label: String, val selected: Boolean, val enabled: Boolean, val isHeader: Boolean)

    data class Choice(
        override val id: Long,
        val title: String?,
        val items: List<ChoiceItem>,
        val multiple: Boolean,
        val onResult: (List<String>?) -> Unit,
    ) : UiPrompt

    /** A website wants a capability (location, notifications, DRM …). */
    data class SitePermission(
        override val id: Long,
        val host: String,
        val what: String,
        val onResult: (Boolean) -> Unit,
    ) : UiPrompt

    data class MediaDevice(val id: String, val name: String)

    data class Media(
        override val id: Long,
        val host: String,
        val video: List<MediaDevice>,
        val audio: List<MediaDevice>,
        /** null = denied */
        val onResult: (video: MediaDevice?, audio: MediaDevice?, granted: Boolean) -> Unit,
    ) : UiPrompt

    data class Download(
        override val id: Long,
        val fileName: String,
        val sizeBytes: Long?,
        val host: String,
        val onResult: (Boolean) -> Unit,
    ) : UiPrompt

    /** Extension wants to be installed (anything other than the automatically installed uBlock Origin). */
    data class ExtensionInstall(
        override val id: Long,
        val name: String,
        val permissions: List<String>,
        val onResult: (Boolean) -> Unit,
    ) : UiPrompt
}

class PromptQueue {
    private val counter = AtomicLong()
    private val _prompts = MutableStateFlow<List<UiPrompt>>(emptyList())
    val prompts: StateFlow<List<UiPrompt>> = _prompts

    fun nextId(): Long = counter.incrementAndGet()

    fun show(prompt: UiPrompt) = _prompts.update { it + prompt }

    /** Removes the prompt; the caller has already invoked its callback. */
    fun answer(id: Long) = _prompts.update { list -> list.filterNot { it.id == id } }
}

/**
 * Things only an Activity can do. MainActivity installs itself as the bridge while it is alive.
 */
interface ActivityBridge {
    suspend fun requestAndroidPermissions(permissions: Array<String>): Boolean
    suspend fun pickFiles(mimeTypes: Array<String>, multiple: Boolean, capture: Boolean): List<Uri>
    suspend fun pickDateTime(type: Int, initial: String?): String?
    fun share(title: String?, text: String?, url: String?)
}
