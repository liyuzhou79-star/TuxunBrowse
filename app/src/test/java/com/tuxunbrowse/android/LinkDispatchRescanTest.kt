package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.isSpecialLinkUrl
import com.tuxunbrowse.android.engine.specialLinkScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Link-opening / external-scheme rescan pins (v0.268.0).
 *
 * The audit walked the whole link face: new-window takeover
 * on both engines, the shared special-link dispatcher, the
 * dangerous-scheme lines and download-type links. Two
 * line-level findings, each pinned here in the house style:
 *
 * 1. The popup child's client cancelled EVERY navigation
 *    and forwarded only http targets, so a popup aimed at a
 *    tel:/mailto:/intent: link was swallowed whole — no
 *    dispatch, no word to the user — while the same tap in a
 *    normal tab goes through the shared dispatcher. The
 *    child now mirrors the main client's special-link branch
 *    (gesture-gated; an http(s) fallback is forwarded into a
 *    real new tab). The path is dormant today — the
 *    create-window gate stays off — and is kept at parity
 *    for the day it opens, like the v0.252.0 death guard.
 * 2. The dispatcher's intent: branch toasted "已为你尝试"
 *    BEFORE launching and let the shared launcher toast
 *    "没有找到…" on failure, so a failed hand-out queued
 *    two contradictory messages. The launch is inlined now:
 *    success and failure each get exactly one line.
 *
 * The remaining pins hold the audited set itself: exactly
 * the eight dispatch schemes resolve as special links, the
 * blocked/entry schemes never do, and the face-1 anchors
 * (multi-window gate closed, adopted Gecko sessions inherit
 * the source tab's private mode) stay put.
 */
class LinkDispatchRescanTest {

    private fun tabControllerSource(): String {
        val rel =
            "src/main/java/com/tuxunbrowse/android/engine/TabController.kt"
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val direct = File(dir, rel)
            if (direct.isFile) return direct.readText()
            val inApp = File(dir, "app/$rel")
            if (inApp.isFile) return inApp.readText()
            dir = dir.parentFile
        }
        error("TabController.kt not found from ${System.getProperty("user.dir")}")
    }

    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var from = 0
        while (true) {
            val at = haystack.indexOf(needle, from)
            if (at < 0) return count
            count++
            from = at + needle.length
        }
    }

    @Test
    fun specialLinkSetIsExactlyTheEightDispatchSchemes() {
        for (scheme in listOf(
            "tel", "telprompt", "sms", "smsto",
            "mailto", "geo", "market", "intent"
        )) {
            assertEquals(scheme, specialLinkScheme("$scheme:example"))
            assertTrue(isSpecialLinkUrl("$scheme:example"))
        }
        // Schemes are case-insensitive (RFC 3986).
        assertEquals("tel", specialLinkScheme("TEL:123"))
    }

    @Test
    fun blockedAndEngineSchemesAreNeverSpecialLinks() {
        // The v0.31.0 entry-blocked set, engine-loadable
        // schemes and unlisted app schemes alike: none of
        // these may ever reach the external dispatcher.
        for (url in listOf(
            "javascript:alert(1)", "data:text/html,x",
            "file:///sdcard/x", "content://x/y",
            "blob:https://example.com/x", "about:blank",
            "view-source:https://example.com",
            "magnet:?xt=urn:btih:x", "https://example.com",
            "http://example.com", "example.com:8080/x"
        )) {
            assertNull("must not dispatch: $url", specialLinkScheme(url))
            assertFalse(isSpecialLinkUrl(url))
        }
    }

    @Test
    fun allThreeInterceptionPointsShareTheDispatcher() {
        val src = tabControllerSource()
        assertEquals(
            "main WebView client dispatch call",
            1, occurrences(src, "dispatchSpecialLink(wv.context, target)")
        )
        assertEquals(
            "Gecko onLoadRequest dispatch call",
            1, occurrences(src, "dispatchSpecialLink(appContext, target)")
        )
        assertEquals(
            "popup child dispatch call (v0.268.0 parity)",
            1, occurrences(src, "dispatchSpecialLink(cv.context, target)")
        )
        // Main frame + special is asked at exactly the three
        // interception points, nowhere else.
        assertEquals(
            3, occurrences(src, "isSpecialLinkUrl(target)")
        )
        // The child's dispatcher fallback is forwarded into a
        // real new tab, like any other popup target.
        assertEquals(1, occurrences(src, "forward(fallback)"))
    }

    @Test
    fun intentBranchTellsTheUserExactlyOnce() {
        val src = tabControllerSource()
        assertEquals(
            "success line is toasted at exactly one place",
            1,
            occurrences(
                src, "toast(\"这个链接需要用其他应用打开，已为你尝试\")"
            )
        )
        assertEquals(
            "failure line is toasted at exactly one place",
            1,
            occurrences(src, "toast(\"没有找到能打开这个链接的应用\")")
        )
        assertEquals(
            "the parsed intent no longer goes through the" +
                " two-toast shared launcher",
            0, occurrences(src, "startExternal(parsed")
        )
    }

    @Test
    fun newWindowFaceAnchorsStayPut() {
        val src = tabControllerSource()
        assertEquals(
            "the WebView create-window gate stays off" +
                " (v0.113.0 record)",
            1, occurrences(src, "setSupportMultipleWindows(false)")
        )
        assertTrue(
            "sessions built for adoption inherit the source" +
                " tab's private mode",
            src.contains(".usePrivateMode(incognito)")
        )
        assertTrue(
            "Gecko new sessions are adopted through the" +
                " group-checked handler",
            src.contains("onGeckoNewSession(newSession, uri)")
        )
    }
}
