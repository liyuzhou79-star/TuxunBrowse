package com.tuxunbrowse.android

import com.tuxunbrowse.android.data.MAX_IMPORT_ENTRIES
import com.tuxunbrowse.android.data.bookmarksFromHtml
import com.tuxunbrowse.android.data.bookmarksFromJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bookmark import interoperability with the files other browsers
 * actually write (v0.271.0 audit).
 *
 * The HTML half pins the finding that sat behind this file:
 * Chrome and Firefox exports put ADD_DATE and an ICON data URI
 * after the HREF, and a small favicon's base64 alone routinely
 * runs past a thousand characters. The tokenizer's post-HREF
 * stretch was a flat 512-char cap, so every such entry failed
 * to match at all — it was neither imported nor counted as
 * skipped, and the import report understated the loss. The
 * stretch is quote-aware now; these samples are the real export
 * shapes, with icon payloads well past the old cap.
 *
 * The JSON half pins the matching honesty fix: rows the JSON
 * parser drops (bad scheme, blank address, not an object, past
 * the entry cap) are counted, the same contract the HTML path
 * already had, instead of being silently swallowed.
 */
class BookmarkImportInteropTest {

    // ~1.6k characters of base64-shaped payload, the size class
    // of a real 16x16 favicon data URI.
    private val iconData =
        "data:image/png;base64," + "A".repeat(1600)

    @Test
    fun chromeExportWithLongIconDataStillImports() {
        val html = """
            <!DOCTYPE NETSCAPE-Bookmark-file-1>
            <META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">
            <TITLE>Bookmarks</TITLE>
            <H1>Bookmarks</H1>
            <DL><p>
                <DT><H3 ADD_DATE="1700000000" LAST_MODIFIED="1700000100" PERSONAL_TOOLBAR_FOLDER="true">Bookmarks bar</H3>
                <DL><p>
                    <DT><A HREF="https://big.example.com/" ADD_DATE="1700000001" ICON="$iconData">BigIcon</A>
                    <DT><A HREF="https://plain.example.com/" ADD_DATE="1700000002">Plain</A>
                </DL><p>
            </DL><p>
        """.trimIndent()
        val (list, skipped) = bookmarksFromHtml(html)
        assertEquals(0, skipped)
        assertEquals(2, list.size)
        assertEquals("https://big.example.com/", list[0].url)
        assertEquals("BigIcon", list[0].title)
        assertEquals("Bookmarks bar", list[0].folder)
        assertEquals("Bookmarks bar", list[1].folder)
    }

    @Test
    fun firefoxExportWithIconUriAndLongIconStillImports() {
        val html = """
            <!DOCTYPE NETSCAPE-Bookmark-file-1>
            <DL><p>
                <DT><A HREF="https://ff.example.com/" ADD_DATE="1700000001" LAST_MODIFIED="1700000101" ICON_URI="https://ff.example.com/favicon.ico" ICON="$iconData">FF</A>
            </DL><p>
        """.trimIndent()
        val (list, skipped) = bookmarksFromHtml(html)
        assertEquals(0, skipped)
        assertEquals(1, list.size)
        assertEquals("https://ff.example.com/", list[0].url)
    }

    @Test
    fun longIconEntryWithBadSchemeCountsAsSkipped() {
        // Now that the token matches, the scheme filter sees the
        // entry and the skip is reported instead of vanishing.
        val html = """
            <DL><p>
                <DT><A HREF="file:///etc/passwd" ADD_DATE="1700000001" ICON="$iconData">Local</A>
                <DT><A HREF="javascript:alert(1)" ADD_DATE="1700000002" ICON="$iconData">Script</A>
            </DL><p>
        """.trimIndent()
        val (list, skipped) = bookmarksFromHtml(html)
        assertTrue(list.isEmpty())
        assertEquals(2, skipped)
    }

    @Test
    fun jsonImportCountsDroppedRows() {
        val raw = """
            {"app":"TuxunBrowse","type":"bookmarks","items":[
              {"title":"好站","url":"https://ok.example"},
              {"title":"脚本","url":"javascript:alert(1)"},
              {"title":"本地","url":"file:///etc/passwd"},
              {"title":"空址","url":""},
              {"title":"无址"},
              42
            ]}
        """.trimIndent()
        val (list, dropped) = bookmarksFromJson(raw)
        assertEquals(1, list.size)
        assertEquals("https://ok.example", list[0].url)
        assertEquals(5, dropped)
    }

    @Test
    fun jsonImportCountsRowsPastTheEntryCap() {
        val raw = buildString {
            append("[")
            for (i in 1..(MAX_IMPORT_ENTRIES + 3)) {
                if (i > 1) append(",")
                append("""{"title":"t$i","url":"https://e$i.example"}""")
            }
            append("]")
        }
        val (list, dropped) = bookmarksFromJson(raw)
        assertEquals(MAX_IMPORT_ENTRIES, list.size)
        assertEquals(3, dropped)
    }

    @Test
    fun jsonImportOfCleanFileDropsNothing() {
        val (list, dropped) = bookmarksFromJson(
            """[{"title":"甲","url":"https://a.example"}]"""
        )
        assertEquals(1, list.size)
        assertEquals(0, dropped)
    }
}
