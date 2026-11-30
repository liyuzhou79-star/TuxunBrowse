package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Focus and IME rescan, second round (v0.251.0).
 *
 * The v0.227.0 round unified the shells' rule — submit and
 * page-touch hand focus back with clearFocus PLUS the explicit
 * keyboard hide, and a focused-field back layer does the same —
 * because clearFocus alone can leave the IME standing when
 * focus falls back into the WebView content. This rescan walked
 * every text input in the app (twenty TextField call sites plus
 * the home DockedSearchBar) and pinned the three places that
 * had drifted from the rules since:
 *
 * 1. The proxy dialog (added v0.197.0, after the last full
 *    input pass) had no autofocus, a plain autocorrecting
 *    keyboard on its host field and Enter keys that went
 *    nowhere. It now follows the dialog precedents: autofocus
 *    on open (JS prompt / auth / bookmark edit / folders), a
 *    URI keyboard with autocorrect off for the host (v0.138.0),
 *    and a Next -> port, Done -> save chain (v0.83.0) running
 *    through one shared confirm function.
 * 2. The normal shell's address-focus back layer still trusted
 *    clearFocus alone; its fingerprint twin has carried the
 *    hide since v0.227.0.
 * 3. The find bar's two close paths (button and back layer)
 *    also cleared focus without the hide, under a comment that
 *    already promised the keyboard hand-back.
 */
class FocusKeyboardRescanTest {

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
    fun proxyDialogHasAutofocusUriKeyboardAndEnterChain() {
        val seg = segment(
            browserAppSource(),
            "if (showProxyDialog) {",
            "private fun SettingsScreen("
        )
        // Autofocus on open, like every other input dialog.
        assertTrue(
            seg.contains(
                "LaunchedEffect(Unit) { hostFocusRequester.requestFocus() }"
            )
        )
        assertTrue(seg.contains(".focusRequester(hostFocusRequester)"))
        assertTrue(seg.contains(".focusRequester(portFocusRequester)"))
        // Host field: URI keyboard, no autocorrect, Enter to port.
        assertTrue(seg.contains("keyboardType = KeyboardType.Uri"))
        assertTrue(seg.contains("autoCorrectEnabled = false"))
        assertTrue(seg.contains("imeAction = ImeAction.Next"))
        assertTrue(seg.contains("portFocusRequester.requestFocus()"))
        // Port field: Enter saves, through the one shared path
        // the confirm button also uses.
        assertTrue(seg.contains("imeAction = ImeAction.Done"))
        assertTrue(seg.contains("onDone = { confirmProxy() }"))
        assertTrue(seg.contains("onClick = { confirmProxy() }"))
        assertEquals(
            1,
            seg.split("port = port ?: 0").size - 1
        )
    }

    @Test
    fun normalShellAddressBackLayerHidesKeyboardExplicitly() {
        val seg = segment(
            browserAppSource(),
            "BackHandler(enabled = !chromeHidden && addressFocused)",
            "enabled = !chromeHidden && showFindBar"
        )
        assertTrue(seg.contains("focusManager.clearFocus()"))
        assertTrue(seg.contains("keyboardController?.hide()"))
    }

    @Test
    fun findBarClosePathsHideKeyboardExplicitly() {
        val src = browserAppSource()
        val backLayer = segment(
            src,
            "enabled = !chromeHidden && showFindBar",
            "BackHandler(enabled = chromeHidden)"
        )
        assertTrue(backLayer.contains("focusManager.clearFocus()"))
        assertTrue(backLayer.contains("keyboardController?.hide()"))
        val closeButton = segment(
            src,
            "Closing the find bar hands focus",
            "关闭查找"
        )
        assertTrue(closeButton.contains("focusManager.clearFocus()"))
        assertTrue(closeButton.contains("keyboardController?.hide()"))
    }

    @Test
    fun explicitHideCallSitesCoverBothShellsAndFindBar() {
        // Normal shell: submit, page touch, address back layer,
        // find back layer, find close button. Fingerprint shell:
        // submit, page touch, address back layer. Eight floors;
        // losing any one reopens the v0.227.0 gap at that spot.
        val count = browserAppSource()
            .split("keyboardController?.hide()").size - 1
        assertTrue(
            "expected at least 8 explicit hide sites, found $count",
            count >= 8
        )
    }
}
