package com.jackderganove.drift.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModelsTest {
    @Test
    fun `drift data round-trips through json`() {
        val initial = DriftData.initial()
        val space = initial.spaces.single()
        val data = initial.copy(
            tabs = listOf(Tab(spaceId = space.id, url = "https://example.org/", title = "Ex")),
            essentials = listOf(Essential(url = "https://github.com/", title = "GitHub")),
            bookmarks = listOf(
                Bookmark(type = BookmarkType.FOLDER, title = "Ordner"),
                Bookmark(type = BookmarkType.LINK, title = "Link", url = "https://a.example/"),
            ),
        )
        val json = DriftJson.encodeToString(DriftData.serializer(), data)
        assertTrue("\"type\": \"folder\"" in json)
        assertTrue("\"schemaVersion\": 1" in json)
        assertEquals(data, DriftJson.decodeFromString(DriftData.serializer(), json))
    }

    @Test
    fun `reader ignores unknown fields from newer versions`() {
        val json = """
            {"schemaVersion":1,"activeSpaceId":"s","spaces":[{"id":"s","name":"A","futureField":42}],
             "tabs":[{"id":"t","spaceId":"s","url":"https://x/","somethingNew":true}]}
        """.trimIndent()
        val data = DriftJson.decodeFromString(DriftData.serializer(), json)
        assertEquals("https://x/", data.tabs.single().url)
        assertEquals(null, data.tabs.single().archivedAt)
    }

    @Test
    fun `next order sorts after all items`() {
        assertEquals(0.0, nextOrder(emptyList()))
        assertEquals(4.0, nextOrder(listOf(1.0, 3.0, 2.5)))
    }
}
