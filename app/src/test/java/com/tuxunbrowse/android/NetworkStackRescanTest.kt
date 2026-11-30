package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.PrivacySignals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Network-stack details rescan (v0.274.0). The audit re-read
 * four faces of the network stack:
 *
 * 1. Mixed content: the WebView factory pins
 *    MIXED_CONTENT_NEVER_ALLOW, and GeckoView 132 exposes no
 *    mixed-content setting at all (the pinned AAR's
 *    GeckoRuntimeSettings / GeckoSessionSettings method tables
 *    carry none), so the Gecko side rides the engine default
 *    with no app override. The pin existed in source but —
 *    unlike its factory neighbours (the zoom trio, form-data
 *    saving, the media gesture gate) — had no test keeping it
 *    from silently drifting. It is pinned here now.
 * 2. Redirects and navigation: the only navigation overrides
 *    are the two shouldOverrideUrlLoading clients (tab and
 *    popup child) and Gecko's onLoadRequest; plain http/https
 *    navigations fall through untouched, so server 3xx chains
 *    are the engines' own business.
 * 3. Cache: the factory pins LOAD_DEFAULT (honour the
 *    server's cache headers); no other cache mode is set
 *    anywhere. The platform cache is per-application, so the
 *    clear-data flow's clearCache(true) covers every WebView
 *    including fingerprint tabs, while per-combination
 *    isolation is claimed only for cookies and site data —
 *    exactly what the fingerprint home copy says.
 * 4. Encoding and headers: the app never sets a default text
 *    encoding and never forces one over a page's own
 *    declaration, and the only headers it adds to its own
 *    initiated page loads are the user's DNT / Sec-GPC
 *    signals — pinned behaviourally on [PrivacySignals.headers].
 */
class NetworkStackRescanTest {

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
    fun mixedContentStaysNeverAllowExactlyOnce() {
        val src = tabControllerSource()
        assertEquals(
            1, src.split("MIXED_CONTENT_NEVER_ALLOW").size - 1
        )
        // The two permissive modes must never appear.
        assertFalse(src.contains("MIXED_CONTENT_ALWAYS_ALLOW"))
        assertFalse(src.contains("MIXED_CONTENT_COMPATIBILITY_MODE"))
    }

    @Test
    fun cacheModeStaysPlatformDefaultExactlyOnce() {
        val src = tabControllerSource()
        assertEquals(
            1,
            src.split(
                "cacheMode = android.webkit.WebSettings.LOAD_DEFAULT"
            ).size - 1
        )
        // No cache-forcing mode is set anywhere in the factory.
        assertFalse(src.contains("LOAD_CACHE"))
        assertFalse(src.contains("LOAD_NO_CACHE"))
    }

    @Test
    fun noTextEncodingOverrideAnywhere() {
        // The app must not pin or force a text encoding over a
        // page's own declaration; neither configuration site
        // (the tab factory, the self-check view) may name the
        // setter.
        assertFalse(
            tabControllerSource().contains("TextEncodingName")
        )
        assertFalse(
            browserAppSource().contains("TextEncodingName")
        )
    }

    @Test
    fun navigationOverridesAreExactlyTheAuditedThree() {
        val src = tabControllerSource()
        // Tab client + popup-child client, and Gecko's single
        // load-request gate. A fourth override would be a new
        // place where navigations can be diverted.
        assertEquals(
            2, src.split("shouldOverrideUrlLoading").size - 1
        )
        assertEquals(
            1, src.split("override fun onLoadRequest").size - 1
        )
    }

    @Test
    fun privacyHeadersCarryOnlyTheTwoUserSignals() {
        assertEquals(
            emptyMap<String, String>(),
            PrivacySignals().headers()
        )
        assertEquals(
            mapOf("DNT" to "1"),
            PrivacySignals(doNotTrack = true).headers()
        )
        assertEquals(
            mapOf("Sec-GPC" to "1"),
            PrivacySignals(globalPrivacyControl = true).headers()
        )
        assertEquals(
            mapOf("DNT" to "1", "Sec-GPC" to "1"),
            PrivacySignals(
                doNotTrack = true, globalPrivacyControl = true
            ).headers()
        )
        // The WebRTC switch is a script-surface signal only; it
        // must never grow a header.
        assertTrue(
            PrivacySignals(webRtcDisabled = true).headers().isEmpty()
        )
    }
}
