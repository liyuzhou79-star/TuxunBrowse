package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Sniffer and reader-mode rescan, second round (v0.262.0).
 *
 * The first pass over these two WebView-only features (v0.241.0)
 * covered their entry points and dispatch; this round walked
 * the features themselves and pinned two seams:
 *
 * 1. The sniff screen's header reads the tab's LIVE title/URL
 *    while its list is a one-shot snapshot keyed only on the
 *    tab id. A page that navigates while the screen is open
 *    (redirect chain finishing, meta refresh, script
 *    navigation) left the old page's resources listed under
 *    the new page's name, and downloads even took the new page
 *    as their Referer. The collection effect is now keyed on
 *    the URL too, so a navigation simply collects again (the
 *    v0.140.0 generation guard keeps the newest answer).
 * 2. Reader entry is asynchronous and its answer was the last
 *    unguarded one in the late-answer family (translate got a
 *    phase guard in v0.250.0, Gecko print a liveness guard in
 *    v0.254.0): a navigation during extraction let a stale
 *    "ok" set readerActive over the new page (darkening stuck
 *    off, the menu offering to exit a reader mode that never
 *    rendered), or a stale "fail" toast "no article found"
 *    over a page the user never tried to read. Entry now takes
 *    a sequence number in the geckoFindSeq shape; page start
 *    invalidates a pending entry and hands the darkening —
 *    switched off at entry — back to the setting.
 */
class SniffReaderRescanTest {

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
    fun sniffScreenRecollectsWhenTheTabNavigates() {
        val app = browserAppSource()
        val screen = segment(
            app, "private fun SniffScreen(", "private data class DownloadEntry"
        )
        // The collection effect keys on the live URL, not just
        // the tab id, and the generation guard the re-collection
        // relies on is still the one in runCollect.
        assertEquals(
            1, occurrences(screen, "LaunchedEffect(tab?.id, tab?.url)")
        )
        assertTrue(screen.contains("if (seq == collectSeq)"))
        // The header keeps reading the live tab (that is what
        // makes the URL key necessary, not a bug of its own).
        assertTrue(screen.contains("tab?.let { it.title.ifBlank { it.url } }"))
    }

    @Test
    fun readerEntryAnswerIsSequenceAndViewGuarded() {
        val tc = tabControllerSource()
        val entry = segment(
            tc, "fun enterReaderMode(", "fun applyReaderStyle()"
        )
        assertTrue(entry.contains("val seq = ++readerEntrySeq"))
        assertTrue(entry.contains("readerEntryPending = true"))
        // The answer settles only while its sequence and view
        // are still this tab's present.
        assertTrue(
            entry.contains("if (seq == readerEntrySeq && webView === view)")
        )
        assertTrue(entry.contains("readerEntryPending = false"))
        // Both settle branches survive inside the guard: success
        // sets the flag, failure restores darkening and reports.
        assertTrue(entry.contains("readerActive = true"))
        assertTrue(entry.contains("setAlgorithmicDarkening(webDarkProvider())"))
        assertTrue(entry.contains("onFailed()"))
    }

    @Test
    fun pageStartInvalidatesAPendingReaderEntry() {
        val tc = tabControllerSource()
        val started = segment(
            tc, "override fun onPageStarted(", "override fun onReceivedError("
        )
        assertTrue(started.contains("if (readerEntryPending)"))
        assertTrue(started.contains("readerEntrySeq++"))
        // The darkening switched off at entry is handed back for
        // the incoming page, not left off.
        assertTrue(
            started.contains("setAlgorithmicDarkening(webDarkProvider())")
        )
        // The guard fields exist exactly once each.
        assertEquals(1, occurrences(tc, "private var readerEntrySeq = 0"))
        assertEquals(1, occurrences(tc, "private var readerEntryPending = false"))
    }
}
