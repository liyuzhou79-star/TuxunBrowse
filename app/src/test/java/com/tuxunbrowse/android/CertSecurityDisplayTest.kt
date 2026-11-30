package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Certificate and security-display audit (v0.266.0).
 *
 * Four faces walked: WebView SSL-error handling against the
 * Gecko certificate-error path, the site-info sheet's security
 * presentation, Safe Browsing wiring on both engines, and the
 * stacking rules between certificate, credential and permission
 * prompts.
 *
 * One seam landed. The connection-security display — the
 * address-bar lock in both shells and the site-info sheet's
 * "连接安全" row — was decided from the address scheme alone.
 * But the app itself runs the WebView SSL-error dialog: when a
 * certificate is broken it tells the user so, and only a
 * deliberate "仍然继续" loads the page, for that one load. The
 * moment that page arrived, the chrome called it a secure
 * connection again — the lock icon and the sheet's reassurance
 * ("内容在路上传输时不容易被别人看到或改掉") flatly contradicted
 * the warning shown seconds earlier for the same page. The tab
 * now remembers the accepted error for exactly the page it
 * produced (certErrorAccepted, set in the proceed branch and
 * cleared wherever the certificate facts are cleared), and all
 * three display points read it.
 *
 * Verified, not changed: the WebView dialog never proceeds
 * silently and never remembers a proceed (dismissal, a busy
 * dialog stage and tab disposal all answer cancel); Gecko
 * certificate errors land on the app's own error page with a
 * specific plain-language reason and no bypass at all — the
 * engines differ here by long-standing design (v0.17.0), and no
 * user-facing text claims otherwise. Safe Browsing stays
 * explicitly enabled on the WebView side (the README claim is
 * scoped to exactly that) and Gecko's safe-browsing error codes
 * keep their own error-page lines; the one-dialog stage rule
 * already keeps credential and permission prompts from stacking
 * over a certificate dialog, and every security prompt names
 * its origin (the SSL dialog shows the full address).
 */
class CertSecurityDisplayTest {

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
    fun acceptedCertErrorIsMarkedExactlyAtTheProceedBranch() {
        val tc = tabControllerSource()
        assertEquals(
            1, occurrences(tc, "var certErrorAccepted by mutableStateOf(false)")
        )
        // The only set-to-true lives inside the SSL error
        // callback, between its override and the next override.
        assertEquals(1, occurrences(tc, "certErrorAccepted = true"))
        val ssl = segment(
            tc,
            "override fun onReceivedSslError",
            "override fun onRenderProcessGone"
        )
        assertTrue(ssl.contains("certErrorAccepted = true"))
        assertTrue(ssl.contains("handler.proceed()"))
        assertTrue(ssl.contains("handler.cancel()"))
    }

    @Test
    fun acceptedCertErrorIsClearedWhereverTheCertFactsAre() {
        val tc = tabControllerSource()
        // load(), the engine-sleep reset and onPageStarted: the
        // same three lifecycle points that clear the certificate
        // facts (certIssuedTo has a fourth clear inside
        // onPageFinished's failed-read catch, which needs no flag
        // clear — page start already reset it for that load).
        assertEquals(3, occurrences(tc, "certErrorAccepted = false"))
        assertEquals(4, occurrences(tc, "certIssuedTo = \"\""))
    }

    @Test
    fun siteInfoSheetNeverCallsAnAcceptedCertPageSecure() {
        val app = browserAppSource()
        // The secure row now takes the flag into its condition…
        assertTrue(
            app.contains(
                "if (siteTab.url.startsWith(\"https://\") &&\n" +
                    "                            !siteTab.certErrorAccepted"
            )
        )
        // …the bare scheme-only condition is gone…
        assertEquals(
            0, occurrences(app, "if (siteTab.url.startsWith(\"https://\")) {")
        )
        // …and the insecure row explains the accepted error in
        // plain words when that is why the page is flagged.
        assertTrue(app.contains("你刚才选了「仍然继续」才打开它"))
    }

    @Test
    fun bothShellsLocksReadTheAcceptedFlag() {
        val app = browserAppSource()
        // Normal shell (with the accessibility label) and the
        // fingerprint shell: both lock branches carry the flag.
        assertEquals(2, occurrences(app, "!activeTab.certErrorAccepted"))
    }

    @Test
    fun sslDialogDefaultsStayOnTheSafeSide() {
        val app = browserAppSource()
        // Dismissing the dialog cancels, and the busy-stage
        // handler refuses a second error instead of stacking.
        val dialog = segment(
            app,
            "// SSL certificate error dialog (WebView tabs)",
            "// Per-site permission prompt (v0.227.0)"
        )
        assertTrue(dialog.contains("onDismissRequest = { answerSsl(false) }"))
        assertTrue(dialog.contains("Button(onClick = { answerSsl(false) })"))
        assertTrue(dialog.contains("TextButton(onClick = { answerSsl(true) })"))
        val handler = segment(
            app,
            "// WebView SSL errors: same one-dialog rule.",
            "// ---- Web page device permissions (both engines) ----"
        )
        assertTrue(handler.contains("respond(false)"))
    }
}
