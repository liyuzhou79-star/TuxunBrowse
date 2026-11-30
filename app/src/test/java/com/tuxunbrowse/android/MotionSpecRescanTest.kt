package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Motion spec rescan pins (v0.273.0).
 *
 * The motion audit's load-bearing facts: every animation in
 * the app is an explicit tween in BrowserApp.kt (no springs,
 * no keyframes, no Animatable, no infinite transitions), and
 * until this version the shared enter/exit pair was 220/180
 * ms — two hand-picked numbers that are NOT Material 3
 * duration tokens (the token scale is 50/100/150/200 short,
 * 250/300/350/400 medium, 450+ long). The pair is now aligned
 * to tokens: 200 ms in (short4) / 150 ms out (short3), joining
 * the already-token-clean 250 ms in (medium1) / 200 ms out
 * sub-page slide and the 200 ms progress/star tweens. These
 * pins keep the whole tween inventory on the token scale and
 * keep the stale "220/180" wording out of the comments that
 * describe the current spec.
 *
 * Two shapes are pinned as RECORDED GAPS, not as virtues
 * (same treatment as the unwired Gecko prompts in
 * JsDialogRescanTest): the shared floating menu panel pops
 * in and out with no motion at all, and the fingerprint
 * shell's tab content and load progress bar swap instantly
 * where the normal shell crossfades / animates. Giving them
 * motion means ADDING animations, which the audit's
 * discipline forbids without the user's nod — the items sit
 * on the pending-decision list, and wiring them must change
 * these pins and the checkpoint together.
 */
class MotionSpecRescanTest {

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

    private fun menuPanelSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/ui/MenuPanel.kt"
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

    /** Every tween duration literal in BrowserApp.kt. */
    private fun tweenDurations(source: String): List<Int> =
        Regex("""tween\(\s*(\d+)""").findAll(source)
            .map { it.groupValues[1].toInt() }
            .toList()

    /**
     * The whole tween inventory sits on the Material 3
     * duration token scale, in the exact aligned multiset:
     * 200 in x28, 150 out x20, 250 sub-page in x4.
     */
    @Test
    fun everyTweenDurationIsAMaterialToken() {
        val tokens = setOf(
            50, 100, 150, 200, 250, 300, 350, 400,
            450, 500, 550, 600, 700, 800, 900, 1000
        )
        val durations = tweenDurations(browserAppSource())
        assertEquals(52, durations.size)
        assertTrue(
            "off-token tween durations: " +
                durations.filter { it !in tokens },
            durations.all { it in tokens }
        )
        assertEquals(28, durations.count { it == 200 })
        assertEquals(20, durations.count { it == 150 })
        assertEquals(4, durations.count { it == 250 })
    }

    /** The old hand-picked pair is gone from code and prose. */
    @Test
    fun no traceOfTheOldPair() {
        val app = browserAppSource()
        assertEquals(0, countOccurrences(app, "tween(220"))
        assertEquals(0, countOccurrences(app, "tween(180"))
        assertFalse(app.contains("220/180"))
        assertFalse(tabControllerSource().contains("220/180"))
        assertTrue(
            tabControllerSource().contains("crossfade (200 ms)")
        )
    }

    /**
     * One easing, everywhere: every tween spec in the file
     * names the shared FastOutSlowInEasing, so no call site
     * can drift onto a different curve unnoticed. (Whether
     * the shared curve itself should move from the Compose
     * framework's stock easing to the M3 standard cubic
     * bezier is a recorded pending decision, not pinned
     * either way here beyond the uniformity itself.)
     */
    @Test
    fun oneSharedEasingAcrossEverySpec() {
        val app = browserAppSource()
        assertEquals(
            countOccurrences(app, "tween("),
            countOccurrences(app, "easing = FastOutSlowInEasing")
        )
    }

    /**
     * No other animation machinery exists to audit: no
     * springs, keyframes, Animatable or infinite transitions
     * in the main source, and the app never overrides the
     * platform motion duration scale (so the system
     * animator scale — including the accessibility
     * "remove animations" zero — applies untouched).
     */
    @Test
    fun noOtherAnimationMachineryAndNoDurationScaleOverride() {
        val app = browserAppSource()
        assertEquals(0, countOccurrences(app, "spring("))
        assertEquals(0, countOccurrences(app, "keyframes"))
        assertEquals(0, countOccurrences(app, "Animatable"))
        assertEquals(
            0, countOccurrences(app, "rememberInfiniteTransition")
        )
        assertEquals(
            0, countOccurrences(app, "MotionDurationScale")
        )
        assertEquals(
            0, countOccurrences(menuPanelSource(), "MotionDurationScale")
        )
    }

    /**
     * RECORDED GAP shape: the transition inventory is the
     * four AnimatedContent sites (top-level screens, the
     * fingerprint-mode switch, the normal shell's tab
     * content, the settings sub-pages). The fingerprint
     * shell's own tab content is not among them — it swaps
     * instantly — and its load bar is the file's one raw,
     * unsmoothed progress read while the shared animated
     * TabLoadProgressBar serves only the normal shell.
     */
    @Test
    fun fingerprintShellMotionGapShape() {
        val app = browserAppSource()
        assertEquals(4, countOccurrences(app, "AnimatedContent("))
        assertEquals(
            1, countOccurrences(app, "TabLoadProgressBar(tab = activeTab)")
        )
        assertEquals(
            1, countOccurrences(app, "(activeTab.progress / 100f)")
        )
    }

    /**
     * RECORDED GAP shape: the shared floating menu panel is
     * a bare conditional Popup in both shells — it returns
     * early when hidden and carries no enter/exit motion,
     * unlike the M3 DropdownMenu it replaced in form.
     */
    @Test
    fun menuPanelStillPopsInstantly() {
        val panel = menuPanelSource()
        assertEquals(1, countOccurrences(panel, "if (!visible) return"))
        assertEquals(0, countOccurrences(panel, "AnimatedVisibility"))
        assertEquals(0, countOccurrences(panel, "tween("))
    }
}
