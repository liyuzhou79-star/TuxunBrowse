package com.tuxunbrowse.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Network / error-surface rescan pins (v0.239.0).
 *
 * Four line-level findings, each pinned at the source level in
 * the house style:
 *
 * 1. The fingerprint group never got the HTTPS-upgrade marker:
 *    openUrl / openUrlInNewTab route into the fingerprint group
 *    BEFORE the normal branches set `httpsUpgraded`, and the
 *    fingerprint shell's own address submit never applied
 *    upgradeToHttps at all — so the fingerprint error page's
 *    http-fallback button (wired since v0.172.0) could never
 *    appear, and the HTTPS-first setting silently did not apply
 *    to addresses typed in that shell.
 * 2. The marker could go stale across an in-page navigation:
 *    nothing re-validated it when a load started, so a load the
 *    page itself started while an upgraded load was in flight
 *    could fail and be offered the http fallback under copy
 *    claiming the app had upgraded it. The tab now records the
 *    upgraded address and both engines clear the marker when a
 *    load starts anywhere else.
 * 3. load(HOME_URL) did not stop an in-flight load: the engine
 *    (kept alive by design) finished in the background and its
 *    finish/location callbacks handed the tab its page back,
 *    yanking the user off the home page. Going home now stops
 *    the load like the stop button does, and late callbacks are
 *    gated so they cannot resurrect the page.
 * 4. The normal shell's menu reload button was the one manual
 *    reload entry that did not re-arm the network-restore
 *    auto-reload shot; it now goes through onReloadPage like
 *    every other entry.
 */
class NetworkErrorRescanTest {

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

    /** The body of [signature] up to the next top-level member. */
    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("missing $signature", start >= 0)
        val rest = source.substring(start)
        val end = rest.indexOf("\n    /**", 1)
        return if (end > 0) rest.substring(0, end) else rest
    }

    @Test
    fun upgradeMarkerIsOnlySetThroughTheRecordingEntryPoint() {
        val app = browserAppSource()
        assertFalse(
            "direct marker writes bypass the recorded address",
            app.contains(".httpsUpgraded = true")
        )
        // Five pre-existing set points (openUrl x3, openUrlInNewTab,
        // typed input) plus the fingerprint routes (openUrl x2,
        // openUrlInNewTab x2, fingerprint-shell submit).
        val calls = app.split("noteHttpsUpgraded(target)").size - 1
        assertTrue("expected >= 10 marker call sites, got $calls", calls >= 10)
        val tab = tabControllerSource()
        assertTrue(tab.contains("fun noteHttpsUpgraded(upgradedUrl: String)"))
        assertTrue(tab.contains("var httpsUpgradedUrl: String?"))
        assertTrue(tab.contains("fun clearHttpsUpgradeMarker()"))
    }

    @Test
    fun bothEnginesRevalidateTheMarkerWhenALoadStarts() {
        val tab = tabControllerSource()
        val webViewStart = functionBody(tab, "override fun onPageStarted(")
        assertTrue(webViewStart.contains("startedUrl != httpsUpgradedUrl"))
        assertTrue(webViewStart.contains("clearHttpsUpgradeMarker()"))
        val geckoStart = functionBody(tab, "override fun onPageStart(")
        assertTrue(geckoStart.contains("startUrl != httpsUpgradedUrl"))
        assertTrue(geckoStart.contains("clearHttpsUpgradeMarker()"))
    }

    @Test
    fun fingerprintShellAppliesTheUpgradeToTypedInput() {
        val app = browserAppSource()
        assertTrue(app.contains("httpsFirstEnabled = store.httpsFirstEnabled"))
        val shell = functionBody(app, "private fun FingerprintShell(")
        assertTrue(shell.contains("httpsFirstEnabled: Boolean = false"))
        assertTrue(
            shell.contains(
                "upgradeToHttps(resolvedInput, httpsFirstEnabled)"
            )
        )
    }

    @Test
    fun goingHomeStopsTheInFlightLoad() {
        val tab = tabControllerSource()
        val load = functionBody(tab, "fun load(target: String)")
        // Only the HOME branch itself: from its check to its return.
        val homeBranch = load.substringAfter("if (target == HOME_URL)")
            .substringBefore("return")
        assertTrue(homeBranch.contains("webView?.stopLoading()"))
        assertTrue(homeBranch.contains("geckoSession?.stop()"))
        assertTrue(homeBranch.contains("progress = 100"))
    }

    @Test
    fun lateEngineCallbacksCannotUnhomeATab() {
        val tab = tabControllerSource()
        val finished = functionBody(tab, "override fun onPageFinished(")
        assertTrue(finished.contains("if (url == HOME_URL) return"))
        val location = functionBody(tab, "override fun onLocationChange(")
        assertTrue(location.contains("newUrl != null && url != HOME_URL"))
    }

    @Test
    fun normalShellMenuReloadRearmsTheAutoReloadShot() {
        val app = browserAppSource()
        assertFalse(
            "the menu reload must not bypass the re-arming path",
            app.contains("showMenu = false; activeTab?.reload()")
        )
        assertTrue(
            app.contains("onClick = { showMenu = false; onReloadPage() }")
        )
        // The fingerprint twin keeps its own re-arming call.
        assertTrue(app.contains("showFpMenu = false"))
    }
}
