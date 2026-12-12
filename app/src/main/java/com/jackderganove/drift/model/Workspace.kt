package com.jackderganove.drift.model

/**
 * Pure, engine-independent operations on [DriftData] (spaces, tab sections, auto-archive,
 * essentials). Everything here is unit-tested; the ViewModel only applies the results and syncs
 * GeckoSessions. iPad/Linux can port this file 1:1.
 */

const val MAX_ESSENTIALS = 12

/** The eight space colours offered in the editor (first = default accent). */
val SPACE_COLORS = listOf("#7AA2F7", "#BB9AF7", "#9ECE6A", "#E0AF68", "#F7768E", "#7DCFFF", "#FF9E64", "#C0CAF5")

/** Auto-archive choices in hours; null = never. */
val AUTO_ARCHIVE_CHOICES: List<Int?> = listOf(1, 12, 24, 24 * 7, null)
const val DEFAULT_AUTO_ARCHIVE_HOURS = 12

// region queries

val DriftData.spacesSorted: List<Space> get() = spaces.sortedBy { it.order }

val DriftData.activeSpace: Space get() = spaces.firstOrNull { it.id == activeSpaceId } ?: spacesSorted.first()

/** Tabs listed in the sidebar for [spaceId]: open, not archived, not belonging to an Essential. */
fun DriftData.listedTabs(spaceId: String): List<Tab> =
    tabs.filter { it.spaceId == spaceId && !it.isArchived && !it.isEssential }

fun DriftData.pinnedTabs(spaceId: String): List<Tab> = listedTabs(spaceId).filter { it.pinned }.sortedBy { it.order }

/** Arc's "Today" section: the unpinned tabs. */
fun DriftData.todayTabs(spaceId: String): List<Tab> = listedTabs(spaceId).filterNot { it.pinned }.sortedBy { it.order }

/** Sidebar order: pinned first, then today. */
fun DriftData.orderedTabs(spaceId: String): List<Tab> = pinnedTabs(spaceId) + todayTabs(spaceId)

val DriftData.archivedTabs: List<Tab> get() = tabs.filter { it.isArchived }.sortedByDescending { it.archivedAt }

/** Essentials shown in [spaceId]: global ones plus those of this space. */
fun DriftData.visibleEssentials(spaceId: String): List<Essential> =
    essentials.filter { it.spaceId == null || it.spaceId == spaceId }.sortedBy { it.order }.take(MAX_ESSENTIALS)

fun DriftData.essentialTab(essentialId: String): Tab? =
    tabs.firstOrNull { it.essentialId == essentialId && !it.isArchived }

/** Order value between two neighbours (null = open end). Fractional orders avoid renumbering (sync-friendly). */
fun orderBetween(before: Double?, after: Double?): Double = when {
    before == null && after == null -> 0.0
    before == null -> after!! - 1.0
    after == null -> before + 1.0
    else -> (before + after) / 2.0
}

// endregion

// region selection & spaces

/** Selects [tabId]: updates lastActiveAt, remembers it in its space and makes that space active. */
fun DriftData.select(tabId: String, now: Long): DriftData {
    val tab = tabs.firstOrNull { it.id == tabId } ?: return this
    val spaceId = if (tab.isEssential) activeSpaceId else tab.spaceId
    return copy(
        selectedTabId = tabId,
        activeSpaceId = spaceId,
        tabs = tabs.map { if (it.id == tabId) it.copy(lastActiveAt = now) else it },
        spaces = spaces.map { if (it.id == spaceId) it.copy(lastActiveTabId = tabId) else it },
    )
}

/** Switches to [spaceId] and restores the tab that was active there last (or its first tab). */
fun DriftData.switchSpace(spaceId: String): DriftData {
    val space = spaces.firstOrNull { it.id == spaceId } ?: return this
    val open = orderedTabs(spaceId)
    val remembered = space.lastActiveTabId?.let { id ->
        tabs.firstOrNull { it.id == id && !it.isArchived && (it.spaceId == spaceId || it.isEssential) }
    }
    return copy(activeSpaceId = spaceId, selectedTabId = (remembered ?: open.firstOrNull())?.id)
}

/** Neighbouring space in sidebar order, wrapping around; [direction] = +1 / -1. */
fun DriftData.adjacentSpace(direction: Int): Space? {
    val sorted = spacesSorted
    if (sorted.size < 2) return null
    val i = sorted.indexOfFirst { it.id == activeSpaceId }.coerceAtLeast(0)
    return sorted[(i + direction).mod(sorted.size)]
}

fun DriftData.addSpace(name: String, icon: String, color: String, now: Long): Pair<DriftData, Space> {
    val space = Space(name = name.trim().ifEmpty { "Space" }, icon = icon.ifBlank { "🌊" }, color = color,
        order = nextOrder(spaces.map { it.order }), createdAt = now)
    return copy(spaces = spaces + space) to space
}

fun DriftData.updateSpace(spaceId: String, name: String, icon: String, color: String): DriftData =
    copy(spaces = spaces.map {
        if (it.id == spaceId) it.copy(name = name.trim().ifEmpty { it.name }, icon = icon.ifBlank { it.icon }, color = color) else it
    })

/** Moves a space to [toIndex] in the sorted list. Spaces are few, so they are simply renumbered. */
fun DriftData.moveSpace(spaceId: String, toIndex: Int): DriftData {
    val sorted = spacesSorted.toMutableList()
    val from = sorted.indexOfFirst { it.id == spaceId }
    if (from < 0) return this
    val space = sorted.removeAt(from)
    sorted.add(toIndex.coerceIn(0, sorted.size), space)
    val orders = sorted.mapIndexed { i, s -> s.id to i.toDouble() }.toMap()
    return copy(spaces = spaces.map { it.copy(order = orders.getValue(it.id)) })
}

/**
 * Deletes a space (never the last one). Its open tabs go to the archive, its own essentials are
 * removed (their tabs are closed). Returns the new data and the ids of tabs whose sessions must close.
 */
fun DriftData.deleteSpace(spaceId: String, now: Long): Pair<DriftData, Set<String>> {
    if (spaces.size <= 1 || spaces.none { it.id == spaceId }) return this to emptySet()
    val removedEssentials = essentials.filter { it.spaceId == spaceId }.map { it.id }.toSet()
    val closed = tabs.filter { it.essentialId in removedEssentials || (it.spaceId == spaceId && !it.isArchived) }.map { it.id }.toSet()
    val remaining = spacesSorted.filterNot { it.id == spaceId }
    var data = copy(
        spaces = spaces.filterNot { it.id == spaceId },
        essentials = essentials.filterNot { it.id in removedEssentials },
        tabs = tabs.mapNotNull { t ->
            when {
                t.essentialId in removedEssentials -> null
                t.spaceId == spaceId && !t.isArchived -> t.copy(archivedAt = now, pinned = false)
                else -> t
            }
        },
    )
    if (activeSpaceId == spaceId || selectedTabId in closed) {
        val index = spacesSorted.indexOfFirst { it.id == spaceId }
        val next = remaining[(index - 1).coerceAtLeast(0).coerceAtMost(remaining.lastIndex)]
        data = data.copy(selectedTabId = null).switchSpace(if (activeSpaceId == spaceId) next.id else activeSpaceId)
    }
    return data to closed
}

// endregion

// region tabs

/**
 * Moves a tab within the sidebar or into another space. [pinned] = target section,
 * [beforeTabId] = the tab it is dropped in front of (null = end of the section).
 */
fun DriftData.moveTab(tabId: String, toSpaceId: String, pinned: Boolean, beforeTabId: String?): DriftData {
    val tab = tabs.firstOrNull { it.id == tabId } ?: return this
    if (spaces.none { it.id == toSpaceId }) return this
    val section = listedTabs(toSpaceId).filter { it.pinned == pinned && it.id != tabId }.sortedBy { it.order }
    val beforeIndex = beforeTabId?.let { id -> section.indexOfFirst { it.id == id } }?.takeIf { it >= 0 }
    val order = when (beforeIndex) {
        null -> orderBetween(section.lastOrNull()?.order, null)
        else -> orderBetween(section.getOrNull(beforeIndex - 1)?.order, section[beforeIndex].order)
    }
    var data = copy(tabs = tabs.map { if (it.id == tabId) it.copy(spaceId = toSpaceId, pinned = pinned, order = order) else it })
    if (tab.spaceId != toSpaceId) {
        // The source space must not remember a tab that left it
        data = data.copy(spaces = data.spaces.map { if (it.lastActiveTabId == tabId) it.copy(lastActiveTabId = null) else it })
        if (selectedTabId == tabId && toSpaceId != activeSpaceId) {
            data = data.copy(selectedTabId = data.orderedTabs(activeSpaceId).firstOrNull()?.id)
        }
    }
    return data
}

/**
 * Auto-archive: unpinned, listed tabs inactive for at least [maxInactiveMs] get archivedAt = now.
 * [keepTabId] (the tab on screen) is never archived. Returns the new data and the archived ids.
 */
fun DriftData.archiveStale(now: Long, maxInactiveMs: Long?, keepTabId: String?): Pair<DriftData, Set<String>> {
    if (maxInactiveMs == null || maxInactiveMs <= 0) return this to emptySet()
    val stale = tabs.filter {
        !it.pinned && !it.isArchived && !it.isEssential && it.id != keepTabId && now - it.lastActiveAt >= maxInactiveMs
    }.map { it.id }.toSet()
    if (stale.isEmpty()) return this to emptySet()
    return copy(
        tabs = tabs.map { if (it.id in stale) it.copy(archivedAt = now) else it },
        selectedTabId = selectedTabId.takeUnless { it in stale },
        spaces = spaces.map { if (it.lastActiveTabId in stale) it.copy(lastActiveTabId = null) else it },
    ) to stale
}

/** Brings an archived tab back into its space (or the active one if that space is gone) and selects it. */
fun DriftData.restoreTab(tabId: String, now: Long): DriftData {
    val tab = tabs.firstOrNull { it.id == tabId && it.isArchived } ?: return this
    val spaceId = tab.spaceId.takeIf { id -> spaces.any { it.id == id } } ?: activeSpaceId
    val order = nextOrder(todayTabs(spaceId).map { it.order })
    return copy(tabs = tabs.map {
        if (it.id == tabId) it.copy(archivedAt = null, spaceId = spaceId, pinned = false, order = order, lastActiveAt = now) else it
    }).select(tabId, now)
}

/** Removes every archived tab; returns their ids (engine state to drop). */
fun DriftData.clearArchive(): Pair<DriftData, Set<String>> {
    val ids = tabs.filter { it.isArchived }.map { it.id }.toSet()
    return copy(tabs = tabs.filterNot { it.id in ids }) to ids
}

fun DriftData.setPinned(tabId: String, pinned: Boolean): DriftData {
    val tab = tabs.firstOrNull { it.id == tabId } ?: return this
    if (tab.pinned == pinned) return this
    return moveTab(tabId, tab.spaceId, pinned, beforeTabId = null)
}

// endregion

// region essentials

sealed interface EssentialResult {
    data class Added(val data: DriftData, val essential: Essential) : EssentialResult
    data object Full : EssentialResult
    data object NotFound : EssentialResult
}

/** Turns a tab into an Essential ([global] = visible in every space). The tab becomes the Essential's tab. */
fun DriftData.addEssentialFromTab(tabId: String, global: Boolean): EssentialResult {
    val tab = tabs.firstOrNull { it.id == tabId && !it.isArchived } ?: return EssentialResult.NotFound
    val targetSpace = if (global) null else tab.spaceId
    val visibleCount = if (global) {
        // a global essential shows up in every space – the fullest space decides
        spaces.maxOfOrNull { s -> visibleEssentials(s.id).size } ?: 0
    } else {
        visibleEssentials(tab.spaceId).size
    }
    if (visibleCount >= MAX_ESSENTIALS) return EssentialResult.Full
    val essential = Essential(
        url = tab.url, title = tab.title.ifBlank { tab.url }, faviconUrl = tab.faviconUrl,
        order = nextOrder(essentials.map { it.order }), spaceId = targetSpace,
    )
    val data = copy(
        essentials = essentials + essential,
        tabs = tabs.map { if (it.id == tabId) it.copy(essentialId = essential.id, pinned = false) else it },
        spaces = spaces.map { if (it.lastActiveTabId == tabId && it.id != activeSpaceId) it.copy(lastActiveTabId = null) else it },
    )
    return EssentialResult.Added(data, essential)
}

/** Removes an Essential; its tab (if open) becomes a normal tab in the active space. */
fun DriftData.removeEssential(essentialId: String): DriftData {
    val order = nextOrder(todayTabs(activeSpaceId).map { it.order })
    return copy(
        essentials = essentials.filterNot { it.id == essentialId },
        tabs = tabs.map { if (it.essentialId == essentialId) it.copy(essentialId = null, spaceId = activeSpaceId, order = order) else it },
    )
}

// endregion

// region integrity / import

/**
 * Repairs data from disk or an import: at least one space, valid active space and selection,
 * no duplicate ids, open tabs only in existing spaces, essential links that exist.
 */
fun DriftData.normalized(): DriftData {
    var spaces = spaces.distinctBy { it.id }
    if (spaces.isEmpty()) spaces = listOf(Space(name = "Standard"))
    val spaceIds = spaces.map { it.id }.toSet()
    val active = activeSpaceId.takeIf { it in spaceIds } ?: spaces.minBy { it.order }.id
    val essentials = essentials.distinctBy { it.id }.map { if (it.spaceId != null && it.spaceId !in spaceIds) it.copy(spaceId = null) else it }
    val essentialIds = essentials.map { it.id }.toSet()
    val tabs = tabs.distinctBy { it.id }.map { t ->
        var tab = t
        if (tab.essentialId != null && tab.essentialId !in essentialIds) tab = tab.copy(essentialId = null)
        // Archived tabs may keep a deleted space id (restore picks the active space); open ones may not
        if (!tab.isArchived && tab.spaceId !in spaceIds) tab = tab.copy(spaceId = active)
        tab
    }
    val openIds = tabs.filterNot { it.isArchived }.map { it.id }.toSet()
    return copy(
        spaces = spaces.map { if (it.lastActiveTabId != null && it.lastActiveTabId !in openIds) it.copy(lastActiveTabId = null) else it },
        activeSpaceId = active,
        selectedTabId = selectedTabId?.takeIf { it in openIds },
        tabs = tabs,
        essentials = essentials,
        bookmarks = bookmarks.distinctBy { it.id },
    )
}

/** Merges an import into [this]: entries with the same id are replaced by the imported ones, new ones added. */
fun DriftData.mergedWith(imported: DriftData): DriftData {
    fun <T> merge(mine: List<T>, theirs: List<T>, id: (T) -> String): List<T> {
        val theirIds = theirs.map(id).toSet()
        return mine.filterNot { id(it) in theirIds } + theirs
    }
    return copy(
        spaces = merge(spaces, imported.spaces) { it.id },
        tabs = merge(tabs, imported.tabs) { it.id },
        essentials = merge(essentials, imported.essentials) { it.id },
        bookmarks = merge(bookmarks, imported.bookmarks) { it.id },
    ).normalized()
}

class UnsupportedSchemaException(val version: Int) :
    IllegalArgumentException("Export stammt aus einer neueren Drift-Version (Schema $version)")

/**
 * Reads exported JSON. Newer schema versions are refused (we would silently drop their data);
 * older ones are migrated step by step (none needed yet: version 1 is the first).
 */
fun parseDriftData(json: String): DriftData {
    val root = DriftJson.parseToJsonElement(json)
    val version = (root as? kotlinx.serialization.json.JsonObject)?.get("schemaVersion")
        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() } ?: 1
    if (version > SCHEMA_VERSION) throw UnsupportedSchemaException(version)
    // Migrations go here: if (version < 2) root = migrate1to2(root) …
    return DriftJson.decodeFromJsonElement(DriftData.serializer(), root).copy(schemaVersion = SCHEMA_VERSION).normalized()
}

// endregion
