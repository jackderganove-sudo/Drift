package com.jackderganove.drift.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Platform-neutral data model shared with the future iPad (SwiftUI) and Linux (Qt) versions.
 * Documented in docs/data-model.md – keep both in sync. Only ever ADD fields with defaults.
 */
const val SCHEMA_VERSION = 1

fun newId(): String = UUID.randomUUID().toString()

@Serializable
data class Space(
    val id: String = newId(),
    val name: String,
    val icon: String = "🌊",
    val color: String = "#7AA2F7",
    val order: Double = 0.0,
    val createdAt: Long = System.currentTimeMillis(),
    /** Tab that was active when the user last left this space (restored when switching back). */
    val lastActiveTabId: String? = null,
)

@Serializable
data class Tab(
    val id: String = newId(),
    val spaceId: String,
    val url: String,
    val title: String = "",
    val faviconUrl: String? = null,
    val pinned: Boolean = false,
    val order: Double = 0.0,
    val createdAt: Long = System.currentTimeMillis(),
    val lastActiveAt: Long = createdAt,
    val archivedAt: Long? = null,
    val parentId: String? = null,
    /** Set when this tab belongs to an Essential: it is not listed in the sidebar and never archived. */
    val essentialId: String? = null,
) {
    val isArchived: Boolean get() = archivedAt != null
    val isEssential: Boolean get() = essentialId != null
}

@Serializable
data class Essential(
    val id: String = newId(),
    val url: String,
    val title: String,
    val faviconUrl: String? = null,
    val order: Double = 0.0,
    /** null = visible in every space */
    val spaceId: String? = null,
)

@Serializable
enum class BookmarkType {
    @SerialName("folder") FOLDER,
    @SerialName("link") LINK,
}

@Serializable
data class Bookmark(
    val id: String = newId(),
    val parentId: String? = null,
    val type: BookmarkType,
    val title: String,
    val url: String? = null,
    val order: Double = 0.0,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Root object: persisted as drift_data.json and used for JSON export / later sync. */
@Serializable
data class DriftData(
    val schemaVersion: Int = SCHEMA_VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val platform: String = "android",
    val activeSpaceId: String,
    val selectedTabId: String? = null,
    val spaces: List<Space>,
    val tabs: List<Tab> = emptyList(),
    val essentials: List<Essential> = emptyList(),
    val bookmarks: List<Bookmark> = emptyList(),
) {
    companion object {
        fun initial(): DriftData {
            val space = Space(name = "Standard")
            return DriftData(activeSpaceId = space.id, spaces = listOf(space))
        }
    }
}

/** Shared JSON configuration: tolerant reader (unknown fields from newer versions are ignored). */
val DriftJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = true
    prettyPrint = true
}

/** Order value that sorts after every item in [orders]. */
fun nextOrder(orders: Iterable<Double>): Double = (orders.maxOrNull() ?: -1.0) + 1.0
