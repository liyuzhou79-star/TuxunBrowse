package com.tuxunbrowse.android

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Accessibility rescan (v0.238.0): the surfaces added since the
 * v0.206.0 sweep (protection switches, the random-device flow,
 * site permissions, the cookie switch, the self-check summary,
 * translation management) are held to the same standards the
 * earlier passes set.
 *
 * Two findings are pinned here:
 *
 * 1. Every `Switch(` in BrowserApp.kt must carry a TalkBack name
 *    (a `contentDescription` in its semantics) before the next
 *    switch begins. The v0.99.0 rule — a bare Switch announces
 *    only its on/off state, never which setting it belongs to —
 *    had quietly lapsed in two places: the fourteen fingerprint
 *    protection switches (one shared call site, v0.224.0) named
 *    none of their rows, and the proxy dialog's enable switch
 *    (v0.197.0) sat next to a separate label node. Both now name
 *    themselves; this test keeps the whole file honest.
 *
 * 2. The random-device candidate dialog must cap and scroll its
 *    card column. Its three candidate cards measure about
 *    415 dp at a 1.3 font scale, and the dialog text slot does
 *    not scroll on its own — on a short window the third card
 *    and the cancel button were clipped with no way to reach
 *    them. It now uses the proxy dialog's cap
 *    (heightIn 420 dp + verticalScroll).
 */
class AccessibilityRescanTest {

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

    private fun browserAppLines(): List<String> = sourceOf(
        "src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
    ).split("\n")

    @Test
    fun everySwitchIsNamedForTalkBack() {
        val lines = browserAppLines()
        val sites = lines.indices.filter { "Switch(" in lines[it] }
        assertTrue("no Switch sites found", sites.isNotEmpty())
        val unnamed = mutableListOf<Int>()
        for ((n, i) in sites.withIndex()) {
            val next = if (n + 1 < sites.size) sites[n + 1] else lines.size
            val end = minOf(next, i + 130)
            val named = (i until end).any {
                "contentDescription" in lines[it]
            }
            if (!named) unnamed += i + 1
        }
        assertTrue(
            "Switches without a TalkBack name at lines $unnamed",
            unnamed.isEmpty()
        )
    }

    @Test
    fun protectionSwitchesCarryTheirRowName() {
        val src = browserAppLines().joinToString("\n")
        val anchor = src.indexOf("checked = row.third")
        assertTrue("protection switch site not found", anchor >= 0)
        val tail = src.substring(anchor, minOf(src.length, anchor + 6000))
        assertTrue(
            "protection switches must name themselves after the row",
            "contentDescription = row.first" in tail
        )
    }

    @Test
    fun candidatePickerDialogCapsAndScrolls() {
        val lines = browserAppLines()
        val title = lines.indexOfFirst {
            "选一个新的设备指纹" in it
        }
        assertTrue("candidate dialog not found", title >= 0)
        val window = lines.subList(
            title, minOf(lines.size, title + 40)
        ).joinToString("\n")
        assertTrue(
            "candidate column must cap its height",
            "heightIn(max = 420.dp)" in window
        )
        assertTrue(
            "candidate column must scroll within the cap",
            "verticalScroll(rememberScrollState())" in window
        )
    }
}
