package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Three-shell parity rescan pins (v0.248.0).
 *
 * Two line-level findings, both the recurring "the normal
 * shell has it, the fingerprint shell missed it" shape:
 *
 * 1. The fingerprint shell carried only ONE back layer — the
 *    address-focus layer added in v0.227.0. The web-history
 *    layer and the engine-unavailable layer the normal shell
 *    has had since the v0.37.0 / v0.84.0 back audits were
 *    never ported, so on a fingerprint web page the system
 *    back key fell through every layer and finished the
 *    activity (leaving the app and the mode instead of going
 *    back inside the tab), and on the fingerprint
 *    engine-unavailable page it left the app instead of going
 *    home. The two layers are now declared in the fingerprint
 *    shell, weakest-first, before the address-focus layer —
 *    the normal shell's declaration order.
 *
 * 2. The fingerprint shell had no fullscreen branch at all.
 *    A fingerprint page asking for WebView fullscreen set the
 *    app-wide state (system bars hid, keep-screen-on engaged,
 *    the root back handler armed), but the fullscreen view is
 *    rendered only by the normal shell's early-return block,
 *    which is not composed in fingerprint mode — the video
 *    never appeared. Worse, the root back handler resolved
 *    only the normal group's active tab, so exiting answered
 *    a tab that was not fullscreen and cleared the state
 *    anyway: the fingerprint tab's custom-view callback was
 *    never answered and its WebView stayed in fullscreen with
 *    its page content hidden. The shell now takes the same
 * fullscreenView / onExitFullscreen pair as the normal shell
 *    and renders the same early-return block, and the root
 *    handler resolves the on-screen group's active tab.
 */
class ShellParityRescanTest {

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

    /** The FingerprintShell composable's own text. */
    private fun fingerprintShellSlice(app: String): String {
        val start = app.indexOf("private fun FingerprintShell(")
        assertTrue("FingerprintShell not found", start >= 0)
        val end = app.indexOf("internal fun selfCheckSummaryOf", start)
        assertTrue("shell slice end not found", end > start)
        return app.substring(start, end)
    }

    @Test
    fun fingerprintShellHasTheNormalShellsBackLayers() {
        val shell = fingerprintShellSlice(browserAppSource())
        val webBack = shell.indexOf(
            "enabled = activeTab != null && !activeTab.isHome &&"
        )
        val fallbackBack = shell.indexOf(
            "BackHandler(enabled = activeTab?.engineUnavailable == true)"
        )
        val addressBack = shell.indexOf(
            "BackHandler(enabled = addressFocused) {"
        )
        assertTrue("web-history back layer missing", webBack >= 0)
        assertTrue("engine-unavailable back layer missing", fallbackBack >= 0)
        assertTrue("address-focus back layer missing", addressBack >= 0)
        // Weakest-first declaration order, mirroring the normal
        // shell: web back < fallback page < address focus (the
        // later declaration wins when several are enabled).
        assertTrue(
            "back layers out of order",
            webBack < fallbackBack && fallbackBack < addressBack
        )
        assertTrue(
            "web back layer must go back inside the tab",
            shell.substring(webBack, fallbackBack)
                .contains("activeTab?.goBack()")
        )
        assertTrue(
            "fallback back layer must go home",
            shell.substring(fallbackBack, addressBack)
                .contains("activeTab?.load(HOME_URL)")
        )
    }

    @Test
    fun fingerprintShellRendersWebViewFullscreen() {
        val app = browserAppSource()
        val shell = fingerprintShellSlice(app)
        assertTrue(
            "shell signature lacks the fullscreen pair",
            shell.contains("fullscreenView: android.view.View? = null") &&
                shell.contains("onExitFullscreen: () -> Unit = {}")
        )
        val fullscreenBlock = shell.indexOf("if (fullscreenView != null) {")
        assertTrue("fullscreen early-return block missing", fullscreenBlock >= 0)
        assertTrue(
            "fullscreen block must render the view",
            shell.substring(fullscreenBlock)
                .contains("factory = { fullscreenView }")
        )
        // The early return precedes every back layer in the
        // shell, so during fullscreen no shell handler is
        // composed and the root handler owns the key — the
        // normal shell's construction.
        val firstBack = shell.indexOf("BackHandler(")
        assertTrue(
            "fullscreen block must precede the back layers",
            firstBack > fullscreenBlock
        )
        // Both shells receive the app-wide fullscreen view.
        assertEquals(
            "both shell call sites must pass fullscreenView",
            2, app.split("fullscreenView = fullscreenView,").size - 1
        )
    }

    @Test
    fun fullscreenExitResolvesTheOnScreenGroup() {
        val app = browserAppSource()
        val root = app.indexOf("BackHandler(enabled = fullscreenView != null)")
        assertTrue("root fullscreen back handler not found", root >= 0)
        val block = app.substring(root, root + 1200)
        assertTrue(
            "root handler must branch on the on-screen group",
            block.contains("if (fingerprintMode)") &&
                block.contains("activeFpTab()?.exitFullscreen()") &&
                block.contains("activeTab()?.exitFullscreen()")
        )
        // The fingerprint call site's exit button resolves its
        // own group's tab too (root handler + call site = 2).
        assertTrue(
            "fingerprint exit must resolve the fingerprint tab",
            app.split("activeFpTab()?.exitFullscreen()").size - 1 >= 2
        )
    }
}
