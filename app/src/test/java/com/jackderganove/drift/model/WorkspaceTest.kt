package com.jackderganove.drift.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkspaceTest {
    private val hour = 3_600_000L
    private val now = 1_000 * hour

    private val home = Space(id = "home", name = "Privat", order = 0.0, createdAt = 0)
    private val work = Space(id = "work", name = "Arbeit", icon = "💼", color = "#9ECE6A", order = 1.0, createdAt = 0)

    private fun tab(id: String, space: String = "home", order: Double = 0.0, pinned: Boolean = false, active: Long = now) =
        Tab(id = id, spaceId = space, url = "https://$id.example/", title = id, order = order, pinned = pinned,
            createdAt = 0, lastActiveAt = active)

    private fun data(vararg tabs: Tab, selected: String? = null) = DriftData(
        activeSpaceId = "home", selectedTabId = selected, spaces = listOf(home, work), tabs = tabs.toList(),
    )

    // region auto-archive

    @Test
    fun `stale unpinned tabs are archived, others stay`() {
        val d = data(
            tab("old", active = now - 13 * hour),
            tab("fresh", active = now - 1 * hour),
            tab("pinnedOld", pinned = true, active = now - 100 * hour),
            tab("workOld", space = "work", active = now - 20 * hour),
        )
        val (out, archived) = d.archiveStale(now, 12 * hour, keepTabId = null)
        assertEquals(setOf("old", "workOld"), archived)
        assertEquals(now, out.tabs.first { it.id == "old" }.archivedAt)
        assertNull(out.tabs.first { it.id == "fresh" }.archivedAt)
        assertNull(out.tabs.first { it.id == "pinnedOld" }.archivedAt)
        assertEquals(listOf("fresh"), out.todayTabs("home").map { it.id })
    }

    @Test
    fun `threshold is inclusive and never means never`() {
        val d = data(tab("edge", active = now - 12 * hour))
        assertEquals(setOf("edge"), d.archiveStale(now, 12 * hour, null).second)
        assertTrue(d.archiveStale(now, null, null).second.isEmpty())
    }

    @Test
    fun `the tab on screen and essential tabs are never archived`() {
        val d = data(tab("onScreen", active = 0), tab("ess", active = 0).copy(essentialId = "e1"), selected = "onScreen")
            .copy(essentials = listOf(Essential(id = "e1", url = "https://ess.example/", title = "E")))
        assertTrue(d.archiveStale(now, hour, keepTabId = "onScreen").second.isEmpty())
    }

    @Test
    fun `archiving clears selection and remembered tabs pointing at it`() {
        val d = data(tab("a", active = 0), tab("b"), selected = "a").let { it.copy(spaces = it.spaces.map { s -> s.copy(lastActiveTabId = "a") }) }
        val (out, _) = d.archiveStale(now, hour, keepTabId = null)
        assertNull(out.selectedTabId)
        assertTrue(out.spaces.all { it.lastActiveTabId == null })
    }

    @Test
    fun `restore brings tab back, selected, at the end of today`() {
        val d = data(tab("a", order = 5.0), tab("gone").copy(archivedAt = now - hour))
        val out = d.restoreTab("gone", now + 1)
        val t = out.tabs.first { it.id == "gone" }
        assertNull(t.archivedAt)
        assertEquals(6.0, t.order)
        assertEquals("gone", out.selectedTabId)
        assertEquals(now + 1, t.lastActiveAt)
    }

    @Test
    fun `restore of a tab whose space was deleted lands in the active space`() {
        val d = data(tab("orphan", space = "deleted").copy(archivedAt = 1))
        assertEquals("home", d.restoreTab("orphan", now).tabs.single().spaceId)
    }

    @Test
    fun `clear archive removes only archived tabs`() {
        val (out, removed) = data(tab("a"), tab("b").copy(archivedAt = 1)).clearArchive()
        assertEquals(setOf("b"), removed)
        assertEquals(listOf("a"), out.tabs.map { it.id })
    }

    // endregion

    // region spaces

    @Test
    fun `sections are pinned first then today, each by order`() {
        val d = data(tab("t2", order = 2.0), tab("p1", order = 9.0, pinned = true), tab("t1", order = 1.0),
            tab("w", space = "work"), tab("arch").copy(archivedAt = 1), tab("ess").copy(essentialId = "x"))
        assertEquals(listOf("p1"), d.pinnedTabs("home").map { it.id })
        assertEquals(listOf("t1", "t2"), d.todayTabs("home").map { it.id })
        assertEquals(listOf("p1", "t1", "t2"), d.orderedTabs("home").map { it.id })
    }

    @Test
    fun `selecting a tab remembers it per space and switches to its space`() {
        val d = data(tab("h"), tab("w", space = "work")).select("w", now + 5)
        assertEquals("work", d.activeSpaceId)
        assertEquals("w", d.spaces.first { it.id == "work" }.lastActiveTabId)
        assertEquals(now + 5, d.tabs.first { it.id == "w" }.lastActiveAt)
    }

    @Test
    fun `switching spaces restores the remembered tab or the first one`() {
        var d = data(tab("h1", order = 1.0), tab("h2", order = 2.0), tab("w1", space = "work", order = 1.0), tab("w2", space = "work", order = 2.0))
        d = d.select("h2", now).select("w2", now)
        assertEquals("h2", d.switchSpace("home").selectedTabId)
        assertEquals("w2", d.switchSpace("home").switchSpace("work").selectedTabId)
        val fresh = data(tab("w1", space = "work", order = 1.0), tab("w0", space = "work", order = 0.0))
        assertEquals("w0", fresh.switchSpace("work").selectedTabId)
        assertNull(data().switchSpace("work").selectedTabId)
    }

    @Test
    fun `adjacent space wraps around`() {
        val d = data()
        assertEquals("work", d.adjacentSpace(1)?.id)
        assertEquals("work", d.adjacentSpace(-1)?.id)
        assertNull(d.copy(spaces = listOf(home)).adjacentSpace(1))
    }

    @Test
    fun `add, update and move spaces`() {
        val (d, s) = data().addSpace("  Uni ", "🎓", "#E0AF68", now)
        assertEquals("Uni", s.name)
        assertEquals(2.0, s.order)
        val renamed = d.updateSpace(s.id, "Studium", "📚", "#F7768E").spaces.first { it.id == s.id }
        assertEquals(Triple("Studium", "📚", "#F7768E"), Triple(renamed.name, renamed.icon, renamed.color))
        assertEquals(listOf(s.id, "home", "work"), d.moveSpace(s.id, 0).spacesSorted.map { it.id })
    }

    @Test
    fun `deleting a space archives its tabs and drops its essentials`() {
        val d = data(tab("w1", space = "work"), tab("we", space = "work").copy(essentialId = "e"), tab("h"), selected = "w1")
            .copy(activeSpaceId = "work", essentials = listOf(Essential(id = "e", url = "u", title = "t", spaceId = "work")))
        val (out, closed) = d.deleteSpace("work", now)
        assertEquals(setOf("w1", "we"), closed)
        assertEquals(listOf("home"), out.spaces.map { it.id })
        assertEquals(now, out.tabs.first { it.id == "w1" }.archivedAt)
        assertTrue(out.tabs.none { it.id == "we" })
        assertTrue(out.essentials.isEmpty())
        assertEquals("home", out.activeSpaceId)
        assertEquals("h", out.selectedTabId)
    }

    @Test
    fun `the last space cannot be deleted`() {
        val single = data().copy(spaces = listOf(home))
        assertEquals(single, single.deleteSpace("home", now).first)
    }

    // endregion

    // region moving tabs

    @Test
    fun `move within a section uses the midpoint`() {
        val d = data(tab("a", order = 1.0), tab("b", order = 2.0), tab("c", order = 3.0))
        val out = d.moveTab("c", "home", pinned = false, beforeTabId = "b")
        assertEquals(listOf("a", "c", "b"), out.todayTabs("home").map { it.id })
        assertEquals(1.5, out.tabs.first { it.id == "c" }.order)
    }

    @Test
    fun `dropping into the pinned section pins the tab`() {
        val out = data(tab("a", order = 1.0), tab("p", pinned = true)).moveTab("a", "home", pinned = true, beforeTabId = "p")
        assertEquals(listOf("a", "p"), out.pinnedTabs("home").map { it.id })
    }

    @Test
    fun `moving the selected tab to another space selects the next one here`() {
        val d = data(tab("a", order = 1.0), tab("b", order = 2.0), selected = "a")
            .let { it.copy(spaces = it.spaces.map { s -> if (s.id == "home") s.copy(lastActiveTabId = "a") else s }) }
        val out = d.moveTab("a", "work", pinned = false, beforeTabId = null)
        assertEquals("work", out.tabs.first { it.id == "a" }.spaceId)
        assertEquals("b", out.selectedTabId)
        assertNull(out.spaces.first { it.id == "home" }.lastActiveTabId)
        assertEquals(listOf("a"), out.todayTabs("work").map { it.id })
    }

    @Test
    fun `order between neighbours`() {
        assertEquals(0.0, orderBetween(null, null))
        assertEquals(4.0, orderBetween(null, 5.0))
        assertEquals(6.0, orderBetween(5.0, null))
        assertEquals(5.5, orderBetween(5.0, 6.0))
    }

    // endregion

    // region essentials

    @Test
    fun `a tab becomes an essential and leaves the list`() {
        val d = data(tab("gh", pinned = true))
        val r = assertIs<EssentialResult.Added>(d.addEssentialFromTab("gh", global = true))
        assertNull(r.essential.spaceId)
        assertEquals("gh", r.data.essentialTab(r.essential.id)?.id)
        assertTrue(r.data.orderedTabs("home").isEmpty())
        assertEquals(listOf(r.essential.id), r.data.visibleEssentials("work").map { it.id })
    }

    @Test
    fun `space essentials are only visible in their space`() {
        val r = assertIs<EssentialResult.Added>(data(tab("x")).addEssentialFromTab("x", global = false))
        assertEquals(1, r.data.visibleEssentials("home").size)
        assertTrue(r.data.visibleEssentials("work").isEmpty())
    }

    @Test
    fun `at most twelve essentials`() {
        val full = (1..MAX_ESSENTIALS).map { Essential(id = "e$it", url = "u$it", title = "t", order = it.toDouble()) }
        val d = data(tab("x")).copy(essentials = full)
        assertIs<EssentialResult.Full>(d.addEssentialFromTab("x", global = false))
        assertEquals(MAX_ESSENTIALS, d.copy(essentials = full + Essential(url = "x", title = "x")).visibleEssentials("home").size)
    }

    @Test
    fun `removing an essential turns its tab into a normal tab`() {
        val r = assertIs<EssentialResult.Added>(data(tab("x")).addEssentialFromTab("x", global = true))
        val out = r.data.removeEssential(r.essential.id)
        assertTrue(out.essentials.isEmpty())
        assertEquals(listOf("x"), out.todayTabs("home").map { it.id })
    }

    // endregion

    // region integrity & import

    @Test
    fun `normalize repairs broken references`() {
        val broken = DriftData(
            activeSpaceId = "nope", selectedTabId = "missing",
            spaces = listOf(home, home),
            tabs = listOf(tab("lost", space = "nope"), tab("archivedLost", space = "nope").copy(archivedAt = 1), tab("e").copy(essentialId = "gone")),
        )
        val n = broken.normalized()
        assertEquals(listOf("home"), n.spaces.map { it.id })
        assertEquals("home", n.activeSpaceId)
        assertNull(n.selectedTabId)
        assertEquals("home", n.tabs.first { it.id == "lost" }.spaceId)
        assertEquals("nope", n.tabs.first { it.id == "archivedLost" }.spaceId)
        assertNull(n.tabs.first { it.id == "e" }.essentialId)
        assertEquals(1, DriftData(activeSpaceId = "x", spaces = emptyList()).normalized().spaces.size)
    }

    @Test
    fun `import refuses newer schema versions`() {
        val e = assertFailsWith<UnsupportedSchemaException> {
            parseDriftData("""{"schemaVersion":99,"activeSpaceId":"s","spaces":[{"id":"s","name":"A"}]}""")
        }
        assertEquals(99, e.version)
    }

    @Test
    fun `phase 1 exports import with defaults for new fields`() {
        val v1 = """{"schemaVersion":1,"activeSpaceId":"s","selectedTabId":"t","spaces":[{"id":"s","name":"Standard"}],
            "tabs":[{"id":"t","spaceId":"s","url":"https://x/"}]}"""
        val d = parseDriftData(v1)
        assertNull(d.spaces.single().lastActiveTabId)
        assertNull(d.tabs.single().essentialId)
        assertEquals("t", d.selectedTabId)
    }

    @Test
    fun `export round trip keeps everything`() {
        val r = assertIs<EssentialResult.Added>(data(tab("a"), tab("b", space = "work"), selected = "a").addEssentialFromTab("b", false))
        val json = DriftJson.encodeToString(DriftData.serializer(), r.data)
        assertEquals(r.data, parseDriftData(json))
    }

    @Test
    fun `merge replaces same ids and adds new ones`() {
        val mine = data(tab("a"), tab("b"))
        val theirs = data(tab("b").copy(title = "neu"), tab("c"))
        val merged = mine.mergedWith(theirs)
        assertEquals(setOf("a", "b", "c"), merged.tabs.map { it.id }.toSet())
        assertEquals("neu", merged.tabs.first { it.id == "b" }.title)
    }

    // endregion
}
