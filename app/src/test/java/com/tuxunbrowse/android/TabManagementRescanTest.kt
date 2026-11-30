package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Tab management rescan (v0.270.0). Four faces re-audited
 * against the live sources:
 *
 * 1. The tab-count button in each shell reads the group that
 *    shell actually shows: the normal shell's single mixed
 *    list, and the fingerprint shell — whose `tabs` parameter
 *    the one call site fills with the fingerprint group.
 * 2. Closing settles completely and identically in both
 *    groups: the same neighbour rule picks the next active
 *    tab, destroy() releases engine and thumbnail, and the
 *    batch paths (close-all / close-others / multi-select)
 *    all route through the same per-tab settlement — the
 *    recently-closed stack (cap 10, incognito never recorded)
 *    included.
 * 3. There is deliberately no tab-count cap: the heavy
 *    resources are the capped ones (alive engines, thumbnail
 *    cache), a tab itself is data under the lazy contract,
 *    and the saved-tab archive is one small JSON triple per
 *    tab. These pins keep the caps that DO exist in place.
 * 4. New tabs land on the home page with no forced address
 *    focus in either shell — focus follows the user's tap,
 *    the v0.251.0 keyboard contract.
 *
 * Plus the parent-approved alignment carried by this round:
 * the system-download rows on the downloads screen now use
 * the same formatStorageSize as the Gecko rows instead of
 * printing raw integer KB.
 */
class TabManagementRescanTest {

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

    private fun occurrences(haystack: String, needle: String): Int =
        haystack.split(needle).size - 1

    @Test
    fun systemDownloadRowsShareTheOneSizeFormatter() {
        val src = browserAppSource()
        assertTrue(src.contains("formatStorageSize(done)"))
        assertTrue(src.contains("formatStorageSize(total)"))
        // The old inline-KB shape is gone from the whole file.
        assertEquals(0, occurrences(src, "/ 1024} KB"))
    }

    @Test
    fun tabCountReadsTheGroupEachShellShows() {
        val src = browserAppSource()
        // The fingerprint shell's only call site fills its
        // `tabs` parameter with the fingerprint group, so its
        // count button (count = tabs.size, like the normal
        // shell's) reports fingerprint tabs while in the mode.
        assertTrue(src.contains("FingerprintShell(\n                    tabs = fpTabs,"))
        assertEquals(
            4, occurrences(src, "count = tabs.size")
        )
    }

    @Test
    fun closeNeighbourRuleIsIdenticalInBothGroups() {
        val src = browserAppSource()
        assertEquals(
            1,
            occurrences(
                src,
                "activeTabId = tabs[minOf(idx, tabs.size - 1)].id"
            )
        )
        assertEquals(
            1,
            occurrences(
                src,
                "activeFpTabId = fpTabs[minOf(idx, fpTabs.size - 1)].id"
            )
        )
        // Both groups keep themselves non-empty after a close.
        assertTrue(src.contains("if (tabs.isEmpty()) {\n            newTab(store.mainEngine, false)"))
        assertTrue(src.contains("if (fpTabs.isEmpty()) {\n            newFpTab()"))
    }

    @Test
    fun recentlyClosedStackCapAndIncognitoSkipHold() {
        val src = browserAppSource()
        assertTrue(src.contains("private const val MAX_RECENT_CLOSED = 10"))
        // pushClosedTab skips incognito unconditionally.
        val pushStart = src.indexOf("fun pushClosedTab(tab: BrowserTab)")
        assertTrue(pushStart >= 0)
        val pushBody = src.substring(pushStart, pushStart + 200)
        assertTrue(pushBody.contains("if (tab.incognito) return"))
        // The full history wipe still empties the stack too
        // (v0.261.0 linkage): both clear sites clear it.
        assertEquals(2, occurrences(src, "recentClosedTabs.clear()"))
    }

    @Test
    fun batchClosesRouteThroughPerTabSettlement() {
        val src = browserAppSource()
        // Multi-select close: one regular close per tab,
        // reversed so the stack keeps the original order.
        assertTrue(
            src.contains(
                "selectedTabs.asReversed().forEach {\n                                        onCloseTab(it)"
            )
        )
        // Fingerprint close-all: one regular close per tab.
        assertTrue(
            src.contains("fpTabs.toList().forEach { closeFpTab(it) }")
        )
        // destroy() releases the thumbnail with the tab.
        assertTrue(
            tabControllerSource()
                .contains("ThumbnailCache.onTabDestroyed(this)")
        )
    }

    @Test
    fun tabGridsKeyByTabIdInBothShells() {
        val src = browserAppSource()
        assertTrue(src.contains("gridItems(visibleTabs, key = { it.id })"))
        assertTrue(src.contains("gridItems(visibleFpTabs, key = { it.id })"))
    }
}
