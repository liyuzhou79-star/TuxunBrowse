package com.tuxunbrowse.android

import com.tuxunbrowse.android.data.ReaderBackground
import com.tuxunbrowse.android.data.ReaderPalette
import com.tuxunbrowse.android.data.readerPaletteFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Dark-theme rescan (v0.257.0): the theme has exactly one
 * resolution (Store.themeMode, resolved in MainActivity), but
 * three surfaces restate pieces of it by hand and can drift
 * away silently:
 *
 *  - the platform window background. The platform theme
 *    (values / values-night) resolves it from the *system*
 *    night mode only, so a theme forced the other way in
 *    settings left the background on the system side behind
 *    the UI — the pre-first-frame flash the night resource
 *    exists to prevent for the follow-system case, left open
 *    for the forced case. MainActivity now paints the window
 *    background from the resolved theme, from the scheme's
 *    own background values, next to the system-bar icon sync
 *    that already followed the same rule.
 *  - res/values/colors.xml's browse_bg / browse_bg_dark,
 *    which mirror the two scheme backgrounds for the
 *    platform theme.
 *  - the reader palette in the data layer, which restates
 *    the schemes' surface / onSurface / primary values as
 *    CSS hex strings (the injected stylesheet cannot read
 *    the Compose scheme). readerPaletteFor is a pure
 *    function, so its outputs are compared against values
 *    parsed out of Theme.kt itself — never a second
 *    hand-written copy of the numbers.
 *
 * Same pinning pattern as the v0.255.0 diagnostics version
 * pin: the values agree today; the test exists so a future
 * scheme retune cannot leave a mirror behind unnoticed.
 */
class ThemeWindowBackgroundTest {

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

    private fun themeSource(): String =
        sourceOf("src/main/java/com/tuxunbrowse/android/ui/Theme.kt")

    private fun mainActivitySource(): String =
        sourceOf("src/main/java/com/tuxunbrowse/android/MainActivity.kt")

    /** "#RRGGBB" for a top-level `val NAME = Color(0xFFRRGGBB)` in Theme.kt. */
    private fun namedColourHex(theme: String, name: String): String {
        val m = Regex("""val $name = Color\(0xFF([0-9A-Fa-f]{6})\)""").find(theme)
            ?: error("val $name colour definition not found in Theme.kt")
        return "#" + m.groupValues[1].uppercase()
    }

    /** "#RRGGBB" for `role = Color(0xFFRRGGBB)` inside one scheme block. */
    private fun schemeColourHex(schemeBlock: String, role: String): String {
        val m = Regex("""(?m)^\s*$role = Color\(0xFF([0-9A-Fa-f]{6})\)""")
            .find(schemeBlock)
            ?: error("$role colour literal not found in scheme block")
        return "#" + m.groupValues[1].uppercase()
    }

    private fun schemeBlock(theme: String, name: String): String =
        theme.substringAfter("private val $name").substringBefore("\n)")

    @Test
    fun readerPaletteMirrorsTheAppSchemes() {
        val theme = themeSource()
        val light = ReaderPalette(
            background = namedColourHex(theme, "PaperBg"),
            text = namedColourHex(theme, "InkText"),
            link = namedColourHex(theme, "BrowseBlue")
        )
        val darkBlock = schemeBlock(theme, "DarkScheme")
        val dark = ReaderPalette(
            background = namedColourHex(theme, "DarkBg"),
            text = schemeColourHex(darkBlock, "onSurface"),
            link = schemeColourHex(darkBlock, "primary")
        )
        assertEquals(
            "reader LIGHT palette must mirror the light scheme",
            light, readerPaletteFor(ReaderBackground.LIGHT, appDark = false)
        )
        assertEquals(
            "reader DARK palette must mirror the dark scheme",
            dark, readerPaletteFor(ReaderBackground.DARK, appDark = true)
        )
        assertEquals(
            "reader FOLLOW on a light app must be the light palette",
            light, readerPaletteFor(ReaderBackground.FOLLOW, appDark = false)
        )
        assertEquals(
            "reader FOLLOW on a dark app must be the dark palette",
            dark, readerPaletteFor(ReaderBackground.FOLLOW, appDark = true)
        )
    }

    @Test
    fun darkSchemePaintsFromTheSharedDarkBackground() {
        val theme = themeSource()
        val darkBlock = schemeBlock(theme, "DarkScheme")
        assertTrue(
            "dark scheme background must come from the DarkBg constant",
            darkBlock.contains("background = DarkBg")
        )
        assertTrue(
            "dark scheme surface must come from the DarkBg constant",
            darkBlock.contains("surface = DarkBg")
        )
        assertEquals(
            "the 111417 value must live only in the DarkBg definition",
            1, Regex("0xFF111417").findAll(theme).count()
        )
    }

    @Test
    fun windowBackgroundFollowsTheResolvedTheme() {
        val main = mainActivitySource()
        assertTrue(
            "MainActivity must paint the window background itself",
            main.contains("window.setBackgroundDrawable")
        )
        assertTrue(
            "the painted colours must be the schemes' own backgrounds",
            main.contains("if (darkTheme) DarkBg else PaperBg")
        )
        assertTrue(
            "the paint must be guarded so it only re-runs on a flip",
            main.contains("appliedWindowDark != darkTheme")
        )
        // The platform theme's two resources mirror the same pair.
        val colors = sourceOf("src/main/res/values/colors.xml")
        val theme = themeSource()
        fun resHex(name: String): String {
            val m = Regex("""<color name="$name">(#[0-9A-Fa-f]{6})</color>""")
                .find(colors) ?: error("$name not found in colors.xml")
            return m.groupValues[1].uppercase()
        }
        assertEquals(
            "browse_bg must mirror the light scheme background",
            namedColourHex(theme, "PaperBg"), resHex("browse_bg")
        )
        assertEquals(
            "browse_bg_dark must mirror the dark scheme background",
            namedColourHex(theme, "DarkBg"), resHex("browse_bg_dark")
        )
    }

    @Test
    fun noHardcodedUiColoursOutsideTheThemeFile() {
        var dir: File? = File(System.getProperty("user.dir"))
        var mainRoot: File? = null
        while (dir != null) {
            val direct = File(dir, "src/main/java/com/tuxunbrowse/android")
            if (direct.isDirectory) { mainRoot = direct; break }
            val inApp = File(dir, "app/src/main/java/com/tuxunbrowse/android")
            if (inApp.isDirectory) { mainRoot = inApp; break }
            dir = dir.parentFile
        }
        val root = mainRoot ?: error("main source root not found")
        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.name != "Theme.kt" }
            .filter { it.readText().contains("Color(0x") }
            .map { it.name }
            .toList()
        assertTrue(
            "UI colours must come from the theme, found Color(0x in: $offenders",
            offenders.isEmpty()
        )
    }
}
