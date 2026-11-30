package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Zoom and layout rescan (v0.260.0). The audit re-read the
 * gesture-zoom switches, the whole text-size chain and the
 * font-boosting record for both engines:
 *
 * 1. The one real gap: pinch and double-tap zoom run on the
 *    WebView's built-in mechanisms, but per the platform
 *    contract those only work while supportZoom is on — and
 *    that master switch still rode the platform default while
 *    its two subordinate switches were pinned explicitly in
 *    the same configuration block whose earlier passes pin
 *    defaults precisely so an OEM WebView cannot drift them.
 *    The master switch is pinned now; these tests keep the
 *    whole trio pinned.
 * 2. Font boosting stays off in both engines: the WebView
 *    side never sets a layout algorithm (the v0.211.0 record),
 *    and the Gecko side never enables font inflation (the
 *    GeckoView 132 default is off). Either call appearing in
 *    the main source reopens that record, so both strings are
 *    pinned absent here.
 * 3. The text-size steps and the Gecko factor path are
 *    pinned at their audited shapes: four steps in the
 *    settings UI, a 100 default in the store, and the Gecko
 *    application always disabling the engine's automatic
 *    (system font scale) adjustment before setting the
 *    factor, with runtime creation reading the saved value
 *    from the same store key.
 */
class ZoomLayoutRescanTest {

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
    fun zoomTrioIsFullyPinnedInTheConfigurationBlock() {
        val src = tabControllerSource()
        // Each switch of the trio appears exactly once in the
        // file, so no second configuration site can drift one
        // of them apart from the others.
        assertEquals(1, src.split("setSupportZoom(true)").size - 1)
        assertEquals(1, src.split("builtInZoomControls = true").size - 1)
        assertEquals(1, src.split("displayZoomControls = false").size - 1)
        // And the master switch is pinned inside the same
        // block, ahead of the mechanisms it gates.
        val master = src.indexOf("setSupportZoom(true)")
        val mechanisms = src.indexOf("builtInZoomControls = true")
        assertTrue(master in 1 until mechanisms)
    }

    @Test
    fun fontBoostingStaysOffInBothEngines() {
        val src = tabControllerSource()
        // WebView font boosting (the v0.211.0 record): the app
        // never sets a layout algorithm, so the platform
        // default (NORMAL, no boosting) stands.
        assertFalse(src.contains("layoutAlgorithm"))
        assertFalse(src.contains("LayoutAlgorithm"))
        // Gecko twin: font inflation is never enabled (the
        // GeckoView 132 default is off).
        assertFalse(src.contains("setFontInflationEnabled"))
    }

    @Test
    fun textZoomStepsAndStoreDefaultArePinned() {
        // The settings UI offers exactly the four audited
        // steps, and the store default is the 100% step.
        assertTrue(
            browserAppSource().contains(
                "listOf(85 to \"小\", 100 to \"标准\", " +
                    "115 to \"大\", 130 to \"特大\")"
            )
        )
        assertTrue(storeSource().contains("safeInt(KEY_TEXT_ZOOM, 100)"))
    }

    @Test
    fun geckoFactorPathDisablesAutomaticAdjustmentFirst() {
        val src = tabControllerSource()
        // Inside applyFontSizeFactor the automatic adjustment
        // is switched off before the factor is set — the
        // engine throws if the order is reversed while the
        // adjustment is enabled.
        val body = src.substringAfter("fun applyFontSizeFactor(factor: Float)")
            .substringBefore("fun clearSiteData()")
        val off = body.indexOf("setAutomaticFontSizeAdjustment(false)")
        val set = body.indexOf("setFontSizeFactor(factor)")
        assertTrue(off >= 0 && set > off)
        // Runtime creation reads the saved text size from the
        // store key and applies it through the same function.
        assertTrue(src.contains("getInt(\"text_zoom\", 100)"))
        assertTrue(src.contains("if (zoom != 100) applyFontSizeFactor(zoom / 100f)"))
    }
}
