package com.tuxunbrowse.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Block-third-party-cookies switch (v0.232.0), pinned at the
 * source level the same way as the other privacy wiring (the
 * WebView cookie call needs a live view, so it cannot run in a
 * unit test): the one `setAcceptThirdPartyCookies` call site in
 * TabController must read the user's switch through the tab
 * provider — inverted — and must never go back to the hard-coded
 * allow-everything value it shipped with until this version.
 * The Gecko half of the switch is pinned in
 * [GeckoContentBlockingTest] against the AAR itself.
 */
class ThirdPartyCookieTest {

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

    private fun storeSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/data/Store.kt"
    )

    @Test
    fun webViewCookieCallReadsTheSwitchThroughTheProvider() {
        val src = tabControllerSource()
        assertTrue(src.contains("setAcceptThirdPartyCookies("))
        assertTrue(
            src.contains("!blockThirdPartyCookiesProvider()")
        )
        // The pre-v0.232.0 hard-coded acceptance must not return:
        // it silently overrode any user choice.
        assertFalse(
            src.contains("setAcceptThirdPartyCookies(view, true)")
        )
    }

    @Test
    fun storeKeyDefaultsOffAndTheAppWiresTheProvider() {
        val store = storeSource()
        assertTrue(
            store.contains("KEY_BLOCK_TP_COOKIES = \"block_tp_cookies\"")
        )
        assertTrue(
            store.contains("safeBoolean(KEY_BLOCK_TP_COOKIES, false)")
        )
        val app = browserAppSource()
        assertTrue(app.contains("blockThirdPartyCookiesProvider = {"))
        assertTrue(app.contains("store.blockThirdPartyCookiesEnabled"))
    }

    @Test
    fun settingsRowExistsAndReappliesTheGeckoRuntime() {
        val app = browserAppSource()
        assertTrue(app.contains("Text(\"阻止第三方 Cookie\")"))
        // Flipping the switch writes the Store and pushes the new
        // posture to a live Gecko runtime in the same handler.
        val row = app.substringAfter("Text(\"阻止第三方 Cookie\")")
            .substringBefore("Text(\"不要追踪\")")
        assertTrue(row.contains("store.blockThirdPartyCookiesEnabled = it"))
        assertTrue(row.contains("GeckoHolder.applyPrivacySettings("))
    }
}
