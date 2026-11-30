package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Code-health pins from the v0.211.0 sweep.
 *
 * Three properties the sweep established by reading, pinned
 * so they stay true:
 *
 * 1. No TODO/FIXME/XXX markers in the main sources — an open
 *    item lives in the checkpoint, not in a comment that
 *    nobody re-reads.
 * 2. The helpers of features deleted in v0.91.0 (the source
 *    viewer, web archives, save-all-tabs-as-bookmarks) stay
 *    deleted: their last orphaned symbols were removed in
 *    this sweep after a whole-repo caller scan found zero
 *    references in main or test code.
 * 3. The console privacy property: the app never overrides
 *    onConsoleMessage and never enables WebView remote
 *    debugging, so page console output (which can carry the
 *    page URL and arbitrary page content) has no path into
 *    the system log through this app; and the one Log call
 *    in the main sources is the startup cache-size line,
 *    which carries a byte count and nothing else.
 * 4. The orphans removed by the second sweep (v0.240.0)
 *    stay removed: each was verified to have zero references
 *    anywhere in main or test sources before it was cut
 *    (a Store convenience accessor and a chosen-flag nobody
 *    read, a legacy-name alias, an uncalled translate-bridge
 *    entry point, an unread selection flag and privacy
 *    property, and two toolbar-spec constants that restated
 *    in numbers what their KDoc already says in prose and
 *    what InsetsOwnershipTest enforces by counting).
 * 5. The per-entry JSON shape of a saved fingerprint
 *    combination has exactly one writer (the fourth sweep,
 *    v0.278.0): the stored list and the export file used
 *    to hand-write the same six puts in three places;
 *    all of them now go through CustomFingerprint.toJson().
 */
class CodeHealthTest {

    private fun mainSourceFiles(): List<File> {
        val rel = "src/main/java/com/tuxunbrowse/android"
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val direct = File(dir, rel)
            if (direct.isDirectory) {
                return direct.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .toList()
            }
            val inApp = File(dir, "app/$rel")
            if (inApp.isDirectory) {
                return inApp.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .toList()
            }
            dir = dir.parentFile
        }
        error("main source tree not found from ${System.getProperty("user.dir")}")
    }

    private fun allMainSource(): String =
        mainSourceFiles().joinToString("\n") { it.readText() }

    @Test
    fun noTodoFixmeXxxMarkersInMainSources() {
        val offenders = mainSourceFiles().filter { f ->
            val text = f.readText()
            text.contains("TODO") || text.contains("FIXME") ||
                text.contains("XXX")
        }
        assertTrue(
            "markers found in: ${offenders.map { it.name }}",
            offenders.isEmpty()
        )
    }

    @Test
    fun deletedFeatureHelpersStayDeleted() {
        val src = allMainSource()
        for (symbol in listOf(
            "SOURCE_DISPLAY_LIMIT",
            "truncateSourceForDisplay",
            "isSourceTruncated",
            "WEB_ARCHIVE_MIME_TYPE",
            "TabBookmarkCandidate"
        )) {
            assertTrue(
                "$symbol reappeared in main sources",
                !src.contains(symbol)
            )
        }
    }

    @Test
    fun secondSweepOrphansStayRemoved() {
        val src = allMainSource()
        // Anchored where a bare name would false-fire on a
        // live sibling: downloadOrigin( must not match the
        // live downloadOrigins() or recordDownloadOrigin.
        for (symbol in listOf(
            "incognitoEngineChosen",
            "fun downloadOrigin(id",
            "PROFILE_NAME",
            "fetchEngineSupported",
            "needsHeaders",
            "val isEditable: Boolean",
            "STATUS_BAR_INSET_OWNERS",
            "NAV_BAR_INSET_OWNERS_PER_SHELL"
        )) {
            assertTrue(
                "$symbol reappeared in main sources",
                !src.contains(symbol)
            )
        }
    }

    @Test
    fun pageConsoleHasNoPathToTheSystemLog() {
        val src = allMainSource()
        assertTrue(
            "an onConsoleMessage override appeared",
            !src.contains("onConsoleMessage")
        )
        assertTrue(
            "WebView remote debugging got enabled",
            !src.contains("setWebContentsDebuggingEnabled")
        )
    }

    @Test
    fun customFingerprintJsonShapeHasOneWriter() {
        val src = allMainSource()
        assertEquals(
            1, src.split(".put(\"r\", regionId)").size - 1
        )
        assertEquals(
            1, src.split(".put(\"s\", seed)").size - 1
        )
        assertTrue(
            src.contains("fun toJson(): org.json.JSONObject")
        )
        // Both former hand-written copies now delegate.
        assertEquals(
            3, src.split("arr.put(item.toJson())").size - 1
        )
    }

    @Test
    fun backupPlainHostGuardHasOneWriter() {
        val src = allMainSource()
        // The plain-host guard for backup site lists (non-blank,
        // length cap, no scheme/path/colon/whitespace) was
        // hand-written twice inside parseBackup, once per list;
        // both lists now go through the one local guard.
        assertEquals(
            1, src.split("fun plainHostList(").size - 1
        )
        assertEquals(
            1, src.split("it.length <= 253").size - 1
        )
        assertEquals(
            1,
            src.split(
                "plainHostList(obj.optJSONArray(\"compatSites\"))"
            ).size - 1
        )
        assertEquals(
            1,
            src.split(
                "plainHostList(obj.optJSONArray(\"desktopSites\"))"
            ).size - 1
        )
    }

    @Test
    fun customFingerprintToJsonWritesTheSixKeys() {
        val entry = com.tuxunbrowse.android.engine
            .CustomFingerprint(
                regionId = "jp", deviceId = "pixel8",
                timezoneId = "Asia/Tokyo", language = "ja-JP",
                label = "work", seed = 7
            )
        val obj = entry.toJson()
        assertEquals(6, obj.length())
        assertEquals("jp", obj.getString("r"))
        assertEquals("pixel8", obj.getString("d"))
        assertEquals("Asia/Tokyo", obj.getString("t"))
        assertEquals("ja-JP", obj.getString("l"))
        assertEquals("work", obj.getString("label"))
        assertEquals(7, obj.getInt("s"))
    }

    @Test
    fun theOnlyLogCallIsTheCacheSizeLine() {
        val src = allMainSource()
        var count = 0
        var from = 0
        while (true) {
            val at = src.indexOf("android.util.Log.", from)
            if (at < 0) break
            count++
            from = at + 1
        }
        assertEquals(1, count)
        assertTrue(src.contains("Auto-cleared WebView cache at startup"))
    }
}
