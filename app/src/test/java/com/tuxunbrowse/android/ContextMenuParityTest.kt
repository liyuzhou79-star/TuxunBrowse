package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Context-menu and selection parity pins (v0.258.0).
 *
 * 1. The WebView long-press listener used to consume only the
 *    image / linked-image / link hit types. Phone, email and geo
 *    hits fell through unconsumed — and being anchor-type hits
 *    they start no platform text selection either, so a
 *    long-press on a phone number, an email address or a map
 *    link in a WebView tab was silently dead, while the Gecko
 *    side showed the combined menu for the same links (its
 *    ContextElement carries the full href). All six hit types
 *    are now routed into the one combined menu; tel:/mailto:
 *    are rebuilt from HitTestResult's bare payload so the shown
 *    and copied value matches the Gecko side's full href, and
 *    the geo payload passes through as handed over.
 *
 * 2. The combined menu's non-http(s) shape is what makes that
 *    routing honest: open-in-new-tab and share are gated on the
 *    target actually being a web address, copy is always
 *    offered, and the not-openable note says why.
 *
 * 3. The Gecko side of the parity claim: onContextMenu still
 *    feeds the same combined menu (link and/or image, with a
 *    bare video/audio element presented through the link side).
 */
class ContextMenuParityTest {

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

    private fun longPressListenerRegion(): String {
        val src = tabControllerSource()
        val start = src.indexOf("view.setOnLongClickListener")
        val end = src.indexOf("view.webViewClient", start)
        assertTrue("long-press listener not found", start >= 0)
        assertTrue("listener region end not found", end > start)
        return src.substring(start, end)
    }

    @Test
    fun webViewLongPressRoutesAllSixHitTypesIntoTheMenu() {
        val region = longPressListenerRegion()
        for (type in listOf(
            "IMAGE_TYPE", "SRC_IMAGE_ANCHOR_TYPE", "SRC_ANCHOR_TYPE",
            "PHONE_TYPE", "EMAIL_TYPE", "GEO_TYPE"
        )) {
            assertTrue(
                "long-press listener must consume HitTestResult.$type",
                region.contains("HitTestResult.$type")
            )
        }
        // tel:/mailto: are rebuilt from the bare payload so the
        // menu shows and copies the full href, exactly like the
        // Gecko side's linkUri.
        assertTrue(
            region.contains("onPageContextMenu(\"tel:\$extra\", null)")
        )
        assertTrue(
            region.contains("onPageContextMenu(\"mailto:\$extra\", null)")
        )
        // The plain-text fall-through must stay unconsumed: the
        // platform text-selection action mode depends on it.
        assertTrue(region.contains("else -> false"))
    }

    @Test
    fun nonHttpMenuShapeStaysHonest() {
        val src = browserAppSource()
        val start = src.indexOf("val ctxMenu = pageContextMenu")
        val end = src.indexOf("val selMenu = geckoSelectionMenu", start)
        assertTrue("context menu block not found", start >= 0)
        assertTrue("context menu block end not found", end > start)
        val menu = src.substring(start, end)
        // The not-openable note is the one honest sentence a
        // tel:/mailto:/geo: target gets next to copy.
        assertEquals(
            1,
            menu.split("这个链接不是普通网页地址，不能在新标签页打开，只能复制。").size - 1
        )
        // Copy is offered for link and image alike; open and
        // share stay gated on a real web address.
        assertTrue(menu.contains("Text(\"复制链接\")"))
        assertTrue(menu.contains("Text(\"复制图片地址\")"))
        assertTrue(menu.contains("linkOpenable"))
        assertTrue(menu.contains("imageOpenable"))
    }

    @Test
    fun geckoContextMenuStillFeedsTheSameCombinedMenu() {
        val src = tabControllerSource()
        val start = src.indexOf("override fun onContextMenu(")
        assertTrue("Gecko onContextMenu not found", start >= 0)
        val region = src.substring(start, start + 3000)
        assertTrue(
            region.contains("onPageContextMenu(effectiveLink, image)")
        )
        // A bare video/audio element is presented through the
        // link side rather than mislabelled as an image.
        assertTrue(region.contains("mediaAsLink"))
    }
}
