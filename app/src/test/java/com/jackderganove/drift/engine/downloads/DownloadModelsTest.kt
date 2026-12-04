package com.jackderganove.drift.engine.downloads

import com.jackderganove.drift.engine.downloads.DownloadStatus.CANCELLED
import com.jackderganove.drift.engine.downloads.DownloadStatus.COMPLETED
import com.jackderganove.drift.engine.downloads.DownloadStatus.FAILED
import com.jackderganove.drift.engine.downloads.DownloadStatus.PAUSED
import com.jackderganove.drift.engine.downloads.DownloadStatus.RUNNING
import com.jackderganove.drift.model.DriftJson
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadModelsTest {
    private fun item(status: DownloadStatus = RUNNING, done: Long = 0, total: Long? = 1000) = DownloadItem(
        id = "d1", fileName = "a.zip", mimeType = "application/zip", sourceUrl = "https://x.example/a.zip",
        totalBytes = total, downloadedBytes = done, status = status, createdAt = 0,
    )

    @Test
    fun `allowed transitions`() {
        assertTrue(RUNNING.canTransitionTo(PAUSED))
        assertTrue(RUNNING.canTransitionTo(COMPLETED))
        assertTrue(RUNNING.canTransitionTo(FAILED))
        assertTrue(RUNNING.canTransitionTo(CANCELLED))
        assertTrue(PAUSED.canTransitionTo(RUNNING))
        assertTrue(PAUSED.canTransitionTo(CANCELLED))
        assertTrue(FAILED.canTransitionTo(RUNNING))
        assertTrue(CANCELLED.canTransitionTo(RUNNING))
    }

    @Test
    fun `forbidden transitions`() {
        for (next in DownloadStatus.entries) assertFalse(COMPLETED.canTransitionTo(next), "COMPLETED -> $next")
        assertFalse(FAILED.canTransitionTo(COMPLETED))
        assertFalse(CANCELLED.canTransitionTo(PAUSED))
        assertFalse(PAUSED.canTransitionTo(COMPLETED))
        assertFalse(RUNNING.canTransitionTo(RUNNING))
    }

    @Test
    fun `invalid transition leaves item unchanged`() {
        val done = item(COMPLETED, 1000)
        assertEquals(done, done.transition(RUNNING, now = 5))
    }

    @Test
    fun `failing records the error and clears speed`() {
        val failed = item().copy(bytesPerSecond = 500).transition(FAILED, now = 9, error = "Keine Verbindung")
        assertEquals(FAILED, failed.status)
        assertEquals("Keine Verbindung", failed.error)
        assertEquals(0, failed.bytesPerSecond)
        assertEquals(9, failed.updatedAt)
        // Retrying clears the error again
        assertNull(failed.transition(RUNNING, now = 10).error)
    }

    @Test
    fun `completing fixes total size and timestamp`() {
        val done = item(done = 1234, total = null).transition(COMPLETED, now = 42)
        assertEquals(1234, done.totalBytes)
        assertEquals(42, done.completedAt)
        assertEquals(100, done.percent)
    }

    @Test
    fun `running downloads are failed after a restart, others stay`() {
        assertEquals(FAILED, item(RUNNING).afterRestart(1).status)
        assertEquals("Unterbrochen", item(RUNNING).afterRestart(1).error)
        assertEquals(PAUSED, item(PAUSED).afterRestart(1).status)
        assertEquals(COMPLETED, item(COMPLETED, 1000).afterRestart(1).status)
    }

    @Test
    fun `progress fraction`() {
        assertEquals(0.5f, progressFraction(500, 1000))
        assertEquals(1f, progressFraction(1500, 1000))
        assertNull(progressFraction(10, null))
        assertNull(progressFraction(10, 0))
        assertEquals(25, item(done = 250).percent)
        assertNull(item(total = null).percent)
    }

    @Test
    fun `eta`() {
        assertEquals(5, etaSeconds(500, 1000, 100))
        assertEquals(1, etaSeconds(999, 1000, 100))
        assertNull(etaSeconds(500, null, 100))
        assertNull(etaSeconds(500, 1000, 0))
    }

    @Test
    fun `tracker reports at most every 250 ms`() {
        var now = 0L
        val t = ProgressTracker(clock = { now })
        assertTrue(t.add(100)) // first block always reports
        now = 100; assertFalse(t.add(100))
        now = 249; assertFalse(t.add(100))
        now = 250; assertTrue(t.add(100))
        now = 300; assertFalse(t.add(100))
        assertEquals(500, t.bytes)
        // 64 KiB blocks every 10 ms for 1 s → about 4 reports
        var reports = 0
        repeat(100) { now += 10; if (t.add(65536)) reports++ }
        assertEquals(4, reports)
    }

    @Test
    fun `tracker speed over sliding window`() {
        var now = 0L
        val t = ProgressTracker(startBytes = 1000, clock = { now })
        repeat(10) { now += 100; t.add(10_000) } // 100 KB per second
        assertEquals(100_000, t.bytesPerSecond)
        repeat(30) { now += 100; t.add(1_000) } // slows to 10 KB/s; old samples fall out of the 2 s window
        assertEquals(10_000, t.bytesPerSecond)
        assertEquals(1000 + 100_000 + 30_000, t.bytes)
    }

    @Test
    fun `history round-trips through json`() {
        val list = listOf(item(), item(FAILED).copy(id = "d2", error = "x", targetUri = "content://media/1"))
        val ser = ListSerializer(DownloadItem.serializer())
        assertEquals(list, DriftJson.decodeFromString(ser, DriftJson.encodeToString(ser, list)))
    }
}
