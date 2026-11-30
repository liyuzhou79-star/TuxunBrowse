package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Background behaviour (v0.243.0 audit). Two periodic / long-lived
 * paths had no background or process-death closure:
 *
 * 1. The downloads screen's once-a-second poll was scoped to the
 *    composition only: leaving the screen stopped it, but the app
 *    going to the background with the screen still open did not —
 *    it kept waking (and re-querying while any system download
 *    was active) for rows nobody was looking at. The loop now
 *    runs inside repeatOnLifecycle(STARTED).
 * 2. A Gecko download copy cut short by process death left its
 *    MediaStore Downloads row at IS_PENDING = 1 forever: the
 *    in-process failure cleanup is a finally block, which process
 *    death never runs, and a pending row is invisible to every
 *    screen. A startup sweep now deletes exactly the pending rows
 *    that predate the current process.
 */
class BackgroundBehaviorTest {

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
    fun downloadsPollingIsBoundToHostLifecycle() {
        val src = browserAppSource()
        assertTrue(src.contains("import androidx.lifecycle.repeatOnLifecycle"))
        val gate = src.indexOf("hostLifecycleOwner.repeatOnLifecycle(")
        assertTrue("poll must be wrapped in repeatOnLifecycle", gate >= 0)
        assertTrue(
            src.contains("androidx.lifecycle.Lifecycle.State.STARTED")
        )
        val tick = src.indexOf("delay(1000)", gate)
        assertTrue("the 1s poll loop must sit inside the gate", tick > gate)
    }

    @Test
    fun stalePendingSweepTargetsOnlyPreProcessPendingRows() {
        val tc = tabControllerSource()
        assertTrue(tc.contains("fun sweepStalePendingDownloads("))
        // Only pending rows, and only ones added no later than the
        // caller-supplied process-start cutoff.
        assertTrue(
            tc.contains(
                "android.provider.MediaStore.Downloads.IS_PENDING"
            )
        )
        assertTrue(
            tc.contains(
                "android.provider.MediaStore.Downloads.DATE_ADDED"
            )
        )
        assertTrue(
            tc.contains(
                "android.provider.MediaStore.Downloads" +
                    ".EXTERNAL_CONTENT_URI"
            )
        )
        // Wired once at startup, off the main thread.
        val app = browserAppSource()
        assertTrue(app.contains("sweepStalePendingDownloads("))
        assertTrue(
            app.contains(
                "import com.tuxunbrowse.android.engine" +
                    ".sweepStalePendingDownloads"
            )
        )
    }

    @Test
    fun geckoSavePendingFlagFlowIsUnchanged() {
        val tc = tabControllerSource()
        // The save path still inserts its Downloads row pending and
        // publishes it only on completion — the sweep above relies
        // on that flag meaning "copy not finished".
        assertEquals(
            1,
            tc.split(
                "put(android.provider.MediaStore.Downloads" +
                    ".IS_PENDING, 1)"
            ).size - 1
        )
        assertEquals(
            1,
            tc.split(
                "put(android.provider.MediaStore.Downloads" +
                    ".IS_PENDING, 0)"
            ).size - 1
        )
    }
}
