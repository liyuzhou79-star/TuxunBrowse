package com.tuxunbrowse.android.engine

import android.content.Context
import com.tuxunbrowse.android.data.hostOf
import java.util.concurrent.Executors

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
 * Loading: the assets are several MB of text, so they are parsed
 * into the lookup sets on a background thread ([ensureLoaded],
 * kicked off from the first frame). Until the parse lands,
 * matching runs on the supplement alone — a second or two at cold
 * start with the hand-reviewed core already active. The lookup
 * itself walks the host's own suffixes against the sets, so it
 * stays O(1)-ish per request no matter how large the lists grow.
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
    private var standardHosts: Set<String> = supplementHosts

    @Volatile
    private var strictHosts: Set<String> = emptySet()

    @Volatile
    private var listsLoaded = false

    @Volatile
    private var loadRunning = false

    private val loadExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "tuxun-blocklist-load").apply { isDaemon = true }
    }

    /** Hosts blocked at the STANDARD level (read by the settings page). */
    val blockedHostCount: Int
        get() = standardHosts.size

    /** Extra hosts the STRICT level adds on top of STANDARD. */
    val strictHostCount: Int
        get() = strictHosts.size

    /** True once the shipped list assets have been parsed in. */
    val listsReady: Boolean
        get() = listsLoaded

    /**
     * Kicks off the one-time background parse of the shipped list
     * assets. Idempotent and non-blocking; a failed parse leaves
     * the supplement-only fallback in place and lets a later call
     * retry.
     */
    fun ensureLoaded(context: Context) {
        if (listsLoaded || loadRunning) return
        synchronized(this) {
            if (listsLoaded || loadRunning) return
            loadRunning = true
        }
        val appContext = context.applicationContext
        loadExecutor.execute {
            try {
                val standard = appContext.assets.open(STANDARD_ASSET)
                    .bufferedReader(Charsets.UTF_8).use { it.readLines() }
                val strict = appContext.assets.open(STRICT_ASSET)
                    .bufferedReader(Charsets.UTF_8).use { it.readLines() }
                installSets(standard, strict)
            } catch (failure: Exception) {
                synchronized(this) { loadRunning = false }
            }
        }
    }

    /**
     * Parses raw list lines into the live lookup sets (the STANDARD
     * set gains the supplement on top of the asset lines). Split
     * out from [ensureLoaded] so unit tests can install the shipped
     * assets — or synthetic sets — without an Android context.
     */
    internal fun installSets(
        standardLines: Collection<String>,
        strictLines: Collection<String>
    ) {
        val standard = HashSet<String>(
            standardLines.size + supplementHosts.size
        )
        for (line in standardLines) {
            val host = line.trim()
            if (host.isNotEmpty()) standard.add(host)
        }
        standard.addAll(supplementHosts)
        val strict = HashSet<String>(strictLines.size)
        for (line in strictLines) {
            val host = line.trim()
            if (host.isNotEmpty()) strict.add(host)
        }
        standardHosts = standard
        strictHosts = strict
        listsLoaded = true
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
    fun isBlockedHost(host: String?, strict: Boolean = false): Boolean =
        isBlockedIn(host, standardHosts, strictHosts, strict)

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
}
