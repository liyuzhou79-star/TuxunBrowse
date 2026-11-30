package com.tuxunbrowse.android

import com.tuxunbrowse.android.data.Engine
import com.tuxunbrowse.android.data.legacyOwnerSettlement
import com.tuxunbrowse.android.data.parseSavedTabsJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Upgrade-migration contracts (v0.242.0 generational audit).
 *
 * The audit re-walked every format that changed generation
 * across 240+ versions — Store keys, the blocklist assets,
 * the fingerprint profile schema, the saved-tab archive —
 * against the current readers, with old-format samples. One
 * defect was real: the pre-v0.198 single jar's owner
 * settlement rode on the first fingerprintStorageName()
 * call, which happens when a fingerprint tab's WebView is
 * created — but the fingerprint home is a native page that
 * creates no WebView, and every profile switch is reachable
 * from that home page first, so a direct-jump upgrader who
 * switched combinations before opening any page had the
 * legacy jar attributed to the switched combination. The
 * settlement now runs eagerly at mode entry (both entry
 * points), from the selection persisted at that moment,
 * through the one pure decision pinned here; the
 * storage-name path keeps it as a backstop.
 *
 * Everything else the audit sampled was already tolerant
 * and stays pinned by the older suites (pre-v0.224 profile
 * exports without "s" in FingerprintIdentityTest, corrupt
 * archives in CorruptDataParseTest, pre-removal backups in
 * BackupAuditTest); the two saved-tab samples here cover
 * the generational shapes those suites did not: entries
 * written before the desktop-mode flag existed, and an
 * engine id no current build knows.
 */
class UpgradeMigrationTest {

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

    private fun storeSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/data/Store.kt"
    )

    /** The body of [signature] up to the next member's KDoc. */
    private fun functionBody(source: String, signature: String): String {
        val start = source.indexOf(signature)
        assertTrue("missing $signature", start >= 0)
        val rest = source.substring(start)
        val end = rest.indexOf("\n    /**", 1)
        return if (end > 0) rest.substring(0, end) else rest
    }

    @Test
    fun legacyOwnerSettlementCoversEveryBranch() {
        // Unsettled + the jar exists: attribute it to the
        // combination the caller vouches for.
        assertEquals(
            "JP|Pixel 8",
            legacyOwnerSettlement(null, true, "JP|Pixel 8")
        )
        // Unsettled + no jar: record "none" so the question
        // is never asked again.
        assertEquals(
            "",
            legacyOwnerSettlement(null, false, "JP|Pixel 8")
        )
        // Already settled (either way): never run again,
        // whatever the disk says now.
        assertNull(
            legacyOwnerSettlement("JP|Pixel 8", true, "US|SM-S921U")
        )
        assertNull(
            legacyOwnerSettlement("", false, "US|SM-S921U")
        )
    }

    @Test
    fun modeEntrySettlesTheLegacyOwnerBeforeAnySwitch() {
        val src = browserAppSource()
        for (signature in listOf(
            "fun enterFingerprintMode()",
            "fun enterFingerprintModeWithNewTab()"
        )) {
            val body = functionBody(src, signature)
            val settle = body.indexOf(
                "store.settleFingerprintStorageOwner()"
            )
            assertTrue(
                "$signature must settle the legacy owner",
                settle >= 0
            )
            // The settlement reads the persisted selection, so
            // it must run before the mode flips on (every
            // switch path lives behind that flag).
            val flip = body.indexOf("fingerprintMode = true")
            assertTrue(
                "$signature must settle before entering the mode",
                flip < 0 || settle < flip
            )
        }
    }

    @Test
    fun storageNameBackstopRoutesThroughTheOneSettlement() {
        val src = storeSource()
        val nameBody = functionBody(
            src, "fun fingerprintStorageName(): String"
        )
        assertTrue(
            "fingerprintStorageName must settle via the shared path",
            nameBody.contains("settleFingerprintStorageOwner()")
        )
        assertFalse(
            "the settlement decision must live in exactly one place",
            nameBody.contains("legacyProfileExists")
        )
        val settleBody = functionBody(
            src, "fun settleFingerprintStorageOwner()"
        )
        assertTrue(
            "the settlement must go through the pure decision",
            settleBody.contains("legacyOwnerSettlement(")
        )
    }

    @Test
    fun savedTabsArchiveFromBeforeDesktopModeReadsWithDefaults() {
        // The archive shape before the "d" (desktop mode) flag
        // and written by a build that stored no "active" key:
        // both read as their defaults, the tab itself intact.
        val raw = "{\"tabs\":[" +
            "{\"e\":\"webview\",\"u\":\"https://a.example\"}," +
            "{\"e\":\"gecko\",\"u\":\"https://b.example\"}" +
            "]}"
        val (tabs, active) = parseSavedTabsJson(raw)
        assertEquals(2, tabs.size)
        assertEquals(Engine.WEBVIEW, tabs[0].engine)
        assertFalse(tabs[0].desktopMode)
        assertFalse(tabs[1].desktopMode)
        assertEquals(0, active)
    }

    @Test
    fun savedTabsArchiveWithUnknownEngineFallsBackToGecko() {
        // An engine id from a build this one does not know
        // (renamed or retired engine) degrades to the default
        // engine instead of dropping the tab or crashing.
        val raw = "{\"tabs\":[" +
            "{\"e\":\"futureengine\",\"u\":\"https://a.example\",\"d\":true}" +
            "],\"active\":0}"
        val (tabs, _) = parseSavedTabsJson(raw)
        assertEquals(1, tabs.size)
        assertEquals(Engine.GECKO, tabs[0].engine)
        assertTrue(tabs[0].desktopMode)
    }

    @Test
    fun savedTabsArchiveIgnoresFieldsFromOtherGenerations() {
        // Extra fields a different generation wrote into an
        // entry are ignored; the known fields read as usual.
        val raw = "{\"tabs\":[" +
            "{\"e\":\"gecko\",\"u\":\"https://a.example\",\"d\":false," +
            "\"title\":\"甲站\",\"scroll\":42}" +
            "],\"active\":0,\"future\":true}"
        val (tabs, active) = parseSavedTabsJson(raw)
        assertEquals(1, tabs.size)
        assertEquals("https://a.example", tabs[0].url)
        assertEquals(0, active)
    }
}
