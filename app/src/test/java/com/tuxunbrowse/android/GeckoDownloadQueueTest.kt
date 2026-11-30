package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.GeckoDownloadTracker
import com.tuxunbrowse.android.ui.geckoQueuedStatusText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Gecko download queue honesty (v0.245.0). Gecko copies run one
 * at a time on a single-threaded executor (an app-side choice,
 * re-verified in the v0.244.0-era old-conclusion recheck — the
 * engine imposes no serialisation), so a later download sits
 * registered in the tracker with zero bytes copied while an
 * earlier one copies. Its row used to render exactly like a
 * running download — progress bar stuck at 0 — which reads as a
 * stalled download. The tracker entry now carries a started bit
 * that only the executor task itself flips when it is picked up,
 * and a not-yet-started row shows a queued status line instead
 * of any progress bar. This changes presentation only: copy
 * order, the thread model and the record write timing are
 * untouched.
 */
class GeckoDownloadQueueTest {

    private fun sourceOf(rel: String): String {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val direct = File(dir, rel)
            if (direct.isFile) return direct.readText()
            val inApp = File(dir, "app/$rel")
            if (inApp.isFile) return inApp.readText()
            dir = dir.parentFile
        }
        error("$rel not found from ${System.getProperty("user.dir")}")
    }

    private fun browserAppSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
    )

    private fun tabControllerSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/engine/TabController.kt"
    )

    @Test
    fun queuedStatusTextCoversQueuedAndStarted() {
        // Queued, size unknown or declared zero: just the word.
        assertEquals("排队中", geckoQueuedStatusText(false, -1L))
        assertEquals("排队中", geckoQueuedStatusText(false, 0L))
        // Queued with a known size: the word plus the total.
        assertEquals(
            "排队中 · 共 2.0 KB", geckoQueuedStatusText(false, 2048L)
        )
        // Started: no queued line at all — the caller renders the
        // normal progress branch instead.
        assertNull(geckoQueuedStatusText(true, -1L))
        assertNull(geckoQueuedStatusText(true, 2048L))
    }

    @Test
    fun trackerEntryIsQueuedUntilTheTaskMarksItStarted() {
        val id = GeckoDownloadTracker.begin(
            "a.bin", "https://example.test/a", 10L,
            ByteArrayInputStream(ByteArray(0))
        )
        try {
            val queued = GeckoDownloadTracker.active.first { it.id == id }
            assertFalse(queued.started)
            assertEquals(0L, queued.downloadedBytes)
            GeckoDownloadTracker.markStarted(id)
            val started = GeckoDownloadTracker.active.first { it.id == id }
            assertTrue(started.started)
            // Flipping twice is a no-op, and progress updates must
            // not clear the bit.
            GeckoDownloadTracker.markStarted(id)
            GeckoDownloadTracker.updateProgress(id, 4L)
            val progressed =
                GeckoDownloadTracker.active.first { it.id == id }
            assertTrue(progressed.started)
            assertEquals(4L, progressed.downloadedBytes)
        } finally {
            GeckoDownloadTracker.end(id)
        }
    }

    @Test
    fun markStartedIsWiredToTheExecutorTaskStartOnly() {
        val tc = tabControllerSource()
        // The bit exists, defaults to not-started, and the tracker
        // owns the single flip operation.
        assertTrue(tc.contains("val started: Boolean = false"))
        assertTrue(tc.contains("fun markStarted(id: Long)"))
        // Exactly one call site: inside the copy task submitted to
        // the executor in saveGeckoDownload — after the submission
        // point and before the copy itself, never at registration
        // time in begin().
        assertEquals(
            1, tc.split("GeckoDownloadTracker.markStarted(downloadId)").size - 1
        )
        val submit = tc.indexOf("geckoDownloadExecutor.execute {")
        val flip = tc.indexOf("GeckoDownloadTracker.markStarted(downloadId)")
        val copy = tc.indexOf("copyDownloadBody(body, out, downloadId)", flip)
        assertTrue("flip must sit inside the executor task", flip > submit)
        assertTrue("flip must precede the copy", copy > flip)
        val beginStart = tc.indexOf("fun begin(")
        val beginEnd = tc.indexOf("fun markStarted(", beginStart)
        assertFalse(
            "begin() must not mark started",
            tc.substring(beginStart, beginEnd).contains("markStarted")
        )
        // The downloads screen reads the bit through the pure
        // wording function, and its section note explains the
        // queued label.
        val app = browserAppSource()
        assertTrue(app.contains("geckoQueuedStatusText("))
        assertTrue(
            app.contains("progress.started, progress.totalBytes")
        )
        assertTrue(app.contains("标了「排队中」的是在等前面的下载完成"))
    }
}
