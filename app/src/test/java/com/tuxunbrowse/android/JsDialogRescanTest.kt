package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Web dialog full-set rescan (v0.265.0).
 *
 * The Gecko PromptDelegate interface (pinned GeckoView 132 AAR,
 * read with javap) has 21 callbacks; the app overrides seven
 * (file, alert, button, before-unload, repost, text, auth). This
 * pass read the null-result semantics of every remaining one off
 * the AAR bytecode and the engine's own omni.ja sources instead
 * of assuming "no dialog":
 *
 * - Autocomplete save/select (6) and identity-credential (3):
 *   null is read as a dismissal — the only honest answer an app
 *   with no password manager and no identity accounts has
 *   (v0.263.0 already established the autocomplete half).
 * - Blocked-popup prompt: null keeps the popup blocked, the
 *   mainstream default; real window.open requests are taken
 *   over through onNewSession / onCreateWindow instead.
 * - navigator.share: ShareDelegate in omni.ja turns a null
 *   result into the standard AbortError, exactly what a user
 *   cancelling a share sheet produces — no trap, no fake
 *   success. (The WebView side has no such surface at all;
 *   recorded since v0.244.0.)
 * - BUT choice / date-time / color prompts also default to
 *   null, and their engine consumers
 *   (GeckoViewPrompt.sys.mjs _handleSelect/_handleDateTime,
 *   ColorPickerDelegate) read that as "no answer": in a Gecko
 *   tab a <select> dropdown, a date/time input and a color
 *   input show no picker at all and their value can never be
 *   changed. Same family as the v0.263.0 beforeunload trap —
 *   the engine hands the whole UI to the app, so an unwired
 *   prompt is a dead control, not a missing dialog. (That was
 *   the v0.265.0 state; v0.290.0 wired all three with real
 *   Material 3 pickers on the user's order — see
 *   GeckoPickerPromptTest. The paragraph above stays as the
 *   record of why they were dead controls.)
 *
 * What landed: the engine hands every prompt a title
 * (BasePrompt.title — PromptController fills it from the
 * message bundle's "title", the asking page's attribution),
 * and all five wired JS-prompt overrides dropped it, so the
 * app's own dialog showed only a generic "网页提示" over a
 * fully page-controlled message. The WebView platform dialog
 * attributes the page itself. The title now rides through to
 * the dialog and is shown whenever the engine supplies one.
 *
 * Abuse and settlement, verified not changed: GeckoView 132
 * exposes no "prevent additional dialogs" state to the app
 * (the Java prompt objects carry only title/message/
 * defaultValue — the JS bundle's checkValue never crosses),
 * and the app's stage answers one dialog at a time, cancels a
 * concurrent second one at once, and settles a showing dialog
 * exactly once when its tab closes or the composition goes
 * away; the engine itself dismisses a prompt whose page has
 * navigated away (GeckoViewPrompter.asyncShowPrompt re-checks
 * the inner window). The v0.263.0 wiring (before-unload,
 * repost, auth flags) is re-pinned below.
 */
class JsDialogRescanTest {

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

    private fun occurrences(haystack: String, needle: String): Int =
        haystack.split(needle).size - 1

    @Test
    fun everyWiredGeckoJsPromptForwardsTheEngineTitle() {
        val tc = tabControllerSource()
        // All five JS-prompt overrides (alert, button,
        // before-unload, repost, text) hand BasePrompt.title to
        // the dialog; before v0.265.0 none of them did. The
        // three value pickers wired in v0.290.0 forward it the
        // same way, so the count is eight.
        assertEquals(8, occurrences(tc, "prompt.title.orEmpty()"))
        // The handler contract carries the title as its own
        // argument, between the kind and the message.
        assertTrue(
            tc.contains(
                "GeckoJsPromptKind, String, String, String, " +
                    "(Boolean, String?) -> Unit"
            )
        )
    }

    @Test
    fun jsDialogShowsEngineTitleWithGenericFallback() {
        val app = browserAppSource()
        assertTrue(app.contains("val title: String"))
        // The dialog's heading is the engine title when there
        // is one, the old generic heading when there is not.
        assertEquals(
            1,
            occurrences(app, "jsPrompt.title.ifBlank { \"网页提示\" }")
        )
    }

    @Test
    fun pickerPromptsWiredRestStayUnwired() {
        val tc = tabControllerSource()
        // v0.290.0 wired the three value pickers the user
        // ordered (choice / date-time / color — the checkpoint's
        // recorded item ⑰, closed by that release); each is
        // overridden exactly once. The remaining prompt types
        // still have no wiring and stay pinned at zero.
        for (name in listOf(
            "onChoicePrompt", "onDateTimePrompt", "onColorPrompt"
        )) {
            assertEquals(
                "picker override count drifted: $name",
                1, occurrences(tc, "override fun $name")
            )
        }
        for (name in listOf(
            "onPopupPrompt", "onSharePrompt",
            "onSelectIdentityCredentialProvider",
            "onSelectIdentityCredentialAccount",
            "onShowPrivacyPolicyIdentityCredential"
        )) {
            assertEquals(
                "unexpected override: $name",
                0, occurrences(tc, "override fun $name")
            )
        }
    }

    @Test
    fun pendingJsPromptIsSettledOnTabCloseAndOnDispose() {
        val app = browserAppSource()
        // releaseTransientUiForRemovedTab (tab closed) and the
        // composition's DisposableEffect (activity going away)
        // each answer a showing JS prompt exactly once with the
        // cancel answer; the dialog's own exits null the state
        // before answering, so no path can answer twice.
        assertEquals(
            2,
            occurrences(
                app, "jsPromptRequest?.respond?.invoke(false, null)"
            )
        )
    }

    @Test
    fun relay263PromptWiringStillInPlace() {
        val tc = tabControllerSource()
        assertEquals(
            1, occurrences(tc, "override fun onBeforeUnloadPrompt")
        )
        assertEquals(
            1, occurrences(tc, "override fun onRepostConfirmPrompt")
        )
        assertEquals(
            1, occurrences(tc, "Flags.PREVIOUS_FAILED")
        )
        assertEquals(1, occurrences(tc, "Flags.PROXY"))
        // The WebView side still overrides no JS-dialog
        // callback: its dialogs are the platform's own.
        assertEquals(0, occurrences(tc, "onJsAlert"))
        assertEquals(0, occurrences(tc, "onJsConfirm"))
        assertEquals(0, occurrences(tc, "onJsPrompt"))
        assertEquals(0, occurrences(tc, "onJsBeforeUnload"))
    }
}
