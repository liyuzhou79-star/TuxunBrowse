package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.AdBlocker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * Boundary semantics of the ad-block host matcher (v0.130.0 pipeline
 * audit). The matcher is host-suffix based: a listed domain blocks
 * itself and its subdomains, nothing else. These cases pin the
 * edges an attacker or an accident could otherwise slip through —
 * glued-on prefixes, listed names parked under an attacker's
 * domain, trailing root dots, case, ports, userinfo, IP literals,
 * malformed URLs and the strict list's on/off boundary.
 *
 * Since v0.229.0 the shipped lists are large public-list assets;
 * the pure walk is pinned here against small synthetic sets via
 * [AdBlocker.isBlockedIn], and the URL entry point is exercised
 * against the real installed lists with hosts verified against
 * the shipped snapshot.
 */
class AdBlockerMatchingTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun installShippedLists() {
            BlocklistTestData.ensureInstalled()
        }

        private val SYNTH_STANDARD = setOf(
            "doubleclick.net", "google-analytics.com",
            "segment.io", "51.la"
        )
        private val SYNTH_STRICT = setOf(
            "coinhive.com", "static.hotjar.com"
        )
    }

    private fun blockedIn(host: String?, strict: Boolean = false) =
        AdBlocker.isBlockedIn(host, SYNTH_STANDARD, SYNTH_STRICT, strict)

    // ---- URL entry point against the shipped lists ----

    @Test
    fun listedApexAndSubdomainsAreBlocked() {
        assertTrue(AdBlocker.isAdRequest("https://doubleclick.net/"))
        assertTrue(AdBlocker.isAdRequest("https://ads.doubleclick.net/x.js"))
        assertTrue(AdBlocker.isAdRequest("https://a.b.doubleclick.net/"))
    }

    @Test
    fun gluedPrefixNamesAreNotBlocked() {
        // "notdoubleclick.net" is a different registrable name, not
        // a subdomain of doubleclick.net.
        assertFalse(AdBlocker.isAdRequest("https://notdoubleclick.net/"))
        assertFalse(AdBlocker.isAdRequest("https://evil-doubleclick.net/"))
        assertFalse(AdBlocker.isAdRequest("https://fakegoogle-analytics.com/"))
    }

    @Test
    fun listedNameUnderAttackerDomainIsNotBlocked() {
        // The attacker domain uses the reserved .example TLD: the
        // literal evil.com is itself carried by an upstream list,
        // so it can no longer play the neutral-domain role here.
        assertFalse(AdBlocker.isAdRequest("https://doubleclick.net.evil.example/"))
        assertFalse(AdBlocker.isAdRequest("https://ads.doubleclick.net.evil.example/x"))
    }

    @Test
    fun trailingRootDotDoesNotEvade() {
        assertTrue(AdBlocker.isAdRequest("https://doubleclick.net./"))
        assertTrue(AdBlocker.isAdRequest("https://ads.doubleclick.net./x.js"))
    }

    @Test
    fun casePortAndUserinfoDoNotEvade() {
        assertTrue(AdBlocker.isAdRequest("https://ADS.DOUBLECLICK.NET/x"))
        assertTrue(AdBlocker.isAdRequest("https://ads.doubleclick.net:8443/x"))
        assertTrue(AdBlocker.isAdRequest("https://user:pass@ads.doubleclick.net/x"))
    }

    @Test
    fun listedNameInUserinfoDoesNotBlockRealHost() {
        // The host here is evil.example; doubleclick.net is only the
        // userinfo segment and must not trigger a block.
        assertFalse(AdBlocker.isAdRequest("https://doubleclick.net@evil.example/"))
    }

    @Test
    fun ipLiteralsAreNeverBlocked() {
        assertFalse(AdBlocker.isAdRequest("http://127.0.0.1/ads.js"))
        assertFalse(AdBlocker.isAdRequest("http://192.168.0.1/"))
        assertFalse(AdBlocker.isAdRequest("http://[::1]:8080/x"))
        assertFalse(AdBlocker.isAdRequest("http://[2001:db8::1]/x"))
    }

    @Test
    fun malformedOrHostlessUrlsPassWithoutCrashing() {
        assertFalse(AdBlocker.isAdRequest(""))
        assertFalse(AdBlocker.isAdRequest("not a url"))
        assertFalse(AdBlocker.isAdRequest("https://"))
        assertFalse(AdBlocker.isAdRequest("://doubleclick.net"))
        assertFalse(AdBlocker.isAdRequest("/relative/path.js"))
        // No scheme: java.net.URI finds no host, so the request
        // passes — real engine requests always carry a scheme.
        assertFalse(AdBlocker.isAdRequest("doubleclick.net/banner.js"))
        assertFalse(AdBlocker.isAdRequest("about:blank"))
        assertFalse(AdBlocker.isAdRequest("data:text/html,hi"))
    }

    @Test
    fun strictOnlyHostsNeedTheStrictLevel() {
        // analytics.pinterest.com comes from EasyPrivacy: the
        // shipped STANDARD lists do not cover it, the STRICT
        // extra list does (verified against the 2026-11-30
        // snapshot).
        assertFalse(
            AdBlocker.isAdRequest("https://analytics.pinterest.com/x.js")
        )
        assertTrue(
            AdBlocker.isAdRequest(
                "https://analytics.pinterest.com/x.js", strict = true
            )
        )
    }

    @Test
    fun hostEntryMatchesListedApexAndSubdomains() {
        assertTrue(AdBlocker.isBlockedHost("doubleclick.net"))
        assertTrue(AdBlocker.isBlockedHost("ads.doubleclick.net"))
        assertTrue(AdBlocker.isBlockedHost("a.b.doubleclick.net"))
        assertFalse(AdBlocker.isBlockedHost("notdoubleclick.net"))
        assertFalse(AdBlocker.isBlockedHost("doubleclick.net.evil.example"))
        assertFalse(AdBlocker.isBlockedHost("example.com"))
    }

    @Test
    fun hostEntryNormalisesCaseAndTrailingDot() {
        // Uri.getHost() does not promise lowercase, and a fully-
        // qualified host may keep its root dot: both must land on
        // the same verdict as the string entry point.
        assertTrue(AdBlocker.isBlockedHost("ADS.DoubleClick.NET"))
        assertTrue(AdBlocker.isBlockedHost("ads.doubleclick.net."))
        assertTrue(AdBlocker.isBlockedHost("DoubleClick.Net."))
    }

    @Test
    fun hostEntryRejectsNullAndEmpty() {
        assertFalse(AdBlocker.isBlockedHost(null))
        assertFalse(AdBlocker.isBlockedHost(""))
        assertFalse(AdBlocker.isBlockedHost("."))
    }

    @Test
    fun hostEntryAgreesWithUrlEntry() {
        // One matching core, two doors: for each pair the verdict
        // must be identical, or the WebView hook and the Gecko
        // navigation check would drift apart.
        val cases = listOf(
            "doubleclick.net" to "https://doubleclick.net/",
            "ads.doubleclick.net" to "https://ads.doubleclick.net/x.js",
            "google-analytics.com" to "https://www.google-analytics.com/g.js",
            "example.com" to "https://example.com/",
            "sub.51.la" to "https://sub.51.la/stat.js"
        )
        for ((host, url) in cases) {
            assertTrue(
                "host/URL verdict drift for $host",
                AdBlocker.isBlockedHost(host) == AdBlocker.isAdRequest(url)
            )
            assertTrue(
                "strict host/URL verdict drift for $host",
                AdBlocker.isBlockedHost(host, strict = true) ==
                    AdBlocker.isAdRequest(url, strict = true)
            )
        }
    }

    // ---- The pure suffix walk, against synthetic sets ----

    @Test
    fun walkBlocksListedApexAndSubdomainsOnly() {
        assertTrue(blockedIn("doubleclick.net"))
        assertTrue(blockedIn("ads.doubleclick.net"))
        assertTrue(blockedIn("a.b.doubleclick.net"))
        assertFalse(blockedIn("notdoubleclick.net"))
        assertFalse(blockedIn("doubleclick.net.evil.example"))
        assertFalse(blockedIn("example.com"))
        assertFalse(blockedIn(null))
        assertFalse(blockedIn(""))
        assertFalse(blockedIn("."))
    }

    @Test
    fun walkNormalisesCaseAndTrailingDot() {
        assertTrue(blockedIn("ADS.DoubleClick.NET"))
        assertTrue(blockedIn("ads.doubleclick.net."))
    }

    @Test
    fun walkHonoursTheStrictBoundary() {
        assertFalse(blockedIn("coinhive.com"))
        assertTrue(blockedIn("coinhive.com", strict = true))
        assertTrue(blockedIn("cdn.coinhive.com", strict = true))
        assertTrue(blockedIn("static.hotjar.com", strict = true))
        assertFalse(blockedIn("static.hotjar.com"))
        // Strict keeps the standard list and its boundaries.
        assertTrue(blockedIn("ads.doubleclick.net", strict = true))
        assertFalse(blockedIn("notcoinhive.com", strict = true))
        assertFalse(blockedIn("coinhive.com.evil.example", strict = true))
        // The v0.94.0 shape: a withdrawn vendor parent stays
        // reachable even at strict level when only a dedicated
        // subdomain is listed.
        assertFalse(blockedIn("hotjar.com", strict = true))
        assertFalse(blockedIn("app.hotjar.com", strict = true))
    }
}
