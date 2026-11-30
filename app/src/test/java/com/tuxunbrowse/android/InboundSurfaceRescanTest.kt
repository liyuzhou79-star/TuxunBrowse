package com.tuxunbrowse.android

import com.tuxunbrowse.android.data.isAppDownloadFilePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Inbound-surface rescan (v0.279.0): component exposure,
 * inbound intents, outbound shares and the clipboard write
 * ledger, re-read end to end.
 *
 * 1. Component exposure, second round — this time including
 *    the MERGED manifest of the shipped package, which the
 *    source-manifest pins (PrivacySurfaceTest) cannot see.
 *    The delivered package is a debug build, so the Compose
 *    ui-tooling library (a debug-only dependency) merged its
 *    PreviewActivity in as exported — one more exported door
 *    than the app's own manifest declares. The app manifest
 *    now pins that activity shut with a merger override.
 *    (The only other extra exported component in the merged
 *    manifest, AndroidX's ProfileInstallReceiver, is gated
 *    by the signature-level DUMP permission and is the
 *    platform-standard declaration; the ~46 Gecko child
 *    process services and the GMS activity are all
 *    exported=false, verified on the shipped APK.)
 * 2. FileProvider reach. file_paths.xml's external root is
 *    exactly the app download folder, but its files-path
 *    root necessarily spans the whole internal files
 *    directory — the pre-API-29 fallback downloads land in
 *    that root itself, and provider roots are recursive, so
 *    the XML cannot be narrowed. The containment therefore
 *    lives at the two consumption sites: a Gecko record's
 *    plain path is only ever deleted or served when
 *    [isAppDownloadFilePath] places it directly inside one
 *    of the download roots. Every path the app's own writer
 *    produces is such a direct child, so nothing legitimate
 *    changes; a record pointing anywhere else reads as a
 *    missing file (its record can still be removed, the
 *    outside file is never touched or handed out).
 * 3. Inbound intents: MainActivity remains the only door —
 *    VIEW data passes the http/https prefix gate in both
 *    onCreate and onNewIntent, SEND text is action/type
 *    checked, blank-rejected and length-capped. Pinned
 *    shortcuts re-enter through the same VIEW gate (they
 *    carry a data URI, never an extra), and MainActivity
 *    reads no other extra than EXTRA_TEXT.
 * 4. Outbound shares and clipboard writes: every share the
 *    app starts goes through the system chooser except the
 *    one package-pinned hand-off to TuxunDown (which names
 *    its target explicitly), share payloads are only ever
 *    a URL, a title, the user's selected text or a
 *    screenshot URI, and the clipboard is written through
 *    exactly one helper whose call sites copy only URLs,
 *    links, image addresses, selected text and the
 *    diagnostics text (whose type carries no browsing
 *    content by construction). No fingerprint profile data,
 *    proxy configuration or seed-derived identifier is
 *    written to the clipboard anywhere.
 */
class InboundSurfaceRescanTest {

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

    private fun manifestSource(): String =
        sourceOf("src/main/AndroidManifest.xml")

    private fun browserAppSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
    )

    private fun mainActivitySource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/MainActivity.kt"
    )

    private fun String.countOccurrences(needle: String): Int =
        split(needle).size - 1

    // ---- Face 1: the tooling activity stays pinned shut ----

    @Test
    fun previewActivityIsPinnedShutInAppManifest() {
        val manifest = manifestSource()
        assertTrue(
            "the ui-tooling PreviewActivity must be declared " +
                "in the app manifest with the merger override",
            manifest.contains(
                "android:name=\"androidx.compose.ui.tooling." +
                    "PreviewActivity\""
            )
        )
        assertTrue(
            manifest.contains("tools:node=\"merge\"")
        )
        assertTrue(
            "the merger needs the replace marker to let the " +
                "app's exported=false win over the library's " +
                "exported=true (first CI run of this version " +
                "failed the merge without it)",
            manifest.contains("tools:replace=\"android:exported\"")
        )
        assertEquals(
            "exactly one component in the app manifest may be " +
                "exported: MainActivity",
            1,
            manifest.countOccurrences("android:exported=\"true\"")
        )
        assertEquals(
            "the FileProvider and the PreviewActivity override " +
                "are the two exported=false declarations",
            2,
            manifest.countOccurrences("android:exported=\"false\"")
        )
    }

    // ---- Face 2: download-path containment behaviour ----

    @Test
    fun downloadPathContainmentAcceptsDirectChildrenOnly() {
        val base = Files.createTempDirectory("dlroots").toFile()
        val rootA = File(base, "downloads").apply { mkdirs() }
        val rootB = File(base, "files").apply { mkdirs() }
        val nested = File(rootA, "sub").apply { mkdirs() }
        val roots = listOf(rootA.absolutePath, rootB.absolutePath)
        try {
            assertTrue(
                isAppDownloadFilePath(
                    File(rootA, "a.apk").absolutePath, roots
                )
            )
            assertTrue(
                isAppDownloadFilePath(
                    File(rootB, "b.zip").absolutePath, roots
                )
            )
            assertTrue(
                "a dot segment still names the same direct child",
                isAppDownloadFilePath(
                    File(rootA, "./a.apk").absolutePath, roots
                )
            )
            assertTrue(
                "a trailing slash on the root changes nothing",
                isAppDownloadFilePath(
                    File(rootA, "a.apk").absolutePath,
                    listOf(rootA.absolutePath + "/")
                )
            )
            assertFalse(
                "a nested file is not a download record path",
                isAppDownloadFilePath(
                    File(nested, "c.apk").absolutePath, roots
                )
            )
            assertFalse(
                "a \"..\" escape out of the root is refused",
                isAppDownloadFilePath(
                    File(rootA, "../outside.txt").absolutePath,
                    roots
                )
            )
            assertFalse(
                "the root itself is not a file inside the root",
                isAppDownloadFilePath(rootA.absolutePath, roots)
            )
            assertFalse(
                isAppDownloadFilePath(
                    File(base, "elsewhere.txt").absolutePath, roots
                )
            )
            assertFalse(isAppDownloadFilePath(null, roots))
            assertFalse(isAppDownloadFilePath("", roots))
            assertFalse(isAppDownloadFilePath("  ", roots))
            assertFalse(
                isAppDownloadFilePath(
                    File(rootA, "a.apk").absolutePath, emptyList()
                )
            )
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun recordPathsAreContainedBeforeDeleteAndServe() {
        val app = browserAppSource()
        assertEquals(
            "the FileProvider mints URIs at exactly one site",
            1,
            app.countOccurrences("getUriForFile")
        )
        assertEquals(
            "the containment check guards both the exists " +
                "check (which the delete path rides on) and " +
                "the open path that mints the URI",
            2,
            app.countOccurrences("isAppDownloadFilePath(")
        )
        assertTrue(
            app.contains("fun downloadFileRoots()")
        )
    }

    // ---- Face 3: the inbound gate keeps its shape ----

    @Test
    fun inboundGateStaysHttpOnlyAndCapped() {
        val main = mainActivitySource()
        assertEquals(
            "the http/https data gate runs in onCreate and " +
                "onNewIntent alike",
            2,
            main.countOccurrences("dataString?.takeIf")
        )
        assertTrue(
            "shared text still goes through the intake cap",
            main.contains("capSharedText(it)")
        )
        assertEquals(
            "EXTRA_TEXT is the only extra MainActivity reads",
            1,
            main.countOccurrences("getStringExtra")
        )
    }

    // ---- Face 4: share choosers and the clipboard ledger ----

    @Test
    fun sharesGoThroughTheChooserAndClipboardHasOneDoor() {
        val app = browserAppSource()
        val tab = sourceOf(
            "src/main/java/com/tuxunbrowse/android/engine/" +
                "TabController.kt"
        )
        assertEquals(
            "every share/open-out in the shell is wrapped in " +
                "the system chooser (the package-pinned " +
                "TuxunDown hand-off is the one deliberate " +
                "exception and uses no chooser)",
            5,
            app.countOccurrences("createChooser")
        )
        assertEquals(
            1,
            tab.countOccurrences("createChooser")
        )
        assertEquals(
            "the system clipboard is written at exactly one " +
                "place: the copyTextToClipboard helper",
            1,
            app.countOccurrences("setPrimaryClip")
        )
        assertEquals(
            "one helper declaration plus its eight call sites",
            9,
            app.countOccurrences("copyTextToClipboard(")
        )
    }
}
