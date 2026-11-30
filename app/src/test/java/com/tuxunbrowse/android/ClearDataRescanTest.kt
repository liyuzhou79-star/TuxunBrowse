package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * History retention & clear-data audit (v0.261.0). Two seams
 * where a clear did not cover, or did not wait for, what its
 * own copy claims:
 *
 * 1. A full history wipe left the recently-closed stack
 *    standing. Its entries are the app's own record of visited
 *    pages (title + URL, up to ten) — exactly the traces the
 *    history item ("the browsing history recorded in the app
 *    will all be cleared") and the range dialog's ALL window
 *    claim to remove. Both full-clear entry points now empty
 *    the stack too; windowed ranges keep it (their dialog
 *    promises out-of-range records are kept, and stack entries
 *    carry no timestamps to range by).
 * 2. The clear-data done message only waited for the WebView
 *    half. The Gecko clear is asynchronous inside the engine
 *    (StorageController.clearData returns a GeckoResult), but
 *    its result was discarded — a selection without the
 *    WebView half reported "cleared" the moment the Gecko
 *    clear was dispatched, before it had landed: the
 *    v0.129.0 false-completion class on the other engine.
 *    GeckoHolder.clearSiteData now answers through a
 *    completion callback and the flow latches both halves.
 */
class ClearDataRescanTest {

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

    private fun segment(
        source: String,
        from: String,
        to: String
    ): String {
        val start = source.indexOf(from)
        assertTrue("segment start missing: $from", start >= 0)
        val end = source.indexOf(to, start)
        assertTrue("segment end missing: $to", end > start)
        return source.substring(start, end)
    }

    private fun occurrences(haystack: String, needle: String): Int =
        haystack.split(needle).size - 1

    @Test
    fun fullHistoryClearEmptiesTheRecentlyClosedStack() {
        val app = browserAppSource()
        // The shared ranged-clear implementation: exactly one
        // stack wipe, inside the ALL branch.
        val ranged = segment(
            app, "fun clearHistoryRange", "fun historyClearCounts"
        )
        assertEquals(1, occurrences(ranged, "recentClosedTabs.clear()"))
        // The clear-data page's own history branch wipes it too.
        val clearFlow = segment(
            app, "onClear = { clearHistorySel", "Screen.DOWNLOADS"
        )
        assertEquals(1, occurrences(clearFlow, "recentClosedTabs.clear()"))
        // And those are the only two stack wipes in the file —
        // no windowed path may grow one.
        assertEquals(2, occurrences(app, "recentClosedTabs.clear()"))
    }

    @Test
    fun geckoClearDataAnswersThroughACompletion() {
        val tc = tabControllerSource()
        val fn = segment(
            tc, "fun clearSiteData(onComplete", "fun clearDataFromHost"
        )
        // The engine result is consumed, on both outcomes.
        assertTrue(fn.contains(".accept("))
        assertTrue(
            "completion must be answered on the null-runtime, " +
                "success, failure and exception paths",
            occurrences(fn, "onComplete()") >= 4
        )
        // The flags are the full labelled spectrum.
        assertTrue(fn.contains("ClearFlags.COOKIES"))
        assertTrue(fn.contains("ClearFlags.DOM_STORAGES"))
        assertTrue(fn.contains("ClearFlags.ALL_CACHES"))
    }

    @Test
    fun clearDataDoneMessageWaitsForEverySelectedHalf() {
        val app = browserAppSource()
        val clearFlow = segment(
            app, "onClear = { clearHistorySel", "Screen.DOWNLOADS"
        )
        // The Gecko half is awaited through its completion now;
        // the old fire-and-forget call shape is gone everywhere.
        assertTrue(clearFlow.contains("GeckoHolder.clearSiteData { halfDone() }"))
        assertFalse(app.contains("GeckoHolder.clearSiteData()"))
        // Both halves feed one latch, and the done callback can
        // only fire through it (or the nothing-async path).
        assertTrue(clearFlow.contains("AtomicInteger("))
        assertTrue(clearFlow.contains("val halfDone: () -> Unit"))
        assertTrue(clearFlow.contains("fireDone()"))
        // The WebView cookie callback answers its half instead
        // of firing done directly.
        val cookieCallback = segment(
            clearFlow, ".removeAllCookies {", "if (halves.get() == 0)"
        )
        assertTrue(cookieCallback.contains("halfDone()"))
        assertFalse(cookieCallback.contains("onDone()"))
    }
}
