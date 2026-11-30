package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.AdBlocker
import com.tuxunbrowse.android.engine.SortedHostIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sorted-host index behind the v0.231.0 blocklist load
 * rework: the shipped assets are sorted text, the runtime builds
 * a line-offset index over the bytes instead of a HashSet, and
 * lookups binary-search it. These tests pin the index answering
 * exactly like the set-based matcher it replaced — over
 * synthetic data (ordering edge cases) and over the shipped
 * lists themselves (full enumeration), plus the sorted-asset
 * format promise the loader relies on.
 */
class SortedHostIndexTest {

    @Test
    fun emptyIndexContainsNothing() {
        val index = SortedHostIndex.fromBytes(ByteArray(0))
        assertEquals(0, index.size)
        assertFalse(index.contains("doubleclick.net"))
        assertFalse(index.contains(""))
    }

    @Test
    fun fromLinesSortsAndDedupes() {
        val index = SortedHostIndex.fromLines(
            listOf("b.example", "a.example", "b.example", " ", "c.example")
        )
        assertEquals(3, index.size)
        assertEquals("a.example", index.hostAt(0))
        assertEquals("b.example", index.hostAt(1))
        assertEquals("c.example", index.hostAt(2))
        assertTrue(index.contains("a.example"))
        assertTrue(index.contains("b.example"))
        assertTrue(index.contains("c.example"))
    }

    @Test
    fun binarySearchBoundaries() {
        val hosts = (0 until 500).map { "h%03d.example".format(it) }
        val index = SortedHostIndex.fromLines(hosts.shuffled())
        assertEquals(500, index.size)
        // First, last and middle entries are found.
        assertTrue(index.contains("h000.example"))
        assertTrue(index.contains("h499.example"))
        assertTrue(index.contains("h250.example"))
        // Near misses on both sides of real entries are not.
        assertFalse(index.contains("h000.example.evil"))
        assertFalse(index.contains("g999.example"))
        assertFalse(index.contains("h500.example"))
        assertFalse(index.contains("i000.example"))
        assertFalse(index.contains("h25.example"))
    }

    @Test
    fun shippedAssetsAreSorted() {
        // The loader's format promise: the build emits the
        // assets sorted, so the byte index is a valid binary
        // search table. If a future list rebuild forgets to
        // sort, this fails before the matcher can go quietly
        // wrong on device.
        for (asset in listOf(
            AdBlocker.STANDARD_ASSET, AdBlocker.STRICT_ASSET
        )) {
            val lines = BlocklistTestData.assetLines(asset)
            assertEquals(
                "$asset must ship sorted", lines.sorted(), lines
            )
            assertEquals(
                "$asset must not repeat a host",
                lines.size, lines.toSet().size
            )
        }
    }

    @Test
    fun indexOverShippedBytesMatchesTheLineSet() {
        for (asset in listOf(
            AdBlocker.STANDARD_ASSET, AdBlocker.STRICT_ASSET
        )) {
            val lines = BlocklistTestData.assetLines(asset)
            val index = SortedHostIndex.fromBytes(
                BlocklistTestData.assetBytes(asset)
            )
            assertEquals(lines.size, index.size)
            // Full enumeration: the index's lines are exactly
            // the asset's lines, in order.
            for (i in lines.indices) {
                assertEquals(lines[i], index.hostAt(i))
            }
            // And membership agrees on every line.
            for (line in lines) {
                assertTrue("$asset: $line", index.contains(line))
            }
        }
    }

    @Test
    fun indexMatcherAgreesWithTheSetMatcher() {
        val standardLines =
            BlocklistTestData.assetLines(AdBlocker.STANDARD_ASSET)
        val strictLines =
            BlocklistTestData.assetLines(AdBlocker.STRICT_ASSET)
        val supplement = AdBlocker.supplementHostList.toSet()
        val standardSet = standardLines.toSet() + supplement
        val strictSet = strictLines.toSet()
        val standardIndex = SortedHostIndex.fromBytes(
            BlocklistTestData.assetBytes(AdBlocker.STANDARD_ASSET)
        )
        val strictIndex = SortedHostIndex.fromBytes(
            BlocklistTestData.assetBytes(AdBlocker.STRICT_ASSET)
        )
        val probes = listOf(
            // Supplement picks.
            "tanx.com", "static.hotjar.com", "ad.huawei.com",
            // Listed hosts and their subdomains.
            "doubleclick.net", "www.doubleclick.net",
            "pagead2.googlesyndication.com",
            // Strict-only and the deliberate keeps.
            "analytics.pinterest.com", "hotjar.com",
            "insights.hotjar.com", "adservice.google.com",
            // Lookalikes and plain sites.
            "notdoubleclick.net", "doubleclick.net.evil.example",
            "example.com", "www.wikipedia.org",
            // Normalisation shapes.
            "DoubleClick.NET", "doubleclick.net.", ""
        )
        for (host in probes) {
            for (strict in listOf(false, true)) {
                assertEquals(
                    "host=$host strict=$strict",
                    AdBlocker.isBlockedIn(
                        host, standardSet, strictSet, strict
                    ),
                    AdBlocker.isBlockedInIndex(
                        host, standardIndex, supplement,
                        strictIndex, strict
                    )
                )
            }
        }
    }
}
