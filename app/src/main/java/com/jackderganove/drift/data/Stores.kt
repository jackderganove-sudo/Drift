package com.jackderganove.drift.data

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.jackderganove.drift.model.DriftData
import com.jackderganove.drift.model.DriftJson
import com.jackderganove.drift.search.Bang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.File

/**
 * drift_data.json = portable model, engine_state.json = Gecko history per tab (not portable).
 * Writes go through a temp file + rename so a crash never leaves a half-written file.
 */
class SessionStore(context: Context) {
    private val dataFile = File(context.filesDir, "drift_data.json")
    private val engineFile = File(context.filesDir, "engine_state.json")
    private val engineSerializer = MapSerializer(String.serializer(), String.serializer())

    suspend fun load(): Pair<DriftData, Map<String, String>> = withContext(Dispatchers.IO) {
        val data = runCatching {
            if (dataFile.isFile) DriftJson.decodeFromString(DriftData.serializer(), dataFile.readText()) else null
        }.onFailure { Log.w(TAG, "drift_data.json unreadable", it) }.getOrNull() ?: DriftData.initial()
        val engine = runCatching {
            if (engineFile.isFile) DriftJson.decodeFromString(engineSerializer, engineFile.readText()) else emptyMap()
        }.getOrDefault(emptyMap())
        data to engine
    }

    suspend fun save(data: DriftData, engineState: Map<String, String>) = withContext(Dispatchers.IO) {
        write(dataFile, exportJson(data))
        write(engineFile, DriftJson.encodeToString(engineSerializer, engineState.filterKeys { id -> data.tabs.any { it.id == id } }))
    }

    fun exportJson(data: DriftData): String =
        DriftJson.encodeToString(DriftData.serializer(), data.copy(exportedAt = System.currentTimeMillis()))

    private fun write(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    private companion object {
        const val TAG = "DriftSessionStore"
    }
}

enum class ThemeMode { DARK, LIGHT, SYSTEM }

data class Settings(
    val searchEngineId: String = "duckduckgo",
    val themeMode: ThemeMode = ThemeMode.DARK,
    val materialYou: Boolean = false,
    val customBangs: List<Bang> = emptyList(),
    val lastExtensionUpdateCheck: Long = 0,
    val notificationsAsked: Boolean = false,
    /** Auto-archive after this many hours of inactivity; null = never. */
    val autoArchiveHours: Int? = com.jackderganove.drift.model.DEFAULT_AUTO_ARCHIVE_HOURS,
    /** Wide screens: sidebar collapsed to icons. */
    val sidebarCollapsed: Boolean = false,
)

private val Context.dataStore by preferencesDataStore("settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val engine = stringPreferencesKey("search_engine")
        val theme = stringPreferencesKey("theme_mode")
        val materialYou = booleanPreferencesKey("material_you")
        val bangs = stringPreferencesKey("custom_bangs")
        val extUpdate = longPreferencesKey("last_extension_update_check")
        val notificationsAsked = booleanPreferencesKey("notifications_asked")
        /** -1 = never */
        val autoArchive = androidx.datastore.preferences.core.intPreferencesKey("auto_archive_hours")
        val sidebarCollapsed = booleanPreferencesKey("sidebar_collapsed")
    }

    private val bangList = ListSerializer(Bang.serializer())

    val settings: Flow<Settings> = context.dataStore.data.map { p -> p.toSettings() }

    private fun Preferences.toSettings() = Settings(
        searchEngineId = this[Keys.engine] ?: "duckduckgo",
        themeMode = this[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.DARK,
        materialYou = this[Keys.materialYou] ?: false,
        customBangs = this[Keys.bangs]?.let { runCatching { DriftJson.decodeFromString(bangList, it) }.getOrNull() }.orEmpty(),
        lastExtensionUpdateCheck = this[Keys.extUpdate] ?: 0,
        notificationsAsked = this[Keys.notificationsAsked] ?: false,
        autoArchiveHours = when (val h = this[Keys.autoArchive]) {
            null -> com.jackderganove.drift.model.DEFAULT_AUTO_ARCHIVE_HOURS
            -1 -> null
            else -> h
        },
        sidebarCollapsed = this[Keys.sidebarCollapsed] ?: false,
    )

    suspend fun setSearchEngine(id: String) = context.dataStore.edit { it[Keys.engine] = id }
    suspend fun setThemeMode(mode: ThemeMode) = context.dataStore.edit { it[Keys.theme] = mode.name }
    suspend fun setMaterialYou(enabled: Boolean) = context.dataStore.edit { it[Keys.materialYou] = enabled }
    suspend fun setCustomBangs(bangs: List<Bang>) =
        context.dataStore.edit { it[Keys.bangs] = DriftJson.encodeToString(bangList, bangs) }

    suspend fun setAutoArchiveHours(hours: Int?) = context.dataStore.edit { it[Keys.autoArchive] = hours ?: -1 }
    suspend fun setSidebarCollapsed(collapsed: Boolean) = context.dataStore.edit { it[Keys.sidebarCollapsed] = collapsed }

    suspend fun markNotificationsAsked() = context.dataStore.edit { it[Keys.notificationsAsked] = true }

    suspend fun markExtensionUpdateCheck() =
        context.dataStore.edit { it[Keys.extUpdate] = System.currentTimeMillis() }
}
