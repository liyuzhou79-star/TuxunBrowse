package com.tuxunbrowse.android

import android.app.DownloadManager
import com.tuxunbrowse.android.ui.downloadDeleteDialogText
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Download feedback honesty (v0.237.0 download audit). Three
 * places claimed something the code path did not guarantee:
 *
 * 1. Tapping a direct file link toasted "已开始下载"
 *    unconditionally after dispatch — but startSystemDownload
 *    already reports its own outcome, so a failed enqueue was
 *    followed by a false start claim and a successful one by a
 *    duplicate. The toast now belongs to the one silent branch
 *    (a successful TuxunDown share, where the system fallback
 *    never ran).
 * 2. The single-record delete confirmation claimed an
 *    already-downloaded file for every status, though the delete
 *    button renders for all of them: deleting an in-progress
 *    record cancels the download, and a failed record may have
 *    no file at all. The wording is now chosen by status, like
 *    the bulk-clear dialogs already did.
 * 3. The Gecko save path treated every zero-byte copy as a
 *    failure, including a response that declared
 *    Content-Length: 0 — a complete empty file, which the
 *    system downloader saves fine. Both landing branches now
 *    accept exactly the declared-zero case and nothing more.
 */
class DownloadFeedbackHonestyTest {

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
    fun deleteDialogTextMatchesRecordStatus() {
        val done = downloadDeleteDialogText(
            "a.apk", DownloadManager.STATUS_SUCCESSFUL
        )
        assertTrue(done.contains("已经下载好的文件"))
        val failed = downloadDeleteDialogText(
            "a.apk", DownloadManager.STATUS_FAILED
        )
        assertFalse(failed.contains("已经下载好的文件"))
        assertTrue(failed.contains("没下完的文件"))
        for (status in listOf(
            DownloadManager.STATUS_PENDING,
            DownloadManager.STATUS_RUNNING,
            DownloadManager.STATUS_PAUSED
        )) {
            val text = downloadDeleteDialogText("a.apk", status)
            assertTrue(
                "status $status must say the download is cancelled",
                text.contains("会取消这个下载")
            )
            assertFalse(text.contains("已经下载好的文件"))
        }
    }

    @Test
    fun deleteDialogUsesTheStatusWording() {
        val src = browserAppSource()
        val dialog = src.indexOf("val toDeleteEntry = pendingDeleteEntry")
        assertTrue("delete dialog missing", dialog >= 0)
        val region = src.substring(dialog, dialog + 3000)
        assertTrue(region.contains("downloadDeleteDialogText("))
        assertTrue(region.contains("toDeleteEntry.status"))
    }

    @Test
    fun directDownloadToastOnlyFiresForTheSilentHandoff() {
        val src = browserAppSource()
        val start = src.indexOf("onDirectDownload = { target ->")
        assertTrue("onDirectDownload handler missing", start >= 0)
        val block = src.substring(start, start + 6000)
        // The fallback marks itself before enqueueing, and the
        // toast is gated on the fallback never having run.
        assertTrue(block.contains("systemFallbackRan = true"))
        val gate = block.indexOf("if (!systemFallbackRan")
        val toast = block.indexOf("context, \"已开始下载 \$fileName\"")
        assertTrue("toast gate missing", gate >= 0)
        assertTrue("toast missing", toast > gate)
    }

    @Test
    fun geckoSaveAcceptsExactlyTheDeclaredZeroCase() {
        val src = tabControllerSource()
        val occurrences = src.split(
            "copied == 0L && totalBytes == 0L"
        ).size - 1
        assertTrue(
            "both landing branches must carry the declared-zero " +
                "exception, found $occurrences",
            occurrences == 2
        )
        // The anti-fake guard itself must still be there: an
        // undeclared empty body stays a failure.
        assertTrue(src.contains("if (copied > 0 || (copied == 0L"))
        assertTrue(
            src.contains(
                "ok = copied > 0 || (copied == 0L && totalBytes == 0L)"
            )
        )
    }
}
