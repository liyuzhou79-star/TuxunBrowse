package com.tuxunbrowse.android

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Tab teardown exception guards, pinned at the source level
 * (v0.235.0 stability audit).
 *
 * The audit walked every engine call inside BrowserTab.destroy()
 * and exitFullscreen() and found the Gecko side of the teardown
 * was the one unguarded stretch left: the WebView side wraps
 * every step (detach, stopLoading, destroy, the popup child's
 * destroy), the twin geckoSession.close() in sleepEngine() is
 * wrapped, and the twin onCustomViewHidden call in
 * onShowCustomView is wrapped — but destroy()'s own
 * geckoSession?.close() and exitFullscreen()'s
 * onCustomViewHidden() / exitFullScreen() calls were bare.
 * exitFullscreen() runs from the back handler and from
 * destroy(); destroy() itself is called from closeTab,
 * recreateTab, the fingerprint rebuild and the group teardown,
 * none of which wrap it — a throw from a dying session would
 * have skipped the geckoSession/geckoView nulls at the end of
 * destroy(), then skipped the caller's tab-list update
 * (tabs.remove in closeTab), leaving a half-dead tab in the
 * list with its exception bubbling into a UI event handler.
 * The fix wraps the three calls exactly like their twins; no
 * behaviour changes on the non-throwing path. These tests pin
 * the guards so the asymmetry cannot creep back.
 */
class TabDestroyGuardTest {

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

    /** The body of [signature] up to the next top-level member. */
    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("missing $signature", start >= 0)
        val rest = source.substring(start)
        val end = rest.indexOf("\n    /**", 1)
        return if (end > 0) rest.substring(0, end) else rest
    }

    @Test
    fun destroyWrapsGeckoSessionClose() {
        val body = functionBody(tabControllerSource(), "fun destroy() {")
        assertTrue(
            "destroy() must wrap geckoSession?.close() in try",
            body.contains("try {\n            geckoSession?.close()")
        )
        // The nulls the guard protects must still be there, after
        // the close.
        val closeAt = body.indexOf("geckoSession?.close()")
        val nullAt = body.indexOf("geckoSession = null")
        assertTrue(nullAt > closeAt)
    }

    @Test
    fun exitFullscreenWrapsBothEngineCalls() {
        val body = functionBody(
            tabControllerSource(), "fun exitFullscreen() {"
        )
        assertTrue(
            "exitFullscreen() must wrap onCustomViewHidden in try",
            body.contains(
                "try {\n            customViewCallback?.onCustomViewHidden()"
            )
        )
        assertTrue(
            "exitFullscreen() must wrap exitFullScreen in try",
            body.contains("try {\n            geckoSession?.exitFullScreen()")
        )
        // The callback field is still cleared between the two
        // calls, outside the first guard, so it always happens.
        val hiddenAt = body.indexOf("onCustomViewHidden()")
        val clearedAt = body.indexOf("customViewCallback = null")
        val exitAt = body.indexOf("exitFullScreen()")
        assertTrue(clearedAt > hiddenAt && exitAt > clearedAt)
    }

    @Test
    fun destroyKeepsWebViewSideGuards() {
        // The asymmetry must not be "fixed" by stripping the
        // guards that were already there.
        val body = functionBody(tabControllerSource(), "fun destroy() {")
        assertTrue(body.contains("it.stopLoading()"))
        assertTrue(body.contains("it.destroy()"))
        val catches = body.split("catch (t: Throwable)").size - 1
        assertTrue(
            "destroy() keeps its guarded engine calls (found $catches)",
            catches >= 3
        )
    }
}
