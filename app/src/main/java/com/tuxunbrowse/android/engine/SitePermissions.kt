package com.tuxunbrowse.android.engine

import org.json.JSONObject

/**
 * Per-site permission layer (v0.227.0).
 *
 * Until this version a page asking for the camera or microphone
 * went straight to the Android runtime permission: once the user
 * had granted the app the system permission (for any site), every
 * later site got the device with no further question — and
 * geolocation could not work at all (the manifest declared no
 * location permission, the Gecko handler could therefore only
 * ever deny, and the WebView had geolocation switched off with no
 * prompt callback). This file is the browser's own decision layer
 * that now sits in front of the system permission on both
 * engines:
 *
 * - a site asks → the remembered decision for its origin rules
 *   (allow: proceed to the system-permission step; deny: refused
 *   at once, no dialog);
 * - no decision yet → the app asks the user with its own dialog
 *   and remembers the answer per origin;
 * - incognito answers live in a session-only map and never reach
 *   this file's persisted form; fingerprint tabs never reach the
 *   layer at all (the fingerprint payload owns their answers).
 *
 * Everything here is pure and unit-tested: origin normalisation,
 * the bundle decision over several kinds at once, and the JSON
 * form the Store persists.
 */
enum class SitePermissionKind(val id: String, val label: String) {
    CAMERA("camera", "摄像头"),
    MICROPHONE("microphone", "麦克风"),
    GEOLOCATION("geolocation", "位置"),
    NOTIFICATIONS("notifications", "通知"),
    MIDI("midi", "MIDI 设备"),
    STORAGE_ACCESS("storage_access", "跨站数据访问");

    companion object {
        fun fromId(id: String): SitePermissionKind? =
            entries.firstOrNull { it.id == id }
    }
}

/**
 * Hard cap on remembered origins, on device and per import.
 * Enforced on BOTH sides of the store: [parseSitePermissions]
 * drops origins past the cap when reading, and
 * [capSitePermissionOrigins] drops them when writing (v0.236.0
 * data audit — before that fix the write side never capped, so
 * the stored object grew without bound while every read
 * silently discarded the excess, and the next load → modify →
 * save cycle deleted the discarded origins for good).
 */
const val MAX_SITE_PERMISSION_ORIGINS = 500

/**
 * The write-side half of the cap: keep at most
 * [MAX_SITE_PERMISSION_ORIGINS] origins, the first ones in the
 * serializer's sorted order — exactly the set a read of the
 * uncapped form would have returned, so capping a store that
 * is already past the cap (only reachable through the pre-fix
 * uncapped write) drops only origins whose decisions were
 * already ineffective on read. Under the cap the map is
 * returned unchanged.
 */
fun capSitePermissionOrigins(
    map: Map<String, Map<SitePermissionKind, Boolean>>
): Map<String, Map<SitePermissionKind, Boolean>> {
    if (map.size <= MAX_SITE_PERMISSION_ORIGINS) return map
    val out = LinkedHashMap<String, Map<SitePermissionKind, Boolean>>()
    for ((origin, kinds) in map.toSortedMap()) {
        if (out.size >= MAX_SITE_PERMISSION_ORIGINS) break
        out[origin] = kinds
    }
    return out
}

/**
 * The canonical key a site's decisions are remembered under:
 * `scheme://host[:port]` for http/https, lower-cased, default
 * port dropped. Anything else (blank, about:, data:, a hostless
 * string, an unparseable URI) has no origin and returns null —
 * callers refuse such requests outright, because a permission
 * granted to "somewhere" is worse than none.
 */
fun sitePermissionOriginOf(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val uri = try {
        java.net.URI(raw.trim())
    } catch (e: Exception) {
        return null
    }
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() }
        ?: return null
    val defaultPort = if (scheme == "https") 443 else 80
    val port = uri.port
    return if (port == -1 || port == defaultPort) {
        "$scheme://$host"
    } else {
        "$scheme://$host:$port"
    }
}

/** The host part of a canonical origin, for dialog text. */
fun sitePermissionHostOf(origin: String): String =
    origin.substringAfter("://", origin)

/** What the layer should do with one request. */
enum class SitePermissionBundle {
    /** Every kind already allowed: go to the system step. */
    PROCEED,

    /** At least one kind is remembered as refused: refuse all. */
    DENY,

    /** Nothing refused, something undecided: ask the user. */
    PROMPT
}

/**
 * Decide a whole request (a page can ask for camera + microphone
 * in one call) from the remembered per-kind answers:
 * any remembered refusal refuses the bundle — the user already
 * said no to part of it, and re-asking for the rest in the same
 * breath would just nag; they can change their mind per site in
 * the settings page. Otherwise any undecided kind means the user
 * is asked (about the undecided kinds; kinds already allowed ride
 * along). All allowed (or nothing asked) proceeds.
 */
fun sitePermissionBundle(
    remembered: (SitePermissionKind) -> Boolean?,
    kinds: List<SitePermissionKind>
): SitePermissionBundle {
    var undecided = false
    for (kind in kinds) {
        when (remembered(kind)) {
            false -> return SitePermissionBundle.DENY
            null -> undecided = true
            true -> Unit
        }
    }
    return if (undecided) {
        SitePermissionBundle.PROMPT
    } else {
        SitePermissionBundle.PROCEED
    }
}

/** The kinds of [kinds] the user has not decided yet. */
fun undecidedSitePermissions(
    remembered: (SitePermissionKind) -> Boolean?,
    kinds: List<SitePermissionKind>
): List<SitePermissionKind> =
    kinds.filter { remembered(it) == null }

/**
 * Serialize the remembered decisions:
 * `{ "https://example.com": { "camera": true, "geolocation": false } }`.
 * Origins are sorted so the stored text (and a backup file) is
 * stable to read and diff.
 */
fun sitePermissionsToJson(
    map: Map<String, Map<SitePermissionKind, Boolean>>
): String {
    val root = JSONObject()
    for ((origin, kinds) in map.toSortedMap()) {
        if (kinds.isEmpty()) continue
        val obj = JSONObject()
        for ((kind, allowed) in kinds.toSortedMap(compareBy { it.id })) {
            obj.put(kind.id, allowed)
        }
        root.put(origin, obj)
    }
    return root.toString()
}

/**
 * Parse the stored/backup form back. Strict on purpose — this map
 * decides who gets the camera, so anything malformed is dropped,
 * never repaired into a grant: origins must already be canonical
 * (exactly what [sitePermissionOriginOf] would produce), kind ids
 * must be known, values must be real JSON booleans (a `1` or a
 * `"true"` string is not a decision), and the origin count is
 * capped like every other import in this app.
 */
fun parseSitePermissions(
    raw: String?
): Map<String, Map<SitePermissionKind, Boolean>> {
    if (raw.isNullOrBlank()) return emptyMap()
    val root = try {
        JSONObject(raw.trim())
    } catch (e: Exception) {
        return emptyMap()
    }
    val out = LinkedHashMap<String, Map<SitePermissionKind, Boolean>>()
    val names = root.names() ?: return emptyMap()
    for (i in 0 until names.length()) {
        val origin = names.optString(i)
        if (sitePermissionOriginOf(origin) != origin) continue
        val obj = root.opt(origin) as? JSONObject ?: continue
        val kinds = LinkedHashMap<SitePermissionKind, Boolean>()
        val kindNames = obj.names() ?: continue
        for (j in 0 until kindNames.length()) {
            val kind = SitePermissionKind.fromId(kindNames.optString(j))
                ?: continue
            val value = obj.opt(kind.id)
            if (value is Boolean) kinds[kind] = value
        }
        if (kinds.isNotEmpty()) out[origin] = kinds
    }
    // The cap is applied through the same retention function
    // the write side uses (v0.236.0): collect everything valid
    // first, then keep the sorted-first MAX origins. The old
    // loop stopped at the cap in names() order — which set
    // survived then depended on the JSON object's key order,
    // while the writer's cap is sorted; now both sides keep
    // literally the same set.
    return capSitePermissionOrigins(out)
}
