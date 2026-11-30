package com.tuxunbrowse.android.engine

import android.content.Context
import android.os.Looper
import com.tuxunbrowse.android.data.hostOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Built-in ad/tracker host blocking (v0.229.0 lists). A request is
 * blocked when its host is a listed domain or a subdomain of one.
 * Host-only matching keeps false positives low: normal pages on the
 * same registrable domain as an ad service are not affected, only
 * the listed hosts are.
 *
 * Where the lists come from (snapshots of 2026-11-30, converted to
 * plain host entries with the same policy the v0.228.0 survey used:
 * only pure domain rules — path, regex and cosmetic rules do not
 * convert — minus the lists' own pure-domain exceptions):
 *
 * - STANDARD level: the union of HaGeZi Multi PRO, OISD Big and
 *   anti-AD, shipped as the asset `blocklist_standard.txt`.
 * - STRICT level: everything in STANDARD plus the hosts of
 *   EasyList + EasyPrivacy that STANDARD does not already cover,
 *   shipped as the asset `blocklist_strict.txt`.
 * - A small hand-reviewed supplement (below) rides along with
 *   STANDARD: the domestic ad-subdomain picks of the pre-v0.229.0
 *   hand-kept list and the surviving picks of the v0.94.0
 *   false-positive review that the public lists do not cover.
 *
 * The v0.94.0 review discipline is carried into the conversion:
 * vendor parent domains whose subdomains (or apex) host the
 * vendor's own customer app stay reachable even when a public list
 * names them (hotjar.com, mixpanel.com, segment.com and fourteen
 * more), and so do the handful of customer-app subdomains under
 * them (app.logrocket.com, app.segment.com, ...). Dedicated
 * collection subdomains the lists name individually
 * (api.mixpanel.com, cdn.logrocket.io) stand as listed.
 *
 * Loading: the assets ship sorted, so loading them is a byte
 * read plus a one-pass offset index ([SortedHostIndex]) — no
 * per-host String allocation, no HashSet build. (Before
 * v0.231.0 the loader parsed the text into HashSets, which took
 * a second or two at cold start; until the parse landed,
 * matching ran on the supplement alone, and a page opened in
 * that window — say, a blocking test run right after an update
 * — saw almost none of the lists.) The load still runs on a
 * background thread ([ensureLoaded], kicked off from the first
 * frame), and the request path additionally waits out an
 * in-flight load (bounded, background threads only), so the
 * full lists are in force from the first navigation on. The
 * lookup itself walks the host's own suffixes against the
 * indexes, so it stays O(log n)-ish per request no matter how
 * large the lists grow.
 */
object AdBlocker {

    const val STANDARD_ASSET = "blocklist_standard.txt"
    const val STRICT_ASSET = "blocklist_strict.txt"

    /**
     * Hand-reviewed supplement hosts, merged into the STANDARD set
     * at install time. Two sources, both carried over from the
     * pre-v0.229.0 hand-kept lists (the old lists themselves are
     * gone): the domestic ad/tracker subdomain picks (Baidu /
     * Alibaba / Kuaishou / Xiaomi / Huawei / Oppo / iQiyi / Youku
     * and friends) and the v0.92.0 strict picks the public lists
     * do not cover (fingerprint.com, deviceandbrowserinfo.com,
     * hashunited.com, static.hotjar.com, decibel.com). Every entry
     * is a dedicated ad/tracker host; the build verified none of
     * them is already covered by the standard-level assets (three
     * also appear in the strict extra list, where the supplement
     * simply covers them a second time).
     */
    val supplementHostList: List<String> = listOf(
        "ad.360.cn", "ad.huawei.com", "ad.ifeng.com",
        "ad.iqiyi.com", "ad.kuaishou.com", "ad.meizu.com",
        "ad.mgtv.com", "ad.oppo.com", "ad.sogou.com",
        "ad.video.qq.com", "ad.vivo.com.cn", "adapi.xiaomi.com",
        "adimg.kuaishou.com", "ads.163.com", "ads.360.cn",
        "ads.iqiyi.com", "ads.kuaishou.com", "ads.oppo.com",
        "ads.sogou.com", "ads.video.qq.com", "ads.youku.com",
        "adsview.com", "adx.baidu.com", "adx.oppo.com",
        "atanx.alimama.com", "cm.bilibili.com", "cm.iqiyi.com",
        "cm.youku.com", "decibel.com", "deviceandbrowserinfo.com",
        "fingerprint.com", "hashunited.com", "madhouse.com",
        "metrics.data.huawei.com", "miads.com", "mmstat.com",
        "stad.ifeng.com", "static.hotjar.com", "tanx.com",
        "youmimobile.com"
    )

    private val supplementHosts: Set<String> = supplementHostList.toSet()

    @Volatile
    private var standardIndex: SortedHostIndex? = null

    @Volatile
    private var strictIndex: SortedHostIndex? = null

    @Volatile
    private var listsLoaded = false

    @Volatile
    private var loadRunning = false

    /** True once a load has been kicked off (gate armed). */
    @Volatile
    private var loadStarted = false

    /** Counted down when the in-flight load settles, either way. */
    @Volatile
    private var loadLatch = CountDownLatch(1)

    private val loadExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tuxun-blocklist-load").apply { isDaemon = true }
    }

    /** Hosts blocked at the STANDARD level (read by the settings page). */
    val blockedHostCount: Int
        get() = (standardIndex?.size ?: 0) + supplementHosts.size

    /** Extra hosts the STRICT level adds on top of STANDARD. */
    val strictHostCount: Int
        get() = strictIndex?.size ?: 0

    /** True once the shipped list assets have been loaded in. */
    val listsReady: Boolean
        get() = listsLoaded

    /**
     * Kicks off the one-time background load of the shipped list
     * assets. Idempotent and non-blocking; a failed load leaves
     * the supplement-only fallback in place and lets a later call
     * retry.
     */
    fun ensureLoaded(context: Context) {
        if (listsLoaded || loadRunning) return
        synchronized(this) {
            if (listsLoaded || loadRunning) return
            loadRunning = true
            loadStarted = true
            loadLatch = CountDownLatch(1)
        }
        val latch = loadLatch
        val appContext = context.applicationContext
        loadExecutor.execute {
            try {
                val standard = appContext.assets.open(STANDARD_ASSET)
                    .use { it.readBytes() }
                val strict = appContext.assets.open(STRICT_ASSET)
                    .use { it.readBytes() }
                installBytes(standard, strict)
            } catch (failure: Exception) {
                synchronized(this) { loadRunning = false }
            } finally {
                latch.countDown()
            }
        }
    }

    /**
     * Builds the live lookup indexes from the shipped assets'
     * raw bytes. Split out from [ensureLoaded] so unit tests can
     * install the assets without an Android context.
     */
    internal fun installBytes(standardBytes: ByteArray, strictBytes: ByteArray) {
        standardIndex = SortedHostIndex.fromBytes(standardBytes)
        strictIndex = SortedHostIndex.fromBytes(strictBytes)
        listsLoaded = true
    }

    /**
     * Installs raw list lines into the live lookup indexes (the
     * supplement is consulted alongside the STANDARD index).
     * Split out from [ensureLoaded] so unit tests can install
     * the shipped assets — or synthetic sets — without an
     * Android context.
     */
    internal fun installSets(
        standardLines: Collection<String>,
        strictLines: Collection<String>
    ) {
        standardIndex = SortedHostIndex.fromLines(standardLines)
        strictIndex = SortedHostIndex.fromLines(strictLines)
        listsLoaded = true
        loadLatch.countDown()
    }

    /**
     * Waits — briefly, and only on background threads — for an
     * in-flight list load to settle, so the first requests after
     * a cold start are matched against the full lists instead of
     * the supplement alone. No-ops once the lists are in, when
     * no load was ever started (unit tests, embedders), and on
     * the main thread (a settings read during the window simply
     * sees the fallback). The wait is bounded: a load that does
     * not settle in time falls back to supplement matching for
     * that request rather than stalling navigation.
     */
    private fun awaitListsIfLoading() {
        if (listsLoaded || !loadStarted) return
        // The main-thread check is best-effort: in local unit
        // tests Looper is a stub that throws, and there the
        // latch is never armed anyway (only a real load arms
        // it), so treating a stubbed Looper as "background" is
        // both safe and unreachable in practice.
        val onMainThread = try {
            Looper.myLooper() == Looper.getMainLooper()
        } catch (stubbed: Throwable) {
            false
        }
        if (onMainThread) return
        try {
            loadLatch.await(GATE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    /**
     * Blocked when [url]'s host is a listed domain or a subdomain
     * of one. With [strict] the STRICT extra list is consulted as
     * well.
     */
    fun isAdRequest(url: String, strict: Boolean = false): Boolean =
        isBlockedHost(hostOf(url), strict)

    /**
     * The matching core behind [isAdRequest], taking an already-
     * extracted [host] (v0.171.0 load-speed audit). The WebView
     * request hook fires for every subresource of every page, and
     * the platform hands it the URL already parsed — re-stringifying
     * that URL and re-parsing it with java.net.URI just to get the
     * host back was pure per-request overhead. The hook now passes
     * `request.url.host` straight here; the string entry point above
     * keeps its exact semantics by funnelling through this same
     * function, so both paths share one matching rule and one
     * normalisation (lowercase + trailing-root-dot trim — the dot
     * trim is the v0.130.0 evasion fix: "ads.example.com." must not
     * slip past the list).
     */
    fun isBlockedHost(host: String?, strict: Boolean = false): Boolean {
        awaitListsIfLoading()
        return isBlockedInIndex(
            host, standardIndex, supplementHosts, strictIndex, strict
        )
    }

    /**
     * The suffix walk over the live indexes plus the supplement
     * set — the production counterpart of [isBlockedIn], with
     * the same normalisation and the same rule (the host itself
     * or any parent domain listed). Unit tests pin the two
     * walks answering identically over the shipped lists.
     */
    internal fun isBlockedInIndex(
        host: String?,
        standard: SortedHostIndex?,
        supplement: Set<String>,
        strictExtra: SortedHostIndex?,
        strict: Boolean
    ): Boolean {
        val normalized = host?.lowercase()?.trimEnd('.') ?: return false
        if (normalized.isEmpty()) return false
        var candidate = normalized
        while (true) {
            if (candidate in supplement) return true
            if (standard?.contains(candidate) == true) return true
            if (strict && strictExtra?.contains(candidate) == true) {
                return true
            }
            val dot = candidate.indexOf('.')
            if (dot < 0) return false
            candidate = candidate.substring(dot + 1)
        }
    }

    /** The suffix walk itself, over explicit sets for unit tests. */
    internal fun isBlockedIn(
        host: String?,
        standard: Set<String>,
        strictExtra: Set<String>,
        strict: Boolean
    ): Boolean {
        val normalized = host?.lowercase()?.trimEnd('.') ?: return false
        if (normalized.isEmpty()) return false
        var candidate = normalized
        while (true) {
            if (candidate in standard) return true
            if (strict && candidate in strictExtra) return true
            val dot = candidate.indexOf('.')
            if (dot < 0) return false
            candidate = candidate.substring(dot + 1)
        }
    }

    /** Upper bound for the request path's wait on a list load. */
    private const val GATE_TIMEOUT_MS = 750L
}
