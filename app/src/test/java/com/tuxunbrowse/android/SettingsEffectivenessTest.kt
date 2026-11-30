package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Settings-effectiveness rescan (v0.247.0). The audit traced
 * every settings row to its consumption points; two timing
 * defects were real and are pinned here at the source level
 * (the WebView calls need live views, so they cannot run in a
 * unit test — same approach as ThirdPartyCookieTest):
 *
 * 1. The block-third-party-cookies switch reached live WebView
 *    tabs only when each view happened to be (re)created: the
 *    one `setAcceptThirdPartyCookies` call sat inside view
 *    configuration, and the settings handler re-postured only
 *    the Gecko runtime. The popup child WebView never got the
 *    policy at all. The policy now lives in one helper that
 *    configuration, the popup child and a live re-apply all go
 *    through, and the settings switch (and a backup restore)
 *    re-applies it to every live view in both tab groups.
 * 2. The immediate-effect callbacks for text zoom, web dark
 *    and reader style iterated only the normal tab group,
 *    although the settings page is reachable from the
 *    fingerprint shell and fingerprint tabs stay alive while
 *    it is open — their live WebViews kept the old value until
 *    a rebuild, under a text-zoom row that promises open pages
 *    follow at once. All live-apply walks (settings callbacks
 *    and the backup-restore path) now cover both groups.
 */
class SettingsEffectivenessTest {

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

    @Test
    fun cookiePolicyHasOneWriterAndEveryViewGoesThroughIt() {
        val src = tabControllerSource()
        // The platform call exists exactly once, inside the
        // helper — no second site can drift back to a hard-coded
        // or configure-time-only policy.
        assertEquals(
            1,
            src.split("setAcceptThirdPartyCookies(").size - 1
        )
        assertTrue(src.contains("private fun applyCookiePolicy(view: WebView)"))
        // View configuration goes through the helper.
        assertTrue(src.contains("applyCookiePolicy(view)"))
        // The popup child — a bare WebView that never sees
        // createWebView — gets the policy at creation too.
        assertTrue(src.contains("applyCookiePolicy(child)"))
        // The live re-apply the settings page calls targets the
        // tab's current view, if it has one.
        assertTrue(src.contains("fun applyThirdPartyCookiePolicy()"))
        assertTrue(src.contains("webView?.let { applyCookiePolicy(it) }"))
    }

    @Test
    fun cookieSwitchReappliesToLiveWebViewsInBothGroups() {
        val app = browserAppSource()
        // The settings row itself fires the WebView re-apply
        // callback next to the Gecko runtime re-apply.
        val row = app.substringAfter("Text(\"阻止第三方 Cookie\")")
            .substringBefore("Text(\"不要追踪\")")
        assertTrue(row.contains("onBlockTpCookiesChange()"))
        // The parent wires that callback to a both-groups walk
        // over the live re-apply.
        val wiring = app.substringAfter("onBlockTpCookiesChange = {")
            .substringBefore("applyThirdPartyCookiePolicy()")
        assertTrue(wiring.contains("(tabs + fpTabs).forEach"))
        // A backup restore performs the same re-apply, so an
        // imported value behaves exactly like flipping the
        // switch by hand.
        val restore = app
            .substringAfter("s.blockThirdPartyCookiesEnabled?.let")
            .substringBefore("s.translateTargetLanguage")
        assertTrue(restore.contains("applyThirdPartyCookiePolicy()"))
        assertTrue(restore.contains("(tabs + fpTabs).forEach"))
    }

    @Test
    fun liveApplyCallbacksCoverBothTabGroups() {
        val app = browserAppSource()
        // Each immediate-effect apply now walks both groups at
        // both call sites (settings callback + backup restore).
        assertEquals(
            2,
            app.split("(tabs + fpTabs).forEach { it.applyTextZoom(percent) }").size - 1
        )
        assertEquals(
            2,
            app.split("(tabs + fpTabs).forEach { it.applyWebDark(enabled) }").size - 1
        )
        assertEquals(
            2,
            app.split("(tabs + fpTabs).forEach { it.applyReaderStyle() }").size - 1
        )
        // And no normal-group-only walk of these applies remains.
        val normalOnly = Regex(
            "(?m)^\\s+tabs\\.forEach \\{ it\\.(applyTextZoom|applyWebDark|applyReaderStyle)"
        )
        assertFalse(normalOnly.containsMatchIn(app))
    }
}
