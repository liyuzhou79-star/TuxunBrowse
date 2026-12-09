package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Inflater

/**
 * Launcher-icon pins from v0.219.0, when the user-picked final
 * artwork (geometric two-tone: violet + electric blue browser
 * window frame with fingerprint arcs) replaced the placeholder
 * line-drawn globe vector.
 *
 * v0.291.0 replaced that artwork with the icon the user picked
 * on 2026-12-09 from eight candidates (no. 1: deep-blue globe
 * fingerprint with a compass needle). The old artwork was
 * nearly full-bleed, so on the home screen it looked oversized;
 * the new one keeps the white fingerprint symbol inside the
 * central 66dp safe zone of the 108dp foreground canvas (see
 * foregroundSymbolStaysInsideTheSafeZone), and the background
 * is the artwork's own sampled ground (#022659, median-sampled
 * from the new artwork) instead of the old violet (#4001A6).
 *
 * 1. The adaptive icons keep their two-layer shape: the sampled
 *    artwork ground colour as background, per-density bitmap
 *    foregrounds as foreground. The placeholder vector must not
 *    come back — a full-colour bitmap cannot be a tinted vector,
 *    and the home brand block was built around that vector.
 * 2. The background colour stays the artwork's own ground
 *    (#022659, median-sampled from the no. 1 artwork), so the
 *    foreground bitmap's ground and the adaptive background are
 *    indistinguishable where a launcher mask reveals the layer
 *    beneath.
 * 3. In-app display of the icon uses the drawable-nodpi bitmap
 *    copy (R.drawable.app_icon). painterResource on
 *    R.mipmap.ic_launcher resolves to the adaptive-icon XML,
 *    which painterResource cannot load — it crashes the first
 *    frame on Android 8+ (standing lesson, AGENTS.md).
 */
class LauncherIconTest {

    private fun locate(rel: String): File {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val direct = File(dir, rel)
            if (direct.isFile) return direct
            val inApp = File(dir, "app/$rel")
            if (inApp.isFile) return inApp
            dir = dir.parentFile
        }
        error("$rel not found from ${System.getProperty("user.dir")}")
    }

    private fun exists(rel: String): Boolean = try {
        locate(rel); true
    } catch (e: IllegalStateException) {
        false
    }

    /**
     * Minimal PNG reader (8-bit, non-interlaced, colour types 0/2/6).
     * No java.awt / javax.imageio: the unit-test compile classpath
     * does not expose them (v0.291.0 first CI round red on the
     * ImageIO import), so pixels are decoded here with
     * java.util.zip.Inflater plus the standard unfiltering.
     */
    private class PngPixels(val width: Int, val height: Int, val rgba: IntArray) {
        fun alpha(x: Int, y: Int): Int = (rgba[y * width + x] ushr 24) and 0xFF
        fun rgb(x: Int, y: Int): Int = rgba[y * width + x] and 0xFFFFFF
    }

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = kotlin.math.abs(p - a)
        val pb = kotlin.math.abs(p - b)
        val pc = kotlin.math.abs(p - c)
        return if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
    }

    private fun readPng(file: File): PngPixels {
        val bytes = file.readBytes()
        require(bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) {
            "${file.name} is not a PNG"
        }
        fun u32At(pos: Int): Int =
            ((bytes[pos].toInt() and 0xFF) shl 24) or
                ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
        var width = 0
        var height = 0
        var bitDepth = 0
        var colorType = 0
        val idat = ByteArrayOutputStream()
        var pos = 8
        while (pos + 8 <= bytes.size) {
            val len = u32At(pos)
            val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
            when (type) {
                "IHDR" -> {
                    width = u32At(pos + 8)
                    height = u32At(pos + 12)
                    bitDepth = bytes[pos + 16].toInt() and 0xFF
                    colorType = bytes[pos + 17].toInt() and 0xFF
                    require((bytes[pos + 20].toInt() and 0xFF) == 0) {
                        "${file.name} must not be interlaced"
                    }
                }
                "IDAT" -> idat.write(bytes, pos + 8, len)
                "IEND" -> break
            }
            pos += 12 + len
        }
        require(bitDepth == 8) { "${file.name} must be 8-bit, was $bitDepth" }
        val channels = when (colorType) {
            6 -> 4
            2 -> 3
            0 -> 1
            else -> error("${file.name} has unsupported colour type $colorType")
        }
        val inflater = Inflater()
        inflater.setInput(idat.toByteArray())
        val stride = width * channels
        val raw = ByteArray((stride + 1) * height)
        var produced = 0
        while (!inflater.finished() && produced < raw.size) {
            val n = inflater.inflate(raw, produced, raw.size - produced)
            if (n <= 0) break
            produced += n
        }
        inflater.end()
        require(produced == raw.size) { "${file.name} did not inflate fully" }
        val rgba = IntArray(width * height)
        val prev = ByteArray(stride)
        var srcPos = 0
        for (y in 0 until height) {
            val filter = raw[srcPos].toInt() and 0xFF
            srcPos++
            val row = raw.copyOfRange(srcPos, srcPos + stride)
            srcPos += stride
            for (i in row.indices) {
                val a = if (i >= channels) row[i - channels].toInt() and 0xFF else 0
                val b = prev[i].toInt() and 0xFF
                val c = if (i >= channels) prev[i - channels].toInt() and 0xFF else 0
                val v = row[i].toInt() and 0xFF
                row[i] = when (filter) {
                    0 -> v
                    1 -> v + a
                    2 -> v + b
                    3 -> v + (a + b) / 2
                    4 -> v + paeth(a, b, c)
                    else -> error("${file.name} has bad filter $filter")
                }.toByte()
            }
            row.copyInto(prev)
            for (x in 0 until width) {
                val o = x * channels
                val r = row[o].toInt() and 0xFF
                val g = if (channels >= 3) row[o + 1].toInt() and 0xFF else r
                val bl = if (channels >= 3) row[o + 2].toInt() and 0xFF else r
                val al = if (channels == 4) row[o + 3].toInt() and 0xFF else 255
                rgba[y * width + x] = (al shl 24) or (r shl 16) or (g shl 8) or bl
            }
        }
        return PngPixels(width, height, rgba)
    }

    /** Opaque-pixel bounding box of a foreground PNG, in pixels. */
    private fun opaqueBox(image: PngPixels): IntArray {
        var minX = image.width
        var minY = image.height
        var maxX = -1
        var maxY = -1
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                if (image.alpha(x, y) > 127) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        return intArrayOf(minX, minY, maxX, maxY)
    }

    @Test
    fun adaptiveIconsUseColourBackgroundAndBitmapForeground() {
        for (name in listOf("ic_launcher.xml", "ic_launcher_round.xml")) {
            val text = locate("src/main/res/mipmap-anydpi-v26/$name").readText()
            assertTrue(
                "$name must keep the colour background layer",
                text.contains("@color/ic_launcher_background")
            )
            assertTrue(
                "$name must use the bitmap foreground",
                text.contains("@mipmap/ic_launcher_foreground")
            )
            assertFalse(
                "$name must not reference the deleted vector",
                text.contains("@drawable/ic_launcher_foreground")
            )
        }
    }

    @Test
    fun backgroundColourIsTheArtworkGround() {
        val colors = locate("src/main/res/values/colors.xml").readText()
        assertTrue(
            "ic_launcher_background must stay the sampled artwork ground",
            colors.contains(
                "<color name=\"ic_launcher_background\">#022659</color>"
            )
        )
    }

    @Test
    fun foregroundSymbolStaysInsideTheSafeZone() {
        // v0.291.0: the old artwork was nearly full-bleed and looked
        // oversized on the home screen. The white fingerprint symbol
        // must sit inside the central 66dp safe zone of the 108dp
        // foreground canvas (61.1%), with even transparent margins
        // around it, at every density. 1px tolerance covers the
        // Lanczos resample rounding at the alpha edge.
        for ((dens, canvas) in listOf(
            "mdpi" to 108, "hdpi" to 162, "xhdpi" to 216,
            "xxhdpi" to 324, "xxxhdpi" to 432
        )) {
            val image = readPng(
                locate("src/main/res/mipmap-$dens/ic_launcher_foreground.png")
            )
            assertEquals(
                "mipmap-$dens foreground must be a 108dp canvas",
                canvas, image.width
            )
            assertEquals(
                "mipmap-$dens foreground must be a 108dp canvas",
                canvas, image.height
            )
            val box = opaqueBox(image)
            val expectedLong = Math.round(canvas * 66f / 108f)
            val longSide = maxOf(
                box[2] - box[0] + 1, box[3] - box[1] + 1
            )
            assertTrue(
                "mipmap-$dens symbol long side $longSide px must be " +
                    "66dp ($expectedLong px) within 1px",
                kotlin.math.abs(longSide - expectedLong) <= 1
            )
            assertTrue(
                "mipmap-$dens symbol must be horizontally centred",
                kotlin.math.abs(box[0] - (canvas - 1 - box[2])) <= 1
            )
            assertTrue(
                "mipmap-$dens symbol must be vertically centred",
                kotlin.math.abs(box[1] - (canvas - 1 - box[3])) <= 1
            )
        }
    }

    @Test
    fun inAppCopyMatchesTheForegroundSymbol() {
        // v0.291.0: the in-app bitmap copy shows the same icon as
        // the launcher — solid sampled ground with the white symbol
        // at the same 66dp safe-zone scale (512px canvas -> 313px).
        val image = readPng(
            locate("src/main/res/drawable-nodpi/app_icon.png")
        )
        assertEquals(512, image.width)
        assertEquals(512, image.height)
        // corners are bare background: the sampled ground #022659.
        val ground = 0x022659
        for ((x, y) in listOf(0 to 0, 511 to 0, 0 to 511, 511 to 511)) {
            assertEquals("app_icon corner must be the sampled ground", ground, image.rgb(x, y))
        }
        var minX = image.width
        var minY = image.height
        var maxX = -1
        var maxY = -1
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val rgb = image.rgb(x, y)
                val r = rgb ushr 16
                val g = (rgb ushr 8) and 0xFF
                val b = rgb and 0xFF
                if (r > 200 && g > 200 && b > 200) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        val longSide = maxOf(maxX - minX + 1, maxY - minY + 1)
        assertTrue(
            "app_icon symbol long side $longSide px must be 313px within 2px",
            kotlin.math.abs(longSide - 313) <= 2
        )
        assertTrue(
            "app_icon symbol must be horizontally centred",
            kotlin.math.abs(minX - (511 - maxX)) <= 2
        )
        assertTrue(
            "app_icon symbol must be vertically centred",
            kotlin.math.abs(minY - (511 - maxY)) <= 2
        )
    }

    @Test
    fun foregroundBitmapsExistAtAllDensitiesAndPlaceholderIsGone() {
        for (dens in listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")) {
            assertTrue(
                "mipmap-$dens foreground bitmap missing",
                exists("src/main/res/mipmap-$dens/ic_launcher_foreground.png")
            )
        }
        assertFalse(
            "the placeholder vector must not come back",
            exists("src/main/res/drawable/ic_launcher_foreground.xml")
        )
    }

    @Test
    fun inAppDisplayUsesTheNodpiBitmapCopy() {
        assertTrue(
            "drawable-nodpi bitmap copy missing",
            exists("src/main/res/drawable-nodpi/app_icon.png")
        )
        val shell = locate(
            "src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
        ).readText()
        assertTrue(
            "the home brand block must render the bitmap copy",
            shell.contains("R.drawable.app_icon")
        )
        assertFalse(
            "in-app code must never load the adaptive XML as a painter",
            shell.contains("R.mipmap.ic_launcher")
        )
        assertFalse(
            "the deleted vector must not be referenced",
            shell.contains("ic_launcher_foreground")
        )
    }
}
