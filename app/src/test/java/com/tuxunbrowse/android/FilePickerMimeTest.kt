package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.normalizePickerMime
import com.tuxunbrowse.android.engine.normalizePickerMimeTypes
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The page-supplied file-picker accept hint is not always a MIME type
 * the system document picker can launch with (v0.133.0): extensions
 * and comma lists must fall back to the pick-anything type instead of
 * making the picker fail to open and the upload look cancelled.
 */
class FilePickerMimeTest {

    @Test
    fun validMimeTypesPassThrough() {
        assertEquals("image/png", normalizePickerMime("image/png"))
        assertEquals("image/*", normalizePickerMime("image/*"))
        assertEquals("application/pdf", normalizePickerMime("application/pdf"))
        assertEquals("*/*", normalizePickerMime("*/*"))
    }

    @Test
    fun surroundingWhitespaceIsTrimmed() {
        assertEquals("image/png", normalizePickerMime("  image/png  "))
    }

    @Test
    fun extensionsAndListsFallBackToAnyType() {
        assertEquals("*/*", normalizePickerMime(".pdf"))
        assertEquals("*/*", normalizePickerMime(".jpg,.png"))
        assertEquals("*/*", normalizePickerMime("image/*,video/*"))
    }

    @Test
    fun blankAndMalformedHintsFallBackToAnyType() {
        assertEquals("*/*", normalizePickerMime(null))
        assertEquals("*/*", normalizePickerMime(""))
        assertEquals("*/*", normalizePickerMime("   "))
        assertEquals("*/*", normalizePickerMime("image"))
        assertEquals("*/*", normalizePickerMime("/png"))
        assertEquals("*/*", normalizePickerMime("image/"))
        assertEquals("*/*", normalizePickerMime("image / png"))
    }

    // The whole accept set, not just its first entry (v0.264.0):
    // the picker contract takes an array of types, so every type a
    // page declares must reach it.

    @Test
    fun pickerTypesKeepEveryDeclaredEntry() {
        assertEquals(
            listOf("image/*", "video/*"),
            normalizePickerMimeTypes(listOf("image/*", "video/*"))
        )
    }

    @Test
    fun pickerTypesSplitCommaJoinedEntries() {
        assertEquals(
            listOf("image/*", "video/*"),
            normalizePickerMimeTypes(listOf("image/*,video/*"))
        )
        assertEquals(
            listOf("image/*", "application/pdf", "text/plain"),
            normalizePickerMimeTypes(listOf("image/*", "application/pdf,text/plain"))
        )
    }

    @Test
    fun pickerTypesMapExtensionsThroughTheResolver() {
        val resolver: (String) -> String? = {
            if (it == "pdf") "application/pdf" else null
        }
        assertEquals(
            listOf("application/pdf"),
            normalizePickerMimeTypes(listOf(".pdf"), resolver)
        )
        assertEquals(
            listOf("image/*", "application/pdf"),
            normalizePickerMimeTypes(listOf("image/*,.pdf"), resolver)
        )
    }

    @Test
    fun pickerTypesDropUnresolvableExtensionsWhenAMimeSurvives() {
        assertEquals(
            listOf("image/*"),
            normalizePickerMimeTypes(listOf(".xyz", "image/*"))
        )
    }

    @Test
    fun pickerTypesFallBackToAnyWhenNothingUsable() {
        assertEquals(listOf("*/*"), normalizePickerMimeTypes(null))
        assertEquals(listOf("*/*"), normalizePickerMimeTypes(emptyList()))
        assertEquals(listOf("*/*"), normalizePickerMimeTypes(listOf(".xyz")))
        assertEquals(listOf("*/*"), normalizePickerMimeTypes(listOf("  ", "")))
    }

    @Test
    fun pickerTypesCollapseToAnyWhenStarDeclared() {
        assertEquals(
            listOf("*/*"),
            normalizePickerMimeTypes(listOf("image/*", "*/*"))
        )
    }

    @Test
    fun pickerTypesDedupeKeepingOrder() {
        assertEquals(
            listOf("video/*", "image/*"),
            normalizePickerMimeTypes(listOf("video/*", "image/*", "video/*"))
        )
    }
}
