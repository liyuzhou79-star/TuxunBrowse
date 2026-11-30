package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Configuration-change / multi-window rescan pins (v0.269.0).
 *
 * The audit's load-bearing fact is one manifest line: the
 * activity declares every configuration change that rotation,
 * split-screen resizing, a system dark-mode toggle, a system
 * font-scale change or a density switch can deliver, so none
 * of them recreates the activity. The composition is therefore
 * never disposed by those events — dialogs and panels stay
 * open, pending prompt answers (JS / auth / SSL / per-site
 * permission / file) are not disturbed, and fullscreen state
 * survives untouched. If a future edit drops one of those
 * flags, the failure mode is silent: rotation would suddenly
 * tear the whole UI down and rebuild it from the saved tab
 * list, losing every engine-held state. These pins keep the
 * declaration, and the shapes the conclusion rests on, from
 * drifting.
 *
 * The rest of the audit (recorded in the checkpoint, not
 * pinned here because it asserts behaviour rather than a
 * single source shape): no orientation lock exists anywhere;
 * the only configuration reads are live composition reads
 * (the menu panel's width, two LocalDensity reads), so a
 * handled change simply recomposes; all three lazy grids use
 * GridCells.Fixed(2) with window-derived cell widths; the
 * toolbar's fixed width budget is five 40dp button layouts
 * plus the row's own 8dp of padding, the pill flexing for
 * the rest.
 */
class ConfigChangeRescanTest {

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

    private fun menuPanelSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/ui/MenuPanel.kt"
    )

    private fun toolbarSpecSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/ui/ToolbarSpec.kt"
    )

    private fun mainActivitySource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/MainActivity.kt"
    )

    private fun countOccurrences(haystack: String, needle: String): Int {
        var count = 0
        var from = 0
        while (true) {
            val at = haystack.indexOf(needle, from)
            if (at < 0) return count
            count++
            from = at + needle.length
        }
    }

    /**
     * The declaration itself: every change a rotation, a
     * split-screen drag, a system theme/font/density switch
     * can deliver must stay in the manifest's configChanges,
     * or the activity starts recreating on that event.
     */
    @Test
    fun configChangesDeclaresTheWholeHandledSet() {
        val manifest = manifestSource()
        val line = manifest.lineSequence()
            .single { it.contains("android:configChanges") }
        val declared = line
            .substringAfter("android:configChanges=\"")
            .substringBefore("\"")
            .split("|")
            .toSet()
        val required = setOf(
            "orientation", "screenSize", "smallestScreenSize",
            "screenLayout", "keyboardHidden", "uiMode",
            "fontScale", "density", "locale", "layoutDirection"
        )
        assertTrue(
            "configChanges lost a handled change: " +
                (required - declared),
            declared.containsAll(required)
        )
    }

    /**
     * Nothing may lock the orientation: fullscreen video in
     * particular must rotate with the device, and a lock
     * would fight the handled-rotation shape above.
     */
    @Test
    fun noOrientationLockAnywhere() {
        assertFalse(manifestSource().contains("screenOrientation"))
        assertFalse(manifestSource().contains("requestedOrientation"))
        assertFalse(browserAppSource().contains("requestedOrientation"))
        assertFalse(mainActivitySource().contains("requestedOrientation"))
    }

    /**
     * The menu panel's width is a live read of the current
     * configuration, recomputed on every recomposition — a
     * remembered or startup-cached width would go stale the
     * moment the window is resized in split-screen.
     */
    @Test
    fun menuPanelReadsTheLiveConfiguration() {
        assertTrue(
            menuPanelSource().contains(
                "LocalConfiguration.current.screenWidthDp"
            )
        )
    }

    /**
     * All three lazy grids (home, tab sheet, fingerprint tab
     * sheet) size their two columns from the window width;
     * a fixed cell width would overflow at extreme aspect
     * ratios instead of narrowing.
     */
    @Test
    fun allGridsDeriveTheirColumnsFromTheWindow() {
        assertEquals(
            3,
            countOccurrences(browserAppSource(), "GridCells.Fixed(2)")
        )
    }

    /**
     * The fingerprint shell's toolbar comment once described
     * its row in the present tense as 56dp, a value the row
     * stopped having when v0.193.0 tightened ToolbarSpec to
     * 52dp. The comment now names the shared spec; pin both
     * the spec value and the absence of the stale shape.
     */
    @Test
    fun toolbarRowHeightCommentMatchesTheSpec() {
        assertTrue(
            toolbarSpecSource().contains("ROW_HEIGHT_DP: Int = 52")
        )
        assertFalse(browserAppSource().contains("on a 56dp row"))
    }
}
