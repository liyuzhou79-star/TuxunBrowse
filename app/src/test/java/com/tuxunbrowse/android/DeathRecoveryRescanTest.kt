package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Death-recovery rescan (v0.252.0): every WebView client in the
 * app must answer a renderer death, not just the tab client.
 *
 * The platform contract (stated in the tab client's own
 * comment since its recovery was wired) is that returning true
 * from onRenderProcessGone keeps the app alive and returning
 * false — the default — lets the system end the whole app
 * process. All WebViews in the app share ONE renderer process
 * (the platform's documented model), so when the system kills
 * that process the callback is delivered to every live WebView,
 * and any client that does not override it can take the entire
 * app down despite the tab client's in-place rebuild.
 *
 * The rescan found exactly one override in the codebase (the
 * tab client) against three WebViewClient implementations:
 * the fingerprint self-check probe view — live, attached to
 * the fingerprint home, loading a blank page and running
 * probes for up to the 20-second watchdog window — and the
 * window.open popup child (unreachable while the
 * multiple-windows gate stays closed, but actively maintained:
 * it gained the shared ad-block hook in v0.231.0). Both now
 * override the callback and return true; the self-check
 * additionally settles its run with an honest row, the child
 * drops itself so the opener's recovery proceeds.
 */
class DeathRecoveryRescanTest {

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
    fun everyWebViewClientOverridesRenderProcessGone() {
        // TabController carries two clients: the tab's own
        // (override since its recovery was wired) and the popup
        // child's (added by this rescan).
        assertEquals(
            "TabController must carry exactly two " +
                "onRenderProcessGone overrides (tab + popup child)",
            2, occurrences(
                tabControllerSource(), "override fun onRenderProcessGone"
            )
        )
        // BrowserApp carries one client: the self-check probe's.
        assertEquals(
            "BrowserApp must carry exactly one " +
                "onRenderProcessGone override (self-check probe)",
            1, occurrences(
                browserAppSource(), "override fun onRenderProcessGone"
            )
        )
    }

    @Test
    fun selfCheckDeathSettlesTheRunHonestly() {
        val src = browserAppSource()
        assertTrue(
            "the self-check death must settle with its honest row",
            src.contains("自查时页面进程被系统结束，请重试")
        )
        assertTrue(
            "the settle must be guarded by the running run's identity",
            src.contains(
                "if (selfCheckRunning && checkWebView === view)"
            )
        )
    }

    @Test
    fun popupChildDeathDropsTheChild() {
        val src = tabControllerSource()
        // forward() checks identity once; the death override is
        // the second identity-guarded drop point.
        assertTrue(
            "the popup child must be dropped under its identity check",
            occurrences(src, "popupChild === child") >= 2
        )
        assertTrue(
            "the tab client's own recovery report must stay wired",
            src.contains("onRendererGone(url)")
        )
    }
}
