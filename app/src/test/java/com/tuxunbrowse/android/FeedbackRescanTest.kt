package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Haptics and feedback rescan, round two (v0.285.0).
 *
 * Round one (v0.273.0) established the feedback ledger: no
 * haptics or self-made sounds anywhere, every network-shaped
 * async action behind a busy guard, and toasts split by form —
 * synchronous confirmations short, asynchronous / off-screen
 * results long with a reason on failure. This round re-ran the
 * ledger after eleven more versions and found one hole in the
 * busy-guard row: the bookmark import. Its merge decision is
 * computed against a URL snapshot taken when parsing starts,
 * and a large file parses on a background dispatcher (the
 * pathological shape is bounded but can run for minutes since
 * v0.284.0), so a second file picked in that window would be
 * decided against the same stale snapshot — its rows added a
 * second time, its reported skipped count wrong. The import
 * now runs one at a time; a pick during an import gets the
 * same busy-note form as the download rows ("still busy, wait
 * for it to finish", short toast) instead of starting.
 */
class FeedbackRescanTest {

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

    private fun segment(
        src: String, startMarker: String, endMarker: String
    ): String {
        val start = src.indexOf(startMarker)
        assertTrue("start marker missing: $startMarker", start >= 0)
        val end = src.indexOf(endMarker, start)
        assertTrue("end marker missing: $endMarker", end > start)
        return src.substring(start, end)
    }

    @Test
    fun bookmarkImportRunsOneAtATimeWithABusyNote() {
        val body = segment(
            browserAppSource(),
            "val importBookmarksLauncher",
            "// ---- Full backup / restore"
        )
        // The busy flag is declared exactly once, next to the
        // launcher it guards.
        assertEquals(
            1,
            browserAppSource().split(
                "var importingBookmarks by remember"
            ).size - 1
        )
        // A cancelled pick (null uri) still leaves silently,
        // before the busy check.
        val nullReturn = body.indexOf(
            "if (uri == null) return@rememberLauncherForActivityResult"
        )
        val busyCheck = body.indexOf("if (importingBookmarks) {")
        assertTrue("null-uri return must come first", nullReturn >= 0)
        assertTrue("busy check missing", busyCheck > nullReturn)
        // The busy refusal speaks in the busy-note form and
        // refuses BEFORE the flag is set for a new run.
        assertTrue(
            "busy note wording drifted",
            body.contains("上一个文件还在导入中，等它完成后再导入")
        )
        val setFlag = body.indexOf("importingBookmarks = true")
        assertTrue("flag set missing", setFlag > busyCheck)
        assertTrue(
            "the parse must start only after the flag is set",
            body.indexOf("appScope.launch", setFlag) > setFlag
        )
        // Every completion path (success, failure, throw) frees
        // the flag through the same finally.
        assertTrue(
            "flag must be freed in a finally",
            body.contains(
                "} finally {\n                importingBookmarks = false"
            )
        )
    }

    @Test
    fun busyGuardCommentNamesTheAppendPointSecondLayer() {
        val body = segment(
            browserAppSource(),
            "// One import at a time",
            "var importingBookmarks"
        )
        // The guard's rationale comment must stay two-layer
        // honest: the busy refusal up front, and the append-point
        // recheck behind it. The pre-v0.287.0 wording claimed an
        // unguarded second import's rows would simply be added a
        // second time — the recheck no longer allows that, so the
        // stale sole rationale must not come back.
        assertTrue(body.contains("append point"))
        assertTrue(body.contains("v0.287.0"))
        assertTrue(!body.contains("would be added a second"))
    }

    @Test
    fun bookmarkImportResultFeedbackKeepsItsShape() {
        val body = segment(
            browserAppSource(),
            "val importBookmarksLauncher",
            "// ---- Full backup / restore"
        )
        // The conclusion of a finished import is still reported
        // with counts, and a failed file still says nothing was
        // imported and what to do next.
        assertTrue(
            body.contains("导入了 \$added 条书签，跳过 \$skipped 条")
        )
        assertTrue(
            body.contains("文件有问题，没导入任何书签，请换一个文件重试")
        )
    }
}
