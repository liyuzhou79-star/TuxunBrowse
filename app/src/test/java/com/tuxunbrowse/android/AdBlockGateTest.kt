package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.AdBlocker
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The v0.231.0 cold-start gate and the popup-child hook.
 *
 * The gate: before v0.231.0 the shipped lists parsed into
 * HashSets on a background thread for a second or two after a
 * cold start, and requests in that window matched only the
 * 40-entry supplement — a user who tested blocking immediately
 * after updating measured supplement-only coverage. The load is
 * now a byte read plus an offset index, and the request path
 * waits out an in-flight load (bounded, background threads
 * only). These pins keep both halves from quietly regressing:
 * the wait exists in the matcher, and both WebView clients —
 * the main tab client and the window.open popup child, which
 * used to have no hook at all — funnel through the one shared
 * blocking helper.
 */
class AdBlockGateTest {

    private fun sourceOf(rel: String): String {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val direct = File(dir, rel)
            if (direct.isFile) return direct.readText()
            val inApp = File(dir, "app/$rel")
            if (inApp.isFile) return inApp.readText()
            dir = dir.parentFile
        }
        error("source $rel not found from " +
            System.getProperty("user.dir"))
    }

    @Test
    fun matcherWaitsForAnInFlightLoad() {
        val source = sourceOf(
            "src/main/java/com/tuxunbrowse/android/" +
                "engine/AdBlocker.kt"
        )
        assertTrue(source.contains("awaitListsIfLoading"))
        assertTrue(source.contains("loadLatch.await"))
        assertTrue(source.contains("GATE_TIMEOUT_MS"))
        // The production load builds the byte index, not sets.
        assertTrue(source.contains("SortedHostIndex.fromBytes"))
    }

    @Test
    fun bothWebViewClientsShareTheBlockingHook() {
        val source = sourceOf(
            "src/main/java/com/tuxunbrowse/android/" +
                "engine/TabController.kt"
        )
        // Main tab client + popup child client.
        assertEquals(
            2,
            source.split("override fun shouldInterceptRequest")
                .size - 1
        )
        // Definition plus the two call sites.
        assertTrue(
            source.split("adBlockResponseOrNull(").size - 1 >= 3
        )
        // The child client's region routes through the helper
        // too (counting onto the opener view, per the helper's
        // contract — the child itself is unattached).
        val childRegion = source.substring(
            source.indexOf("child.webViewClient = object")
        )
        assertTrue(childRegion.contains("adBlockResponseOrNull("))
        assertTrue(childRegion.contains("wv, request.url?.host"))
    }

    @Test
    fun countsFollowTheInstalledLists() {
        BlocklistTestData.ensureInstalled()
        assertTrue(AdBlocker.listsReady)
        assertEquals(
            BlocklistTestData.assetLines(AdBlocker.STANDARD_ASSET)
                .size + AdBlocker.supplementHostList.size,
            AdBlocker.blockedHostCount
        )
        assertEquals(
            BlocklistTestData.assetLines(AdBlocker.STRICT_ASSET)
                .size,
            AdBlocker.strictHostCount
        )
    }

    @Test
    fun supplementAnswersBeforeAnyLoad() {
        // With nothing installed (or an install from another
        // test class — the asserted hosts answer the same
        // either way), the supplement is in force and plain
        // sites are not blocked: the fallback the gate waits
        // to replace, never a hang and never a blank-everything
        // failure.
        assertTrue(AdBlocker.isBlockedHost("tanx.com"))
        assertFalse(AdBlocker.isBlockedHost("example.com"))
    }
}
