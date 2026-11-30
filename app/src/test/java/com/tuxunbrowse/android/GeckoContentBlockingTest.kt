package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.ContentBlocking
import java.io.File

/**
 * Gecko content-blocking posture (v0.228.0), pinned the same way
 * as the other Gecko features: the category/level constants are
 * asserted against the pinned GeckoView 132 AAR classes
 * themselves (they are on the unit-test classpath), and the
 * runtime wiring in [GeckoHolder.applyPrivacySettings] is pinned
 * at the source level.
 *
 * The AAR method table (javap, this version's verification
 * round): ContentBlocking.Settings carries setAntiTracking,
 * setEnhancedTrackingProtectionLevel, setStrictSocialTracking-
 * Protection and the query-parameter-stripping switches — all
 * real, none of them behind a missing runtime. What the engine
 * does NOT offer (also verified, see the checkpoint research
 * chapter): any way to hand it a custom block list, so the
 * Gecko side's coverage stays whatever the Disconnect-derived
 * category sets cover; the app list only ever applies to
 * WebView tabs.
 */
class GeckoContentBlockingTest {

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

    @Test
    fun antiTrackingConstantsMatchThePinnedAar() {
        assertEquals(2, ContentBlocking.AntiTracking.AD)
        assertEquals(4, ContentBlocking.AntiTracking.ANALYTIC)
        assertEquals(8, ContentBlocking.AntiTracking.SOCIAL)
        assertEquals(16, ContentBlocking.AntiTracking.CONTENT)
        assertEquals(64, ContentBlocking.AntiTracking.CRYPTOMINING)
        assertEquals(128, ContentBlocking.AntiTracking.FINGERPRINTING)
        assertEquals(256, ContentBlocking.AntiTracking.STP)
        assertEquals(512, ContentBlocking.AntiTracking.EMAIL)
        // DEFAULT covers ads + analytics + social already; STRICT
        // adds content, cryptomining, fingerprinting and email —
        // and deliberately still excludes the STP bit, which is
        // why the separate strict-social switch exists below.
        assertEquals(46, ContentBlocking.AntiTracking.DEFAULT)
        assertEquals(766, ContentBlocking.AntiTracking.STRICT)
        assertEquals(
            0, ContentBlocking.AntiTracking.STRICT and
                ContentBlocking.AntiTracking.STP
        )
        assertEquals(1, ContentBlocking.EtpLevel.DEFAULT)
        assertEquals(2, ContentBlocking.EtpLevel.STRICT)
    }

    @Test
    fun privacySettingsWireEveryVerifiedContentBlockingSwitch() {
        val src = tabControllerSource()
        assertTrue(src.contains("contentBlocking.setAntiTracking("))
        assertTrue(src.contains("ContentBlocking.AntiTracking.STRICT"))
        assertTrue(src.contains("ContentBlocking.AntiTracking.DEFAULT"))
        assertTrue(
            src.contains("setEnhancedTrackingProtectionLevel(")
        )
        assertTrue(src.contains("ContentBlocking.EtpLevel.STRICT"))
        assertTrue(src.contains("ContentBlocking.EtpLevel.DEFAULT"))
        assertTrue(
            src.contains("setStrictSocialTrackingProtection(strict)")
        )
        assertTrue(src.contains("setQueryParameterStrippingEnabled(true)"))
        assertTrue(
            src.contains("setQueryParameterStrippingPrivateBrowsingEnabled(true)")
        )
        assertTrue(src.contains("setFingerprintingProtection(strict)"))
        assertTrue(src.contains("setGlobalPrivacyControl(gpc)"))
    }
}
