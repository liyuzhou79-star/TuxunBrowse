package com.tuxunbrowse.android

import com.tuxunbrowse.android.data.BackupSettings
import com.tuxunbrowse.android.data.backupToJson
import com.tuxunbrowse.android.data.parseBackup
import com.tuxunbrowse.android.engine.MAX_SITE_PERMISSION_ORIGINS
import com.tuxunbrowse.android.engine.SitePermissionBundle
import com.tuxunbrowse.android.engine.SitePermissionKind
import com.tuxunbrowse.android.engine.capSitePermissionOrigins
import com.tuxunbrowse.android.engine.parseSitePermissions
import com.tuxunbrowse.android.engine.sitePermissionBundle
import com.tuxunbrowse.android.engine.sitePermissionOriginOf
import com.tuxunbrowse.android.engine.sitePermissionsToJson
import com.tuxunbrowse.android.engine.undecidedSitePermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Per-site permission layer (v0.227.0): the pure decision core
 * in engine/SitePermissions.kt, the backup round trip for the
 * remembered decisions, and the source pins for the wiring that
 * cannot run on the JVM (manifest declarations, the WebView
 * geolocation switch + prompt callback, the Gecko async bridge,
 * and the two shells' keyboard/focus hand-back).
 */
class SitePermissionsTest {

    private fun locate(rel: String): File {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val direct = File(dir, rel)
            if (direct.isFile) return direct
            val inApp = File(dir, "app/$rel")
            if (inApp.isFile) return inApp
            dir = dir.parentFile
        }
        error("$rel not found from ${System.getProperty("user.dir")}")
    }

    private fun source(rel: String): String = locate(rel).readText()

    // ---- Origin normalisation ----

    @Test
    fun originKeepsSchemeHostAndNonDefaultPortOnly() {
        assertEquals(
            "https://example.com",
            sitePermissionOriginOf("https://example.com/some/path?q=1")
        )
        assertEquals(
            "https://example.com",
            sitePermissionOriginOf("https://EXAMPLE.com:443/x")
        )
        assertEquals(
            "http://example.com",
            sitePermissionOriginOf("http://example.com:80/x")
        )
        assertEquals(
            "http://example.com:8080",
            sitePermissionOriginOf("http://example.com:8080/x")
        )
        // Credentials in the URL are not part of an origin.
        assertEquals(
            "https://example.com",
            sitePermissionOriginOf("https://user:pass@example.com/")
        )
    }

    @Test
    fun originlessInputsHaveNoOrigin() {
        assertNull(sitePermissionOriginOf(null))
        assertNull(sitePermissionOriginOf(""))
        assertNull(sitePermissionOriginOf("about:blank"))
        assertNull(sitePermissionOriginOf("example.com"))
        assertNull(sitePermissionOriginOf("data:text/html,hi"))
        assertNull(sitePermissionOriginOf("file:///sdcard/x.html"))
    }

    // ---- Bundle decision ----

    private fun rememberedOf(
        vararg pairs: Pair<SitePermissionKind, Boolean>
    ): (SitePermissionKind) -> Boolean? {
        val map = pairs.toMap()
        return { kind -> map[kind] }
    }

    @Test
    fun bundleProceedsWhenEverythingIsAllowedOrNothingAsked() {
        assertEquals(
            SitePermissionBundle.PROCEED,
            sitePermissionBundle(
                rememberedOf(
                    SitePermissionKind.CAMERA to true,
                    SitePermissionKind.MICROPHONE to true
                ),
                listOf(
                    SitePermissionKind.CAMERA,
                    SitePermissionKind.MICROPHONE
                )
            )
        )
        assertEquals(
            SitePermissionBundle.PROCEED,
            sitePermissionBundle(rememberedOf(), emptyList())
        )
    }

    @Test
    fun bundleDeniesWhenAnyKindIsRememberedRefused() {
        assertEquals(
            SitePermissionBundle.DENY,
            sitePermissionBundle(
                rememberedOf(SitePermissionKind.CAMERA to false),
                listOf(
                    SitePermissionKind.CAMERA,
                    SitePermissionKind.MICROPHONE
                )
            )
        )
    }

    @Test
    fun bundlePromptsForTheUndecidedKindsOnly() {
        val remembered = rememberedOf(SitePermissionKind.CAMERA to true)
        val kinds = listOf(
            SitePermissionKind.CAMERA, SitePermissionKind.MICROPHONE
        )
        assertEquals(
            SitePermissionBundle.PROMPT,
            sitePermissionBundle(remembered, kinds)
        )
        assertEquals(
            listOf(SitePermissionKind.MICROPHONE),
            undecidedSitePermissions(remembered, kinds)
        )
    }

    // ---- Stored form ----

    @Test
    fun storedFormRoundTrips() {
        val map = mapOf(
            "https://example.com" to mapOf(
                SitePermissionKind.CAMERA to true,
                SitePermissionKind.GEOLOCATION to false
            ),
            "http://localhost:8080" to mapOf(
                SitePermissionKind.NOTIFICATIONS to true
            )
        )
        assertEquals(map, parseSitePermissions(sitePermissionsToJson(map)))
    }

    @Test
    fun parserDropsAnythingThatIsNotARealDecision() {
        // Numbers / strings are not decisions.
        assertTrue(
            parseSitePermissions(
                """{"https://a.com":{"camera":1}}"""
            ).isEmpty()
        )
        assertTrue(
            parseSitePermissions(
                """{"https://a.com":{"camera":"true"}}"""
            ).isEmpty()
        )
        // Unknown kind ids are dropped, known ones beside them stay.
        assertEquals(
            mapOf(
                "https://a.com" to
                    mapOf(SitePermissionKind.CAMERA to true)
            ),
            parseSitePermissions(
                """{"https://a.com":{"camera":true,"laser":true}}"""
            )
        )
        // Non-canonical origins are dropped whole: uppercase,
        // scheme-less, or carrying a path.
        assertTrue(
            parseSitePermissions(
                """{"HTTPS://A.COM":{"camera":true}}"""
            ).isEmpty()
        )
        assertTrue(
            parseSitePermissions(
                """{"a.com":{"camera":true}}"""
            ).isEmpty()
        )
        assertTrue(
            parseSitePermissions(
                """{"https://a.com/path":{"camera":true}}"""
            ).isEmpty()
        )
        // Not JSON at all.
        assertTrue(parseSitePermissions("nope").isEmpty())
        assertTrue(parseSitePermissions(null).isEmpty())
    }

    // ---- Write-side origin cap (v0.236.0 data audit) ----

    private fun originsUpTo(count: Int):
        Map<String, Map<SitePermissionKind, Boolean>> =
        (0 until count).associate { i ->
            "https://site%04d.example.com".format(i) to
                mapOf(SitePermissionKind.CAMERA to true)
        }

    @Test
    fun writeCapLeavesAtOrUnderCapMapsUntouched() {
        val small = originsUpTo(3)
        assertEquals(small, capSitePermissionOrigins(small))
        val atCap = originsUpTo(MAX_SITE_PERMISSION_ORIGINS)
        assertEquals(atCap, capSitePermissionOrigins(atCap))
    }

    @Test
    fun writeCapKeepsExactlyTheSetAReadWouldReturn() {
        val over = originsUpTo(MAX_SITE_PERMISSION_ORIGINS + 25)
        val capped = capSitePermissionOrigins(over)
        assertEquals(MAX_SITE_PERMISSION_ORIGINS, capped.size)
        // The key symmetry: what the capped write stores is
        // exactly what the (always-capped) parser returns for
        // the uncapped form — the origins dropped at write are
        // the ones that were already ineffective on read.
        assertEquals(
            parseSitePermissions(sitePermissionsToJson(over)),
            capped
        )
        // And the capped form round-trips whole: nothing a
        // write keeps is lost on the next read.
        assertEquals(
            capped,
            parseSitePermissions(sitePermissionsToJson(capped))
        )
    }

    @Test
    fun storeWriteFunnelAppliesTheCap() {
        val store = source(
            "src/main/java/com/tuxunbrowse/android/data/Store.kt"
        )
        val funnel = store.substringAfter("private fun saveSitePermissions")
            .substringBefore("fun loadBookmarks")
        assertTrue(funnel.contains("capSitePermissionOrigins(map)"))
    }

    // ---- Backup round trip ----

    @Test
    fun decisionsRideTheFullBackup() {
        val map = mapOf(
            "https://example.com" to mapOf(
                SitePermissionKind.CAMERA to true,
                SitePermissionKind.MICROPHONE to false
            )
        )
        val json = backupToJson(
            emptyList(), emptyList(), BackupSettings(),
            sitePermissions = map
        )
        val data = parseBackup(json)
        assertEquals(map, data?.sitePermissions)
    }

    // ---- Source pins ----

    @Test
    fun manifestDeclaresLocation() {
        val manifest = source("src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertTrue(manifest.contains("android.permission.ACCESS_COARSE_LOCATION"))
        // POST_NOTIFICATIONS stood here until v0.249.0: the
        // declaration existed for a Gecko notification grant
        // flow that could never display a notification (no
        // WebNotificationDelegate is registered), so the
        // permission and the flow were removed together —
        // NotificationHonestyTest pins the new shape.
    }

    @Test
    fun webViewGeolocationIsEnabledAndPrompted() {
        val tab = source(
            "src/main/java/com/tuxunbrowse/android/engine/TabController.kt"
        )
        assertTrue(tab.contains("setGeolocationEnabled(true)"))
        assertTrue(!tab.contains("setGeolocationEnabled(false)"))
        assertTrue(tab.contains("onGeolocationPermissionsShowPrompt"))
        // The Gecko content permission answers asynchronously
        // through the respond callback, never synchronously.
        assertTrue(tab.contains("onGeckoContentPermission(perm) { value ->"))
    }

    @Test
    fun bothShellsHandTheKeyboardBackOnSubmitAndOnPageTouch() {
        val app = source(
            "src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
        )
        // Explicit IME hides: both submits, both page-touch
        // effects and the fingerprint shell's back layer.
        assertTrue(
            app.split("keyboardController?.hide()").size - 1 >= 5
        )
        // The fingerprint shell has its own address-focus back
        // layer (the normal shell's is the !chromeHidden one).
        assertTrue(app.contains("BackHandler(enabled = addressFocused) {"))
        // The page-touch counter is wired from the tab layer.
        assertTrue(app.contains("onPageTouch = { pageTouchTick++ }"))
    }

    @Test
    fun settingsPageCanRevokeDecisions() {
        val app = source(
            "src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
        )
        assertTrue(app.contains("\"siteperms\""))
        assertTrue(app.contains("store.removeSitePermission("))
        assertTrue(app.contains("store.loadSitePermissions()"))
    }
}
