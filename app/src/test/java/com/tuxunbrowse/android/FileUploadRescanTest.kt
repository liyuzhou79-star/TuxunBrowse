package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * File chooser / upload rescan (v0.264.0).
 *
 * Four faces walked: both engines' file-picker wiring, the
 * correctness of what the page receives, honest failure behaviour,
 * and symmetry with the download side's storage story. One seam
 * landed: both engines' handlers took only the FIRST entry of the
 * page's accept declaration, so a page accepting several types
 * either lost every type after the first in the picker, or — when
 * the declaration arrived as one comma-joined entry — lost the
 * filter entirely to the pick-anything fallback. The full set is
 * now normalized token by token (normalizePickerMimeTypes) and
 * handed to the picker contract, which natively takes an array.
 *
 * Held as-is (see the checkpoint chapter): the capture attribute
 * is ignored identically by both engines (a standing trade-off
 * since v0.12.0 — both open the document picker); picker answers
 * are exactly-once (a new request answers the pending one as
 * cancelled, a failed launch answers cancelled, composition
 * disposal answers cancelled); read grants stay per-pick (nothing
 * takes a persistable grant); the upload side never touches the
 * app's FileProvider (that serves downloads being shared out).
 */
class FileUploadRescanTest {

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

    private fun occurrences(haystack: String, needle: String): Int =
        haystack.split(needle).size - 1

    @Test
    fun bothHandlersNormalizeTheWholeAcceptSet() {
        val app = sourceOf(
            "src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
        )
        // One call per engine handler — never a first-entry-only
        // pass over acceptTypes / mimeTypes again.
        assertEquals(2, occurrences(app, "normalizePickerMimeTypes("))
        assertTrue(app.contains("mimes.toTypedArray()"))
        assertTrue(app.contains("MimeTypeMap.getSingleton()"))
    }

    @Test
    fun theSetNormalizerExistsOnceInTheEngine() {
        val controller = sourceOf(
            "src/main/java/com/tuxunbrowse/android/engine/TabController.kt"
        )
        assertEquals(
            1, occurrences(controller, "fun normalizePickerMimeTypes(")
        )
    }
}
