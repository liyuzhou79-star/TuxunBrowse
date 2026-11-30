package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Input-experience rescan (v0.276.0). The audit re-read four
 * faces of every text input in the app (twenty surfaces in
 * all: nineteen text fields plus the home page's
 * DockedSearchBar):
 *
 * 1. Keyboard fit. Every identifier-shaped field — both
 *    shells' address pills, the fingerprint home box, the
 *    bookmark URL field, the proxy host field — already
 *    carried a Uri keyboard with auto-correct off, and every
 *    live-filter field (find bar, both tab-sheet pills, the
 *    bookmarks / history / downloads searches) had
 *    auto-correct off with a Search action. Two gaps:
 *    - The HTTP-auth user name field still let the IME
 *      auto-correct an identifier into a dictionary word.
 *      It carries autoCorrectEnabled = false now, like every
 *      other identifier field; the password sibling rides
 *      KeyboardType.Password as before.
 *    - The home page's DockedSearchBar cannot be given the
 *      address bar's fit at all: in the pinned material3
 *      1.3.0 (compose BOM 2024.09.00) SearchBarDefaults
 *      .InputField hardcodes KeyboardOptions(imeAction =
 *      Search) and exposes no keyboardOptions parameter, so
 *      the box runs a plain Text keyboard with the platform
 *      auto-correct default. Recorded as a pending decision
 *      (the only remedies are replacing the official
 *      component or bumping the BOM); the shape is pinned
 *      below so the recorded state cannot drift silently.
 *    No field anywhere sets capitalization, so nothing is
 *    auto-capitalised. Free-text name fields (bookmark and
 *    folder names) and the web page's own JS prompt keep the
 *    platform default on purpose — correction is a feature
 *    there, not a hazard.
 * 2. Paste fit. Everything submitted funnels into
 *    resolveInput, which strips tabs and line breaks and
 *    trims before anything else (v0.138.0); the two
 *    paste-and-go rows go through the same path, and pasting
 *    into a field only fills it. One save point did not
 *    clean: the proxy dialog saved the host raw while
 *    FpProxy's own JSON load path trimmed — a pasted host
 *    with trailing blanks produced a proxy rule that never
 *    matched and silently did nothing until a cold start
 *    healed it. The dialog now trims before judging and
 *    saving, and a host with blanks inside fails validity
 *    instead of saving broken.
 * 3. Web-form non-intervention: the app never overrides
 *    onCreateInputConnection, never installs a key listener
 *    and never dispatches keys at the page's inputs; every
 *    software-keyboard hide() call is scoped to an
 *    app-field focus state, so a page form keeps its
 *    keyboard exactly as the engines present it.
 * 4. Unsubmitted-text fit: the address bar discards typed
 *    text on focus loss by design (v0.76.0), the find bar
 *    closes and clears on a tab switch, both tab sheets open
 *    with a blank query (screen-level reset in one shell,
 *    sheet-scoped remember in the other — same observable
 *    rule), and the three list screens keep their search
 *    words across recreation via rememberSaveable
 *    (v0.85.0). No field anywhere has a dedicated clear
 *    button — uniformly, with the per-field clear paths
 *    above standing in for one.
 */
class InputRescanTest {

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

    private fun mainActivitySource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/MainActivity.kt"
    )

    private fun storeSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/data/Store.kt"
    )

    private fun fpProxySource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/engine/FpProxy.kt"
    )

    private fun String.countOccurrences(needle: String): Int =
        split(needle).size - 1

    @Test
    fun proxyHostIsTrimmedBeforeJudgeAndSave() {
        val app = browserAppSource()
        // Declaration + two validity reads + the save itself.
        assertEquals(4, app.countOccurrences("cleanHost"))
        assertTrue(app.contains("val cleanHost = host.trim()"))
        assertTrue(app.contains("host = cleanHost"))
        // The load side has trimmed all along; the pair is the
        // symmetry this fix restores, so pin both ends.
        assertEquals(
            1,
            fpProxySource()
                .countOccurrences("optString(\"host\", \"\").trim()")
        )
    }

    @Test
    fun authUserNameCarriesNoAutoCorrect() {
        val app = browserAppSource()
        val fieldStart = app.indexOf("value = authUser")
        assertTrue(fieldStart >= 0)
        val block = app.substring(fieldStart, fieldStart + 1200)
        assertTrue(block.contains("autoCorrectEnabled = false"))
        assertTrue(block.contains("imeAction = ImeAction.Next"))
    }

    @Test
    fun identifierAndFilterFieldsAllCarryNoAutoCorrect() {
        // The full census of autoCorrectEnabled = false in the
        // shell source: 2 address pills, fingerprint home box,
        // bookmark URL, proxy host, auth user name, find bar,
        // 2 tab-sheet pills, bookmarks / history / downloads
        // searches. A new identifier field without the fit —
        // or an old one losing it — moves this count.
        assertEquals(
            12,
            browserAppSource()
                .countOccurrences("autoCorrectEnabled = false")
        )
    }

    @Test
    fun homeSearchBarShapeIsTheRecordedPendingDecision() {
        // Exactly one DockedSearchBar (the home page box). Its
        // keyboard fit is the library's hardcoded one in
        // material3 1.3.0; replacing the component or the BOM
        // is a decision for the user, recorded in the
        // checkpoint. If either happens, this pin forces the
        // recorded state to be revisited.
        assertEquals(
            1,
            browserAppSource().countOccurrences("DockedSearchBar(")
        )
    }

    @Test
    fun appNeverInterceptsWebFormInput() {
        for (src in listOf(
            browserAppSource(), tabControllerSource(),
            mainActivitySource()
        )) {
            assertFalse(src.contains("onCreateInputConnection"))
            assertFalse(src.contains("dispatchKeyEvent"))
            assertFalse(src.contains("setOnKeyListener"))
        }
    }

    @Test
    fun submitCleaningStaysInResolveInputAndItsMirror() {
        // resolveInput and isUrlLikeInput share the exact
        // tab/newline strip; a third copy or a missing one
        // breaks the pair the paste paths rely on.
        assertEquals(
            2,
            storeSource().countOccurrences(
                ".filterNot { it == '\\t' || it == '\\r' || " +
                    "it == '\\n' }"
            )
        )
    }
}
