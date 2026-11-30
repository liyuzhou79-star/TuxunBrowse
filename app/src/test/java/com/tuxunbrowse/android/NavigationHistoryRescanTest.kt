package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Navigation / history-surface rescan pins (v0.267.0).
 *
 * Two line-level findings, each pinned at the source level in
 * the house style:
 *
 * 1. Gecko history entries carried the wrong title. The WebView
 *    side records a visit in onPageFinished, where the view's
 *    title already belongs to the finished page; the Gecko side
 *    recorded in onLocationChange, where the tab's title state
 *    still holds the PREVIOUS page's title (the new page's only
 *    arrives later, on ContentDelegate.onTitleChange) — or the
 *    empty string for a tab's first page, which recordVisit
 *    turns into the bare URL. No path ever corrected the entry.
 *    The record now happens in onPageStop with the title the
 *    load itself reported; a committed flag set by
 *    onLocationChange keeps the recorded set of loads identical
 *    to the old location-point set.
 * 2. On the native home page, every back/forward entry except
 *    the system back layers still looked live. Going home does
 *    not reset the tab's stack state (by design — the engine
 *    stack survives), and the bottom bars, both menus' circle
 *    rows and the normal shell's edge-swipe strips read only
 *    that state, so on home they were enabled and fired
 *    goBack/goForward into the hidden engine, silently moving
 *    its stack and changing where a later back would land. All
 *    of them now carry the same isHome term the back layers
 *    have always carried.
 */
class NavigationHistoryRescanTest {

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

    private fun tabControllerSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/engine/TabController.kt"
    )

    private fun browserAppSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
    )

    /** Body of one delegate override: up to the next override. */
    private fun overrideBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("missing $signature", start >= 0)
        val rest = source.substring(start + signature.length)
        val end = rest.indexOf("\n            override fun ")
        return if (end > 0) rest.substring(0, end) else rest
    }

    private fun occurrences(source: String, needle: String): Int =
        source.split(needle).size - 1

    @Test
    fun geckoVisitRecordedAtFinishWithTheLoadsOwnTitle() {
        val tc = tabControllerSource()
        val location = overrideBody(tc, "override fun onLocationChange(")
        assertTrue(
            "onLocationChange must only mark the load committed",
            location.contains("geckoLoadCommitted = true")
        )
        assertFalse(
            "onLocationChange must not write history any more",
            location.contains("onVisit(")
        )
        val start = overrideBody(tc, "override fun onPageStart(")
        assertTrue(
            "onPageStart must reset the per-load history state",
            start.contains("geckoLoadCommitted = false") &&
                start.contains("geckoLoadTitle = \"\"")
        )
        val title = overrideBody(tc, "override fun onTitleChange(")
        assertTrue(
            "onTitleChange must feed the load's own title",
            title.contains("geckoLoadTitle = newTitle")
        )
        val stop = overrideBody(tc, "override fun onPageStop(")
        assertTrue(
            "onPageStop must record the visit, incognito-guarded",
            stop.contains("if (geckoLoadCommitted && !incognito &&") &&
                stop.contains("url.startsWith(\"http\")") &&
                stop.contains("onVisit(geckoLoadTitle, url)")
        )
    }

    @Test
    fun webViewVisitShapeUnchanged() {
        val tc = tabControllerSource()
        val finished = overrideBody(tc, "override fun onPageFinished(")
        assertTrue(
            "WebView still records at finish with the page's title",
            finished.contains(
                "if (!incognito && u.startsWith(\"http\")) " +
                    "onVisit(title, u)"
            )
        )
    }

    @Test
    fun homeStateGreysEveryBackForwardEntryInBothShells() {
        val app = browserAppSource()
        // Five gated sites per direction: normal bottom bar
        // (enabled + tint), normal menu, fingerprint bottom bar,
        // fingerprint menu.
        assertEquals(
            "every back entry must carry the isHome term",
            5, occurrences(app, "activeTab?.canGoBack == true &&")
        )
        assertEquals(
            "every forward entry must carry the isHome term",
            5, occurrences(app, "activeTab?.canGoForward == true &&")
        )
        assertFalse(
            "no bare back enabled remains",
            app.contains("enabled = activeTab?.canGoBack == true\n")
        )
        assertFalse(
            "no bare forward enabled remains",
            app.contains("enabled = activeTab?.canGoForward == true\n")
        )
        // The edge-swipe strips stay off the home page entirely.
        assertTrue(
            "edge-swipe composition must exclude the home page",
            app.contains(
                "if (activeTab != null && activeTab?.isHome == false &&"
            )
        )
    }

    @Test
    fun backForwardStayThinEngineDelegations() {
        val tc = tabControllerSource()
        // The stacks belong to the engines; the app never rewrites
        // them, it only delegates.
        assertTrue(tc.contains("Engine.WEBVIEW -> webView?.goBack()"))
        assertTrue(tc.contains("Engine.GECKO -> geckoSession?.goBack()"))
        assertTrue(tc.contains("Engine.WEBVIEW -> webView?.goForward()"))
        assertTrue(tc.contains("Engine.GECKO -> geckoSession?.goForward()"))
    }
}
