package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Forms and credentials rescan (v0.263.0).
 *
 * Four faces walked: WebView/Gecko form-data switches, the
 * honesty of the "this app is not a password manager" stance,
 * HTTP Basic-auth credential handling, and form-submission
 * prompts. Two seams landed:
 *
 * 1. Gecko's beforeunload and form-repost prompts were never
 *    wired. The PromptDelegate interface defaults return null
 *    (read off the pinned GeckoView 132 AAR), PromptController
 *    answers a null result with sendSuccess(null), and the
 *    engine's PromptCollection reads that as
 *    !!result?.allow == false — so in a Firefox tab a page with
 *    a beforeunload handler could never be left (no dialog, the
 *    navigation was silently vetoed), and reloading a POST
 *    result page silently did nothing. Both prompts now go
 *    through the existing JS confirm dialog: confirm allows,
 *    anything else (cancel, dismissal, the dialog stage's busy
 *    answer) denies — the safe side in both cases. The WebView
 *    side shows the platform's own dialogs for the same events
 *    (the app overrides no onJs* callback at all).
 * 2. Gecko's auth prompt hands over PREVIOUS_FAILED and PROXY
 *    flags that nobody read: after a wrong password the dialog
 *    looked exactly like a first ask, and for a proxy challenge
 *    it still promised the credentials would go to "this
 *    website". Both flags now ride HttpAuthRequestInfo into the
 *    shared dialog's wording.
 *
 * Recorded, not changed (see the checkpoint chapter): Gecko's
 * engine-side form history (browser.formfill.enable defaults
 * to true in the shipped engine, 180-day expiry, passwords and
 * private sessions excluded) has no switch in GeckoView 132's
 * public settings and no StorageController clear flag reaches
 * it, so the app can neither turn it off nor clear it; the
 * difference card now discloses it instead. Per-profile
 * (fingerprint combination) HTTP-auth caches likewise have no
 * clearing API in androidx.webkit — the default profile's is
 * covered by the clear-data page as before.
 */
class FormCredentialsRescanTest {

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

    private fun segment(
        source: String,
        from: String,
        to: String
    ): String {
        val start = source.indexOf(from)
        assertTrue("segment start missing: $from", start >= 0)
        val end = source.indexOf(to, start)
        assertTrue("segment end missing: $to", end > start)
        return source.substring(start, end)
    }

    private fun occurrences(haystack: String, needle: String): Int =
        haystack.split(needle).size - 1

    @Test
    fun geckoBeforeUnloadAndRepostPromptsAreAnswered() {
        val tc = tabControllerSource()
        assertEquals(
            1, occurrences(tc, "override fun onBeforeUnloadPrompt")
        )
        assertEquals(
            1, occurrences(tc, "override fun onRepostConfirmPrompt")
        )
        val prompts = segment(
            tc,
            "override fun onBeforeUnloadPrompt",
            "override fun onTextPrompt"
        )
        // Both go through the one existing confirm dialog and
        // answer with the AllowOrDeny pair: confirm allows,
        // anything else denies (the safe side for both).
        assertEquals(
            2, occurrences(prompts, "GeckoJsPromptKind.CONFIRM")
        )
        assertEquals(2, occurrences(prompts, "AllowOrDeny.ALLOW"))
        assertEquals(2, occurrences(prompts, "AllowOrDeny.DENY"))
        assertEquals(2, occurrences(prompts, "prompt.confirm("))
    }

    @Test
    fun webViewFormAndPasswordSavingStayPinnedOff() {
        val tc = tabControllerSource()
        // The single createWebView configure block pins both
        // legacy stores off for every real tab (v0.133.0).
        assertEquals(1, occurrences(tc, "view.settings.savePassword = false"))
        assertEquals(1, occurrences(tc, "view.settings.saveFormData = false"))
        // And the app still overrides no WebView JS-dialog
        // callback: alert/confirm/prompt/beforeunload on that
        // side are the platform's own dialogs by design.
        assertEquals(0, occurrences(tc, "onJsBeforeUnload"))
        assertEquals(0, occurrences(tc, "onJsAlert"))
        assertEquals(0, occurrences(tc, "onJsConfirm"))
        assertEquals(0, occurrences(tc, "onJsPrompt"))
    }

    @Test
    fun geckoAuthFlagsReachTheSharedDialog() {
        val tc = tabControllerSource()
        // The data class carries both flags, defaulted off so
        // the WebView construction (which has neither signal)
        // stays as it was.
        assertTrue(tc.contains("val previousFailed: Boolean = false"))
        assertTrue(tc.contains("val isProxy: Boolean = false"))
        val auth = segment(
            tc,
            "override fun onAuthPrompt",
            "session.permissionDelegate = object"
        )
        assertTrue(
            auth.contains(
                "PromptDelegate.AuthPrompt.AuthOptions.Flags.PREVIOUS_FAILED"
            )
        )
        assertTrue(
            auth.contains(
                "PromptDelegate.AuthPrompt.AuthOptions.Flags.PROXY"
            )
        )
        assertTrue(auth.contains("previousFailed = previousFailed"))
        assertTrue(auth.contains("isProxy = isProxy"))
    }

    @Test
    fun authDialogSpeaksRetryAndProxyHonestly() {
        val app = browserAppSource()
        val dialog = segment(
            app,
            "// HTTP Basic-auth dialog (both engines share this one).",
            "// SSL certificate error dialog (WebView tabs)."
        )
        // A rejected attempt says so instead of looking like a
        // first ask.
        assertTrue(dialog.contains("info.previousFailed"))
        assertTrue(dialog.contains("上次输入的账号或密码不对，请重新输入。"))
        // A proxy challenge names the proxy as the recipient,
        // in the title and in the not-saved promise alike.
        assertTrue(dialog.contains("if (info.isProxy) \"代理需要登录\""))
        assertTrue(dialog.contains("代理 \${info.host} 需要账号密码才能打开。"))
        assertTrue(dialog.contains("账号密码只会发给这个代理，本应用不会保存。"))
        // The site wording survives for the normal case.
        assertTrue(dialog.contains("账号密码只会发给这个网站，本应用不会保存。"))
    }

    @Test
    fun differenceCardDisclosesGeckoFormHistory() {
        val app = browserAppSource()
        // Gecko's engine-side form history cannot be switched
        // off or cleared through GeckoView 132's public APIs;
        // the difference card says so instead of leaving the
        // WebView-only pin (v0.133.0) to imply both sides agree.
        assertTrue(app.contains("Text(\"表单填写记录\")"))
        assertTrue(app.contains("系统 WebView 不保存表单内容"))
    }
}
