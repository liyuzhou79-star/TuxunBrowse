package com.tuxunbrowse.android

import com.tuxunbrowse.android.data.SearchEngine
import com.tuxunbrowse.android.data.isUrlLikeInput
import com.tuxunbrowse.android.data.resolveInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Search and home rescan (v0.246.0). Three pins from the audit:
 *
 * 1. The localhost host check was a bare prefix match, so any
 *    spaceless input that merely STARTS with "localhost" — a
 *    search phrase like "localhost打不开", or a word like
 *    "localhosts" — was navigated to a nonsense host instead of
 *    being searched. The host test is now shared between
 *    resolveInput and isUrlLikeInput and only accepts
 *    "localhost" itself or "localhost" plus a delimiter.
 * 2. The four built-in engines' query encoding (URLEncoder,
 *    UTF-8) is pinned on special characters, so a template or
 *    encoding change cannot silently corrupt searches.
 * 3. The user's standing rule — address-bar and home suggestions
 *    are bookmarks only, history never mixes in — is enforced at
 *    the two production matchSuggestions call sites by passing
 *    an empty history list. That was convention only; this test
 *    pins the call sites' shape in source so a future edit
 *    cannot quietly feed history back in.
 */
class SearchAndHomeRescanTest {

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

    @Test
    fun localhostPrefixPhrasesAreSearchesNotHosts() {
        // A Chinese search phrase that starts with the word
        // localhost: words to search for, not the local host.
        assertEquals(
            "https://www.baidu.com/s?wd=localhost%E6%89%93%E4%B8%8D%E5%BC%80",
            resolveInput("localhost打不开")
        )
        assertFalse(isUrlLikeInput("localhost打不开"))
        // A longer word with the same prefix is a search too.
        assertEquals(
            "https://www.baidu.com/s?wd=localhosts",
            resolveInput("localhosts")
        )
        assertFalse(isUrlLikeInput("localhosts"))
    }

    @Test
    fun localhostHostFormsStillNavigate() {
        assertEquals("https://localhost", resolveInput("localhost"))
        assertEquals(
            "https://localhost:8080/x",
            resolveInput("localhost:8080/x")
        )
        assertEquals(
            "https://localhost/path",
            resolveInput("localhost/path")
        )
        assertEquals(
            "https://localhost?q=1",
            resolveInput("localhost?q=1")
        )
        // The check is case-insensitive, like the scheme check.
        assertEquals("https://LOCALHOST", resolveInput("LOCALHOST"))
        assertTrue(isUrlLikeInput("localhost"))
        assertTrue(isUrlLikeInput("localhost:8080/x"))
        assertTrue(isUrlLikeInput("localhost/path"))
        // The trailing-dot form still arrives via the dot rule,
        // untouched by the narrowed localhost check.
        assertEquals("https://localhost.", resolveInput("localhost."))
        assertTrue(isUrlLikeInput("localhost."))
    }

    @Test
    fun searchQueryEncodingIsPinned() {
        // &, # and + must be encoded or they would corrupt the
        // query string; the space becomes '+'.
        assertEquals(
            "https://www.baidu.com/s?wd=a%26b%23c%2Bd+e",
            SearchEngine.BAIDU.searchUrl("a&b#c+d e")
        )
        // A literal percent must not survive to be re-read as an
        // escape by the receiving engine.
        assertEquals(
            "https://www.bing.com/search?q=100%25",
            SearchEngine.BING.searchUrl("100%")
        )
        // Chinese goes out as UTF-8 percent-encoding.
        assertEquals(
            "https://www.google.com/search?q=%E5%A4%A9%E6%B0%94",
            SearchEngine.GOOGLE.searchUrl("天气")
        )
    }

    @Test
    fun productionSuggestionCallSitesPassBookmarksOnly() {
        val src = browserAppSource()
        // Exactly two production call sites exist (home page and
        // browser shell); the fingerprint shell has none.
        assertEquals(2, Regex("matchSuggestions\\(").findAll(src).count())
        // Both pass the bookmark list and an EMPTY history list:
        // history staying out of suggestions is the user's rule,
        // not an accident of the current call shape.
        val calls = Regex(
            "matchSuggestions\\(\\w+, bookmarks, emptyList\\(\\)\\)"
        ).findAll(src).count()
        assertEquals(2, calls)
    }

    @Test
    fun suggestionSurfaceIsDocumentedAsLocalOnly() {
        val src = browserAppSource()
        // Round-two privacy rescan (v0.286.0): the highlight
        // helper's KDoc used to list "online suggestion rows"
        // among the row kinds it serves. No such row kind exists
        // — the rows are bookmark rows, the paste row and the
        // search tail, all computed on-device — and in this
        // surface a comment claiming an online row invites a
        // future reader to go looking for (or worse, to build)
        // an outbound suggestion path. The claim stays out.
        assertFalse(src.contains("online suggestion rows"))
        // The highlight helper itself serves exactly the local
        // rows: one definition plus six call sites (bookmark
        // title/URL and the search tail, on both surfaces).
        assertEquals(
            7, Regex("highlightMatchedText\\(").findAll(src).count()
        )
    }
}
