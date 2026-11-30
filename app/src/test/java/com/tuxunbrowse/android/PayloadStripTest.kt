package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.FingerprintProfiles
import com.tuxunbrowse.android.engine.FingerprintScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The injection narrowing (v0.234.0): payload() strips full-line
 * comments and per-line indentation before the payload is cached,
 * after validating the source shape that makes the line-based
 * transform sound. These tests pin the algorithm's contract —
 * including its refusal modes — and the real payload's post-strip
 * shape. Behavioural equivalence against the unstripped payload
 * was established on the Node harnesses (scratch/fp_audit_38):
 * the 75-leaf stability snapshot, the CreepJS probe, the audio
 * aggregate probe and the sensor probe all byte-identical.
 */
class PayloadStripTest {

    @Test
    fun stripsCommentLinesAndIndentationKeepingNewlines() {
        val src = "(function () {\n" +
            "  // a rationale comment\n" +
            "  var x = 1;\n" +
            "\n" +
            "    // deeper comment\n" +
            "  return x;\n" +
            "})();"
        val out = FingerprintScript.stripPayloadComments(src)
        assertEquals(
            "(function () {\nvar x = 1;\n\nreturn x;\n})();",
            out
        )
    }

    @Test
    fun refusesWhenTemplateLiteralPresent() {
        val src = "var s = `a\n// not a comment\n`;"
        assertEquals(src, FingerprintScript.stripPayloadComments(src))
    }

    @Test
    fun refusesWhenInlineCommentOrSlashSlashContentPresent() {
        val src = "var x = 1; // trailing comment"
        assertEquals(src, FingerprintScript.stripPayloadComments(src))
        val url = "var u = 'https://example.com/';"
        assertEquals(url, FingerprintScript.stripPayloadComments(url))
    }

    @Test
    fun refusesWhenLineEndsInSingleBackslash() {
        val src = "var s = 'abc\\\n  def';"
        assertEquals(src, FingerprintScript.stripPayloadComments(src))
    }

    @Test
    fun realPayloadShipsStrippedAndStaysComplete() {
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", "Asia/Tokyo")
        )
        // No comment lines and no indented lines survive.
        for (line in payload.split('\n')) {
            assertFalse(
                "comment line survived: $line",
                line.trim().startsWith("//")
            )
            assertEquals(
                "line kept its indentation: $line",
                line.trim(), line
            )
        }
        // The narrowing is substantial (the unstripped JP payload
        // measured 89,187 chars on the audit-38 extraction).
        assertTrue(
            "payload not narrowed: ${payload.length}",
            payload.length < 55_000
        )
        // Code anchors from every era still present after the pass.
        assertTrue(payload.contains("getTimezoneOffset"))
        assertTrue(payload.contains("getImageData"))
        assertTrue(payload.contains("readPixels"))
        assertTrue(payload.contains("getChannelData"))
        assertTrue(payload.contains("RTCPeerConnection"))
        assertTrue(payload.contains("userAgentData"))
        assertTrue(payload.contains("Asia/Tokyo"))
        // Idempotent: a second pass changes nothing.
        assertEquals(payload, FingerprintScript.stripPayloadComments(payload))
    }
}
