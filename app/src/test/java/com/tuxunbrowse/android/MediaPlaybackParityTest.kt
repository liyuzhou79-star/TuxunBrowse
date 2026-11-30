package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Media playback parity (v0.259.0 audit). Three seams where the
 * two engines, or a page-facing control, did not live by the
 * app's own media rules:
 *
 * 1. Tab switch: Gecko sessions were deactivated on switch so a
 *    non-visible tab goes silent, but a WebView tab got no
 *    switch-time call at all — leaving composition stops frame
 *    rendering, yet media and timers are paused by onPause(),
 *    not by detaching, so a video left playing in a WebView tab
 *    could keep sounding after the switch. Both switch passes
 *    now resume the visible tab and pause every other one.
 * 2. Autoplay: the WebView side pins the user-gesture gate, but
 *    the Gecko permission handler answered both autoplay
 *    permissions with an unconditional allow, so the same page
 *    could start audible media on its own in a Firefox tab.
 *    The answer is deny now — one rule for both engines.
 * 3. The page-guard panel's picture-in-picture button silently
 *    did nothing when the engine exposes no PiP API at all (the
 *    WebView case): the fallback toast now fires there too, so
 *    the button always answers.
 */
class MediaPlaybackParityTest {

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

    private fun pageGuardSource(): String = sourceOf(
        "src/main/assets/page_guard.js"
    )

    @Test
    fun webViewAutoplayGateStaysPinned() {
        assertTrue(
            tabControllerSource().contains(
                "mediaPlaybackRequiresUserGesture = true"
            )
        )
    }

    @Test
    fun geckoAutoplayIsDeniedToMatchTheWebViewGate() {
        val src = browserAppSource()
        // The two autoplay constants form their own branch whose
        // answer is deny.
        val start = src.indexOf("PERMISSION_AUTOPLAY_INAUDIBLE")
        assertTrue("autoplay branch must exist", start >= 0)
        val answer = src.indexOf("-> respond(", start)
        assertTrue("autoplay branch must answer", answer > start)
        assertTrue(
            "autoplay must be denied, not allowed",
            src.substring(start, answer)
                .contains("PERMISSION_AUTOPLAY_AUDIBLE") &&
                src.startsWith("-> respond(deny)", answer)
        )
        // And they no longer ride in the silent-allow group with
        // media-key-system / persistent-storage.
        assertFalse(
            src.contains(
                "PERMISSION_AUTOPLAY_AUDIBLE,\n" +
                    "            GeckoSession.PermissionDelegate." +
                    "PERMISSION_MEDIA_KEY_SYSTEM_ACCESS"
            )
        )
    }

    @Test
    fun tabSwitchPausesSwitchedAwayTabsInBothGroups() {
        val src = browserAppSource()
        assertTrue(
            src.contains(
                "if (it.id == activeTabId) it.resumeEngine(true)"
            )
        )
        assertTrue(
            src.contains(
                "if (it.id == activeFpTabId) it.resumeEngine(true)"
            )
        )
        assertEquals(
            "both switch passes pause the non-visible tabs",
            2,
            src.split("else it.pauseEngine()").size - 1
        )
    }

    @Test
    fun guardPipButtonAlwaysAnswers() {
        val js = pageGuardSource()
        // One toast for a rejected PiP request, one for the
        // no-API-at-all case (the WebView shape): the button
        // never swallows a tap silently.
        assertEquals(
            2,
            js.split("当前浏览器不支持画中画").size - 1
        )
    }
}
