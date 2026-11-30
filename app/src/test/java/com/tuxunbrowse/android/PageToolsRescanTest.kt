package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.READER_MIN_NON_LINK_TEXT
import com.tuxunbrowse.android.engine.READER_TIGHTEST_FRACTION
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Page-tools rescan pins (v0.241.0).
 *
 * 1. The long-press 「保存图片」 action was the one download
 *    entry that did not go through the shared dispatch: it
 *    called startSystemDownload directly, sourced its UA and
 *    Referer from the NORMAL group's active tab, and passed no
 *    cookie header. In normal mode the active tab happens to be
 *    the source tab, so the mis-sourcing stayed invisible; in
 *    fingerprint mode the menu is reachable from a fingerprint
 *    tab (its open-in-new-tab item has routed by source group
 *    since v0.172.0), and there it sent the normal tab's URL as
 *    the Referer, fell back to the DEFAULT cookie jar — the
 *    cross-persona borrow FpStorage.downloadCookie's three-way
 *    answer exists to prevent — recorded no download origin for
 *    a later retry, and ignored the download-mode setting whose
 *    own copy says it governs web-page downloads. The action now
 *    resolves its source tab from the menu's tabId across both
 *    groups and rides downloadWithMode exactly like the
 *    download listener's path.
 *
 * 2. ReaderScoring.kt declares itself the single source of
 *    truth whose constants the injected script in
 *    TabController.kt (buildReaderJs) mirrors by hand. The
 *    mirror had no pin: a drift in either copy would silently
 *    change which pages qualify as articles. The script's
 *    threshold, bar fraction and tag weights are now pinned
 *    against the Kotlin constants at the source level.
 */
class PageToolsRescanTest {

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

    @Test
    fun saveImageRoutesThroughSharedDispatchWithSourceTab() {
        val src = browserAppSource()
        val start = src.indexOf("Text(\"保存图片\")")
        assertTrue("save-image item exists", start >= 0)
        val end = src.indexOf("Text(\"复制图片地址\")", start)
        assertTrue("copy-image-address item follows", end > start)
        val block = src.substring(start, end)
        assertTrue(
            "save image goes through the shared download dispatch",
            block.contains("downloadWithMode(")
        )
        assertTrue(
            "source tab is resolved from the menu's own tabId",
            block.contains("ctxMenu.tabId")
        )
        assertTrue(
            "fingerprint source passes its own jar's cookie",
            block.contains("FpStorage") &&
                block.contains(".downloadCookie(")
        )
        assertTrue(
            "fingerprint source records its download origin",
            block.contains("recordDownloadOriginIfFingerprint(")
        )
        assertFalse(
            "the normal group's active tab is no longer the UA/" +
                "referer source",
            block.contains("pageUserAgent(activeTab())")
        )
    }

    @Test
    fun readerScriptMirrorsKotlinScoringConstants() {
        val src = tabControllerSource()
        val start = src.indexOf("private fun buildReaderJs")
        assertTrue("reader script builder exists", start >= 0)
        val end = src.indexOf("private fun buildReaderStyleJs", start)
        assertTrue("style-only follow-up follows", end > start)
        val script = src.substring(start, end)
        assertTrue(
            "minimum non-link text mirrors READER_MIN_NON_LINK_TEXT",
            script.contains("best.nonLink < $READER_MIN_NON_LINK_TEXT")
        )
        assertTrue(
            "tightest-block bar mirrors READER_TIGHTEST_FRACTION",
            script.contains("best.score * $READER_TIGHTEST_FRACTION")
        )
        assertTrue(
            "article weight mirrors readerTagWeight",
            script.contains("? 1.5")
        )
        assertTrue(
            "main weight mirrors readerTagWeight",
            script.contains("? 1.4")
        )
        assertTrue(
            "section weight mirrors readerTagWeight",
            script.contains("? 1.1")
        )
    }
}
