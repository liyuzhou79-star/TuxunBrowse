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
 * 4. Mode switches (v0.281.0): the two passes above are keyed on
 *    the active ids only, and entering/leaving fingerprint mode
 *    changes neither — so the group going off screen kept its
 *    active tab's media and JS timers running until the host
 *    lifecycle paused everything. Both passes now also key on
 *    fingerprintMode and resume only while their group is the
 *    on-screen one, so a mode switch runs the very same pass for
 *    the off-screen group (and back), with no second mechanism
 *    in the enter/exit functions themselves.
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
                "if (!fingerprintMode && it.id == activeTabId) " +
                    "it.resumeEngine(true)"
            )
        )
        assertTrue(
            src.contains(
                "if (fingerprintMode && it.id == activeFpTabId) " +
                    "it.resumeEngine(true)"
            )
        )
        assertEquals(
            "both switch passes pause the non-visible tabs",
            2,
            src.split("else it.pauseEngine()").size - 1
        )
    }

    @Test
    fun modeSwitchRunsTheSamePassesForTheOffScreenGroup() {
        val src = browserAppSource()
        // The mode flag is a key of both passes, exactly once
        // each: a mode switch re-runs them, and the on-screen
        // guard in the resume condition (asserted above) turns
        // the off-screen group's run into a full pause, the
        // on-screen group's run into the resume path back.
        assertEquals(
            "normal pass must key on the mode flag",
            1,
            src.split("LaunchedEffect(activeTabId, fingerprintMode)")
                .size - 1
        )
        assertEquals(
            "fingerprint pass must key on the mode flag",
            1,
            src.split("LaunchedEffect(activeFpTabId, fingerprintMode)")
                .size - 1
        )
        // No second pause mechanism hides in the mode entry/exit
        // functions themselves: the span covering all three of
        // them calls neither pause nor resume directly.
        val enterStart = src.indexOf("fun enterFingerprintMode()")
        val spanEnd = src.indexOf("fun applyFingerprintProfile(")
        assertTrue("mode functions must exist", enterStart >= 0)
        assertTrue("mode function span must be bounded", spanEnd > enterStart)
        val modeSpan = src.substring(enterStart, spanEnd)
        assertFalse(
            "enter/exit must not pause engines directly",
            modeSpan.contains("pauseEngine")
        )
        assertFalse(
            "enter/exit must not resume engines directly",
            modeSpan.contains("resumeEngine")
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
