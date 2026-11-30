package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.AdBlocker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shipped blocklist assets (v0.229.0): the STANDARD file is
 * the converted union of HaGeZi Multi PRO, OISD Big and anti-AD;
 * the STRICT file carries the EasyList + EasyPrivacy hosts the
 * standard union does not already cover. These tests pin the
 * conversion's promises: sorted duplicate-free plain domains, the
 * v0.94.0 false-positive-review exceptions staying reachable, the
 * hand-reviewed supplement staying disjoint from the assets, and
 * lookups over the full ~390k-host set staying in the same cost
 * order as the old 318-entry list (suffix walk against a set —
 * the list is never scanned).
 */
class BlocklistAssetTest {

    private val standardLines: List<String> by lazy {
        BlocklistTestData.assetLines(AdBlocker.STANDARD_ASSET)
    }
    private val strictLines: List<String> by lazy {
        BlocklistTestData.assetLines(AdBlocker.STRICT_ASSET)
    }
    private val standardSet: Set<String> by lazy { standardLines.toSet() }
    private val strictSet: Set<String> by lazy { strictLines.toSet() }
    private val fullStandard: Set<String> by lazy {
        standardSet + AdBlocker.supplementHostList
    }

    @Test
    fun assetsAreSortedUniqueAndFullSized() {
        assertEquals(standardLines.sorted(), standardLines)
        assertEquals(strictLines.sorted(), strictLines)
        assertEquals(standardLines.size, standardSet.size)
        assertEquals(strictLines.size, strictSet.size)
        // The 2026-11-30 snapshot: 386,889 standard + 5,218 strict
        // entries after suffix minimisation. Ranges, not exact
        // counts, so a future list refresh does not fail spuriously
        // — but a truncated or wrong file fails loudly.
        assertTrue(
            "standard asset size ${standardLines.size}",
            standardLines.size in 300_000..450_000
        )
        assertTrue(
            "strict asset size ${strictLines.size}",
            strictLines.size in 3_000..12_000
        )
    }

    @Test
    fun withdrawnVendorHostsStayReachable() {
        // v0.94.0 false-positive review, carried into the public
        // lists' conversion: these vendors' apex domains and
        // customer-app subdomains host their own customer apps —
        // suffix matching must never take them down, even though
        // the upstream lists name some of them individually.
        val withdrawn = listOf(
            "hotjar.com", "logrocket.com", "smartlook.com",
            "mixpanel.com", "amplitude.com", "segment.com",
            "pendo.io", "woopra.com", "chartbeat.com",
            "parsely.com", "statcounter.com", "histats.com",
            "clicky.com", "heap.io", "uxcam.com",
            "quantummetric.com", "gosquared.com",
            "app.logrocket.com", "app.segment.com", "app.pendo.io",
            "insights.hotjar.com", "manager.smartlook.com",
            "my.statcounter.com", "secure.statcounter.com"
        )
        for (host in withdrawn) {
            assertFalse(
                "withdrawn host blocked: $host",
                AdBlocker.isBlockedIn(
                    host, fullStandard, strictSet, strict = true
                )
            )
        }
        // ...while dedicated collection endpoints the lists name
        // individually keep blocking, exactly as the review kept
        // static.hotjar.com & co. as operative entries.
        assertTrue(
            AdBlocker.isBlockedIn(
                "api.mixpanel.com", fullStandard, strictSet,
                strict = false
            )
        )
        assertTrue(
            AdBlocker.isBlockedIn(
                "cdn.logrocket.io", fullStandard, strictSet,
                strict = false
            )
        )
        assertTrue(
            AdBlocker.isBlockedIn(
                "c.statcounter.com", fullStandard, strictSet,
                strict = false
            )
        )
    }

    @Test
    fun supplementIsDisjointFromTheStandardAsset() {
        // The supplement merges into the STANDARD set, so it only
        // earns its place if the standard asset does not already
        // cover it; a covered entry would be dead weight (and a
        // sign the conversion drifted). Coverage by the STRICT
        // asset does not count against it — three entries
        // (tanx.com, mmstat.com, atanx.alimama.com) are also named
        // by EasyList and simply end up covered at both levels.
        assertEquals(40, AdBlocker.supplementHostList.size)
        assertEquals(
            AdBlocker.supplementHostList.size,
            AdBlocker.supplementHostList.toSet().size
        )
        for (host in AdBlocker.supplementHostList) {
            assertFalse(
                "supplement host already covered by standard asset: $host",
                AdBlocker.isBlockedIn(
                    host, standardSet, strictSet, strict = false
                )
            )
            assertTrue(
                "supplement host not blocked in full config: $host",
                AdBlocker.isBlockedIn(
                    host, fullStandard, strictSet, strict = false
                )
            )
        }
    }

    @Test
    fun tierBoundaryExemplars() {
        // A strict-only host from EasyPrivacy: invisible at
        // STANDARD, blocked at STRICT.
        assertFalse(
            AdBlocker.isBlockedIn(
                "analytics.pinterest.com", fullStandard, strictSet,
                strict = false
            )
        )
        assertTrue(
            AdBlocker.isBlockedIn(
                "analytics.pinterest.com", fullStandard, strictSet,
                strict = true
            )
        )
        // The old hand-kept list carried adservice.google.com; the
        // chosen public lists deliberately do not (they list the
        // serving subdomains instead). The conversion follows the
        // lists, so the apex stays reachable at both levels.
        assertFalse(
            AdBlocker.isBlockedIn(
                "adservice.google.com", fullStandard, strictSet,
                strict = true
            )
        )
    }

    @Test
    fun lookupLatencyStaysInTheOldOrder() {
        BlocklistTestData.ensureInstalled()
        val hosts = listOf(
            "ads.doubleclick.net",          // blocked, 1-label walk
            "a.b.c.google-analytics.com",   // blocked, deep walk
            "www.example.com",              // miss, short walk
            "some.deep.sub.domain.example.org", // miss, long walk
            "analytics.pinterest.com",      // strict-only
            "tracker.invalid-test-host.net" // miss
        )
        // Warm-up so JIT and set internals are settled.
        repeat(2_000) { i ->
            AdBlocker.isBlockedHost(hosts[i % hosts.size], strict = i % 2 == 0)
        }
        var hits = 0
        val started = System.nanoTime()
        repeat(50_000) { i ->
            if (AdBlocker.isBlockedHost(
                    hosts[i % hosts.size], strict = i % 2 == 0
                )
            ) {
                hits++
            }
        }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        // The loop must have done real work in both directions.
        assertTrue("expected blocked hits, got $hits", hits > 10_000)
        assertTrue("expected misses too, hits=$hits", hits < 40_000)
        // Generous bound: the measured cost is tens of ms; this
        // only fails if matching degenerates (e.g. someone swaps
        // the set walk for a list scan over ~390k entries).
        assertTrue(
            "50k lookups took ${elapsedMs}ms",
            elapsedMs < 10_000
        )
    }
}
