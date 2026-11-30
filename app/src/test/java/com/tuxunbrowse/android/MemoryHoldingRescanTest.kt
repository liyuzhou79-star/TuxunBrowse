package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Memory and reclamation rescan, round two (v0.283.0).
 *
 * Round one (v0.276.0) established the holding ledger: the only
 * bitmap field in the app is BrowserTab.thumbnail, capped by
 * ThumbnailCache at 12, and incognito tabs never capture one.
 * This round re-ran the ledger after six more versions and found
 * one leak in the "no real thumbnail" rule: fingerprint tabs.
 * Their tab sheet renders its "no preview" placeholder
 * unconditionally and never reads the bitmap, but the capture
 * choke point only refused incognito tabs — so every finished
 * fingerprint page parked a real ~0.9 MB preview in memory and
 * spent a slot of the shared 12-thumbnail cache evicting
 * previews that ARE shown. The choke point now refuses
 * fingerprint tabs too, with the same provider test createWebView
 * uses to bind fingerprint storage.
 */
class MemoryHoldingRescanTest {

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
    fun thumbnailChokePointRefusesIncognitoAndFingerprint() {
        val body = segment(
            tabControllerSource(),
            "private fun doCaptureThumbnail(view: WebView) {",
            "fun captureVisibleBitmap()"
        )
        assertTrue(
            "incognito tabs must keep being refused",
            body.contains("if (incognito) return")
        )
        assertTrue(
            "fingerprint tabs must be refused at the same choke point",
            body.contains(
                "if (fingerprintProfileProvider() != null) return"
            )
        )
        // Both refusals sit before any bitmap is created.
        val create = body.indexOf("Bitmap.createBitmap")
        assertTrue(create > body.indexOf("if (incognito) return"))
        assertTrue(
            create > body.indexOf(
                "if (fingerprintProfileProvider() != null) return"
            )
        )
    }

    @Test
    fun thumbnailCacheCapStaysTwelve() {
        assertTrue(
            tabControllerSource().contains(
                "const val MAX_THUMBNAILS = 12"
            )
        )
    }

    @Test
    fun onlyTheNormalTabSheetReadsThumbnails() {
        // The fingerprint sheet renders its placeholder without
        // ever reading a tab bitmap; the normal sheet's one read
        // is the only display consumer in the shell.
        val app = browserAppSource()
        assertEquals(
            1, app.split("tab.thumbnail").size - 1
        )
        assertTrue(app.contains("指纹标签不显示预览"))
    }

    @Test
    fun trimMemoryBridgeIsClearedOnDispose() {
        val app = browserAppSource()
        assertTrue(
            app.contains(
                "com.tuxunbrowse.android.MainActivity" +
                    ".trimMemoryListener = null"
            )
        )
        assertTrue(app.contains("fun enforceTrimMemoryPressure"))
    }
}
