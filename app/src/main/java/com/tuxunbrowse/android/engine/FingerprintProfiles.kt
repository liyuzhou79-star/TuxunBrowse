package com.tuxunbrowse.android.engine

/**
 * One selectable time zone inside a fingerprint region (v0.144.0).
 * The zone drives the linked parameters the mode promises: the
 * geolocation city and coordinates, and (through the zone id) the
 * Intl/Date offset math in the injected script. [zoneName] is the
 * English long standard-time name used when the script synthesises
 * Date strings; [zoneDaylightName] is the daylight counterpart the
 * script switches to when the date's offset is the daylight one
 * (v0.145.0 — v0.144.0 always used the standard name).
 */
data class FpTimezone(
    val id: String,
    val label: String,
    val city: String,
    val latitude: Double,
    val longitude: Double,
    val zoneName: String,
    /** Daylight-time long name (v0.145.0); null where the zone has no DST. */
    val zoneDaylightName: String? = null
)

/**
 * One speech-synthesis voice the profile claims (v0.145.0).
 * Android Chrome's voice list comes from the device TTS engine,
 * so a profile whose pages can enumerate voices but whose list
 * names another region's engine gives itself away; the names
 * below follow the Google TTS naming style for each region.
 */
data class FpVoice(
    val name: String,
    val lang: String,
    val isDefault: Boolean = false
)

/**
 * The WebGL capability numbers a GPU reports through getParameter
 * (v0.145.0) — not just the vendor/renderer strings. Values follow
 * the public ANGLE/driver conventions for each GPU class; they are
 * pinned for self-consistency by the profile tests, but have NOT
 * been diffed against a physical unit of each device (recorded
 * honestly in the v0.145.0 checkpoint chapter). Point/line
 * minimums are always 1 on mobile GPUs, so only the maximums are
 * carried.
 */
data class FpWebGlParams(
    val maxTextureSize: Int,
    val maxCubeMapTextureSize: Int,
    val maxRenderbufferSize: Int,
    val maxViewportDim: Int,
    val aliasedPointSizeMax: Float,
    val aliasedLineWidthMax: Float,
    val maxVertexAttribs: Int,
    val maxTextureImageUnits: Int,
    val maxVertexTextureImageUnits: Int,
    val maxCombinedTextureImageUnits: Int,
    val maxFragmentUniformVectors: Int,
    val maxVertexUniformVectors: Int,
    val maxVaryingVectors: Int
)

/**
 * One device in the model library (v0.146.0): everything that
 * belongs to the HARDWARE — UA, screen geometry, GPU strings and
 * capability table, CPU/memory figures. Picking a device moves
 * all of these together, by construction: the picker never lets a
 * user combine one device's name with another's GPU, which is
 * exactly the contradiction the bounded-customisation rule bans.
 * [seedDelta] differentiates the noise realisation per device on
 * top of the region's base seed (still a constant — stable across
 * sessions for the same region+device combination).
 */
data class FpDevice(
    /** Stable id; the UA build model doubles as the id. */
    val id: String,
    val deviceModel: String,
    val uaModel: String,
    val userAgent: String,
    val screenWidth: Int,
    val screenHeight: Int,
    val devicePixelRatio: Double,
    val hardwareConcurrency: Int,
    val deviceMemory: Int,
    val webGlVendor: String,
    val webGlRenderer: String,
    val webGl: FpWebGlParams,
    /**
     * The WebGPU adapter identity (v0.159.0): what
     * GPUAdapterInfo.vendor / .architecture report for this
     * device's GPU family in Chrome. Without developer features
     * those two strings are the ONLY adapter fields a page can
     * read, and they must name the same GPU family as the WebGL
     * renderer string or the two APIs cross-examine each other
     * into a contradiction. Dawn's family names: Qualcomm GPUs
     * report vendor "qualcomm" / architecture "adreno-7xx";
     * ARM Mali G6xx/G7xx report "arm" / "valhall".
     */
    val webGpuVendor: String,
    val webGpuArchitecture: String,
    /**
     * The stock font families this device ships (v0.174.0),
     * at family-name granularity: what a page may learn through
     * document.fonts.check() must name THIS device's shelf, not
     * the host's. The sets are the vendors' public stock facts
     * (the Android base set, plus SamsungOne on Galaxy devices
     * and Google Sans / Google Sans Text on Pixels). The font
     * FILES still render on the host — only the enumeration
     * answer follows the profile; measurement stays blurred by
     * the existing scale/jitter mitigation.
     */
    val fonts: List<String>,
    val seedDelta: Int
)

/**
 * One region profile (v0.144.0, restructured v0.146.0): what
 * belongs to the PLACE — its time zones, its language set, its
 * TTS voices, its battery/network story, and the library of
 * devices sold there. Device-bound parameters live on [FpDevice]
 * since v0.146.0 so the user can pick a model inside the region
 * without ever breaking self-consistency.
 *
 * What a profile deliberately does NOT carry: an IP address (that
 * is the user's proxy's job — the mode's copy says so) and the
 * font FILES themselves (the device carries the stock family
 * NAME set for the enumeration surface since v0.174.0, but glyphs
 * still render with the host's fonts; text measurement is
 * blurred by the canvas/rect noise). Storage is keyed by the
 * combination, not carried on the profile: since v0.196.0
 * fingerprint tabs bind to a dedicated WebView storage
 * profile (FpStorage), one jar per region + device since
 * v0.198.0, wherever the host WebView offers the
 * multi-profile API, and share the default storage where it
 * does not — the mode's home copy states which, per device.
 */
data class FingerprintProfile(
    val regionId: String,
    val regionLabel: String,
    /** The region's default (first) language; also its picker head. */
    val language: String,
    /** Languages the user may pick inside this region (v0.146.0). */
    val languageOptions: List<String>,
    val noiseSeed: Int,
    val batteryLevel: Double,
    val batteryCharging: Boolean,
    val dateFormatSample: String,
    /** Speech-synthesis voices the region's TTS engine lists (v0.145.0). */
    val voices: List<FpVoice>,
    /** Widest color gamut matchMedia reports: "srgb" or "p3" (v0.145.0). */
    val colorGamut: String,
    /** Whether matchMedia (dynamic-range: high) matches (v0.145.0). */
    val dynamicRangeHigh: Boolean,
    /** navigator.connection story (v0.145.0): a healthy 4g link. */
    val connectionRtt: Int,
    val connectionDownlink: Double,
    val timezones: List<FpTimezone>,
    /** The model library for this region; the first is the default. */
    val devices: List<FpDevice>
) {
    /** The zone [id] in this region, or the region's first zone. */
    fun timezone(id: String?): FpTimezone =
        timezones.firstOrNull { it.id == id } ?: timezones.first()

    /** The device [id] in this region's library, or the default. */
    fun device(id: String?): FpDevice =
        devices.firstOrNull { it.id == id } ?: devices.first()

    /** [language] if this region offers it, else the default. */
    fun languageOrDefault(language: String?): String =
        if (language != null && language in languageOptions) {
            language
        } else {
            this.language
        }
}

/**
 * A fully resolved, self-consistent fingerprint (v0.146.0): one
 * region, one zone inside it, one device from its library, one
 * language from its set. Every cross-field agreement (UA names
 * the device, the GPU table matches the renderer string, the
 * first language is the picked language, the zone belongs to the
 * region) holds by construction — resolution can only ever pick
 * from the region's own sets, so no combination a user can save
 * contradicts itself.
 */
data class ResolvedFingerprint(
    val profile: FingerprintProfile,
    val timezone: FpTimezone,
    val device: FpDevice,
    val language: String,
    /**
     * The Chrome version this combination claims (v0.176.0).
     * Defaults to the table constant; the live path rewrites
     * it to the HOST WebView's real version via withHostChrome
     * — a claimed version the engine's feature set contradicts
     * is worse than either an old or a new number, so the
     * claim follows the engine and only the device model is
     * the profile's own.
     */
    val chromeMajor: String = FingerprintProfiles.CHROME_MAJOR,
    val chromeFullVersion: String =
        FingerprintProfiles.CHROME_FULL_VERSION,
    /**
     * Per-entry noise seed override (v0.224.0, random-device
     * entries): null keeps the region+device table seed; a
     * saved custom entry carries its own fixed seed so two
     * entries on the same device model still present as two
     * different devices. The seed is chosen once (SecureRandom
     * at creation) and stored with the entry — it never
     * re-rolls across restarts.
     */
    val seedOverride: Int? = null
) {
    /** navigator.languages for [language]: primary + fallbacks. */
    val languages: List<String> =
        FingerprintProfiles.languagesFor(language)

    /** The stable noise seed for this combination. */
    val seed: Int
        get() = seedOverride
            ?: (profile.noiseSeed * 100 + device.seedDelta)
}

/**
 * A user-saved combination (v0.146.0, 「我的档案」): just the four
 * ids. Applying one re-resolves through the same bounded path as
 * the picker, so a saved entry can never smuggle in a combination
 * the picker itself would refuse.
 */
data class CustomFingerprint(
    val regionId: String,
    val deviceId: String,
    val timezoneId: String,
    val language: String,
    val label: String,
    /**
     * Fixed per-entry noise seed (v0.224.0). 0 = no override:
     * the entry resolves with the region+device table seed,
     * exactly like entries saved before this field existed.
     * A non-zero seed marks a random-device entry: same ids,
     * different device identity.
     */
    val seed: Int = 0
) {
    /**
     * Combination identity for dedupe (v0.224.0): the four ids
     * plus the seed. The label is display text and never part
     * of identity — the same combination under another label
     * is still a duplicate.
     */
    fun sameCombinationAs(other: CustomFingerprint): Boolean =
        regionId == other.regionId &&
            deviceId == other.deviceId &&
            timezoneId == other.timezoneId &&
            language == other.language &&
            seed == other.seed

    /**
     * The one JSON shape of a saved combination (v0.278.0
     * code-health sweep): the stored list and the export
     * file both write entries through here, so the six
     * keys below are the whole per-entry format and the
     * two writers can never drift apart.
     */
    fun toJson(): org.json.JSONObject =
        org.json.JSONObject()
            .put("r", regionId)
            .put("d", deviceId)
            .put("t", timezoneId)
            .put("l", language)
            .put("label", label)
            .put("s", seed)
}

object FingerprintProfiles {

    /**
     * The FALLBACK Chrome version (v0.175.0, role changed in
     * v0.176.0). The live claim follows the host WebView's real
     * version (withHostChrome below) — a real-device report
     * showed detectors infer the engine's true version from
     * its feature set and grade any claimed number against it,
     * so a pinned number, old OR new, eventually contradicts
     * the engine. These constants (a real published stable
     * build: Chrome for Android 142.0.7444.158) remain only as
     * the fallback for when the host version cannot be read,
     * and as the version the pure table resolve() produces.
     */
    const val CHROME_MAJOR: String = "142"
    const val CHROME_FULL_VERSION: String = "142.0.7444.158"

    /** The host system WebView's Chrome version (v0.176.0). */
    data class HostChrome(val major: String, val fullVersion: String)

    private val CHROME_VERSION_REGEX =
        Regex("""Chrome/(\d+)\.(\d+)\.(\d+)\.(\d+)""")

    /**
     * Parse the Chrome version out of a default user agent
     * (WebSettings.getDefaultUserAgent). Null when the string
     * carries no four-part Chrome token — the caller then
     * keeps the table's fallback version.
     */
    fun parseHostChrome(defaultUserAgent: String?): HostChrome? {
        if (defaultUserAgent.isNullOrBlank()) return null
        val match = CHROME_VERSION_REGEX.find(defaultUserAgent)
            ?: return null
        return HostChrome(
            major = match.groupValues[1],
            fullVersion = match.value.removePrefix("Chrome/")
        )
    }

    /**
     * Rewrite [resolved] so its claimed Chrome version is the
     * host engine's real one (v0.176.0): the UA string's
     * version token is swapped (device model and everything
     * else untouched) and the UA-CH version fields follow.
     * A null [host] (version unreadable) returns the input.
     */
    fun withHostChrome(
        resolved: ResolvedFingerprint,
        host: HostChrome?
    ): ResolvedFingerprint {
        if (host == null) return resolved
        val ua = resolved.device.userAgent.replace(
            CHROME_VERSION_REGEX, "Chrome/" + host.fullVersion
        )
        if (ua == resolved.device.userAgent &&
            resolved.chromeMajor == host.major
        ) {
            return resolved
        }
        return resolved.copy(
            device = resolved.device.copy(userAgent = ua),
            chromeMajor = host.major,
            chromeFullVersion = host.fullVersion
        )
    }

    // UA-CH brand lists, computed exactly the way Chromium
    // computes them (v0.210.0). Until this version the payload
    // pinned one frozen triple — Chromium first, then Google
    // Chrome, then a "Not=A?Brand" GREASE entry at version
    // 24 — which matches NO real Chrome release: since M103
    // the GREASE brand's spelling, its version AND the order
    // of the whole list are a deterministic function of the
    // major version (components/embedder_support/
    // user_agent_utils.cc: GetGreasedUserAgentBrandVersion +
    // the seeded shuffle in GenerateBrandVersionList /
    // ShuffleBrandList). Re-implemented here from that public
    // source (Chromium is BSD-licensed; see
    // THIRD_PARTY_NOTICES.md), NOT copied — and cross-checked
    // against independently measured brand lists for Chrome
    // 151 / 152 / 155 / 156 / 157, all five reproduced
    // exactly, spelling, version and order alike:
    //   151 → Not=A?Brand;99, Google Chrome, Chromium
    //   152 → Chromium, Not?A_Brand;24, Google Chrome
    //   155 → Google Chrome, Chromium, Not(A:Brand;24
    //   156 → Not:A-Brand;8, Chromium, Google Chrome
    //   157 → Not-A.Brand;99, Google Chrome, Chromium
    // The seed is the major version the combination claims —
    // the host engine's own version on the live path — so the
    // JS-visible list also agrees with the Sec-CH-UA header
    // the engine itself generates from the same algorithm.
    private val GREASE_CHARS = listOf(
        " ", "(", ":", "-", ".", "/", ")", ";", "=", "?", "_"
    )
    private val GREASE_VERSIONS = listOf("8", "99", "24")
    private val BRAND_ORDERS = listOf(
        listOf(0, 1, 2), listOf(0, 2, 1), listOf(1, 0, 2),
        listOf(1, 2, 0), listOf(2, 0, 1), listOf(2, 1, 0)
    )

    /** The GREASE (brand, major version) pair for [major]. */
    fun greaseBrand(major: Int): Pair<String, String> {
        val brand = "Not" +
            GREASE_CHARS[major % GREASE_CHARS.size] + "A" +
            GREASE_CHARS[(major + 1) % GREASE_CHARS.size] +
            "Brand"
        return brand to GREASE_VERSIONS[major % GREASE_VERSIONS.size]
    }

    private fun shuffledBrands(
        major: Int,
        greaseVersion: String,
        productVersion: String
    ): List<Pair<String, String>> {
        val (greaseBrand, _) = greaseBrand(major)
        val base = listOf(
            greaseBrand to greaseVersion,
            "Chromium" to productVersion,
            "Google Chrome" to productVersion
        )
        val order = BRAND_ORDERS[major % BRAND_ORDERS.size]
        val out = arrayOfNulls<Pair<String, String>>(3)
        for (i in 0 until 3) out[order[i]] = base[i]
        return out.map { it!! }
    }

    /** navigator.userAgentData.brands for a claimed [major]. */
    fun uaBrandList(major: Int): List<Pair<String, String>> =
        shuffledBrands(major, greaseBrand(major).second, "$major")

    /**
     * The fullVersionList for a claimed [major] / [fullVersion]:
     * same seed, same order; the GREASE entry's full version
     * is its major version padded to four parts, exactly as
     * GetProcessedGreasedBrandVersion produces it.
     */
    fun uaFullVersionList(
        major: Int,
        fullVersion: String
    ): List<Pair<String, String>> = shuffledBrands(
        major, greaseBrand(major).second + ".0.0.0", fullVersion
    )

    private const val CHROME_TAIL =
        ") AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$CHROME_FULL_VERSION Mobile Safari/537.36"

    private fun ua(model: String): String =
        "Mozilla/5.0 (Linux; Android 14; $model" + CHROME_TAIL

    // navigator.platform (v0.192.0, verified): "Linux
    // armv8l" is what real Android Chrome reports — on the
    // Pixel 8 included. It is a frozen legacy string, NOT a
    // 32-bit tell: the 64-bitness of the story lives in the
    // UA-CH architecture hints below. (A FingerprintJS-style
    // report flagging this string as a 32-bit feature is
    // misreading it; "fixing" it to "Linux aarch64" would
    // make the profile the odd one out among real phones.)
    const val PLATFORM: String = "Linux armv8l"

    // UA Client Hints answers (v0.192.0): the low-entropy
    // platform is "Android"; the high-entropy architecture
    // pair is "arm"/"64" on every arm64 phone in the
    // library. Single-sourced here so the injected script,
    // the consistency rules and the self-check probe all
    // read the same contract instead of three literals.
    const val UA_PLATFORM: String = "Android"
    const val UA_ARCHITECTURE: String = "arm"
    const val UA_BITNESS: String = "64"

    // Stock font family sets (v0.174.0). The base set is what
    // every Android device in the library ships; each vendor
    // adds its own UI families on top. Family names only — the
    // enumeration surface (document.fonts.check) answers from
    // these lists; see FpDevice.fonts.
    private val BASE_FONTS = listOf(
        "Roboto", "Roboto Condensed",
        "Noto Sans", "Noto Serif",
        "Noto Sans CJK JP", "Noto Sans CJK KR",
        "Noto Sans CJK SC", "Noto Sans CJK TC",
        "Noto Serif CJK JP", "Noto Serif CJK KR",
        "Noto Serif CJK SC", "Noto Serif CJK TC",
        "Droid Sans Mono"
    )
    private val SAMSUNG_FONTS = BASE_FONTS + listOf("SamsungOne")
    private val GOOGLE_FONTS = BASE_FONTS + listOf(
        "Google Sans", "Google Sans Text"
    )

    /**
     * Every family name the injected script treats as a KNOWN
     * system font (v0.174.0): the union of both vendors' stock
     * sets plus other Android vendors' published UI font names
     * that no device in the library ships. A fonts.check() probe
     * naming a known family is answered from the picked device's
     * own set (present → true, absent → false); a probe naming
     * anything else (a page's webfont, an obscure family) falls
     * through to the engine's real answer untouched.
     */
    val KNOWN_FONT_FAMILIES: List<String> =
        (SAMSUNG_FONTS + GOOGLE_FONTS + listOf(
            "MiSans", "HarmonyOS Sans", "OPPO Sans"
        )).distinct()

    // GPU capability tables, shared by every device carrying that
    // GPU class (v0.145.0 values, moved here in v0.146.0).
    private val GL_ADRENO_750 = FpWebGlParams(
        maxTextureSize = 16384, maxCubeMapTextureSize = 16384,
        maxRenderbufferSize = 16384, maxViewportDim = 16384,
        aliasedPointSizeMax = 1024f, aliasedLineWidthMax = 8f,
        maxVertexAttribs = 32, maxTextureImageUnits = 32,
        maxVertexTextureImageUnits = 16,
        maxCombinedTextureImageUnits = 96,
        maxFragmentUniformVectors = 224, maxVertexUniformVectors = 256,
        maxVaryingVectors = 31
    )
    private val GL_ADRENO_740 = FpWebGlParams(
        maxTextureSize = 16384, maxCubeMapTextureSize = 16384,
        maxRenderbufferSize = 16384, maxViewportDim = 16384,
        aliasedPointSizeMax = 1024f, aliasedLineWidthMax = 8f,
        maxVertexAttribs = 32, maxTextureImageUnits = 32,
        maxVertexTextureImageUnits = 16,
        maxCombinedTextureImageUnits = 96,
        maxFragmentUniformVectors = 224, maxVertexUniformVectors = 256,
        maxVaryingVectors = 31
    )
    private val GL_MALI_G715 = FpWebGlParams(
        maxTextureSize = 16384, maxCubeMapTextureSize = 16384,
        maxRenderbufferSize = 16384, maxViewportDim = 16384,
        aliasedPointSizeMax = 511f, aliasedLineWidthMax = 1f,
        maxVertexAttribs = 16, maxTextureImageUnits = 32,
        maxVertexTextureImageUnits = 16,
        maxCombinedTextureImageUnits = 64,
        maxFragmentUniformVectors = 224, maxVertexUniformVectors = 256,
        maxVaryingVectors = 16
    )
    private val GL_MALI_G68 = FpWebGlParams(
        maxTextureSize = 16384, maxCubeMapTextureSize = 16384,
        maxRenderbufferSize = 16384, maxViewportDim = 16384,
        aliasedPointSizeMax = 511f, aliasedLineWidthMax = 1f,
        maxVertexAttribs = 16, maxTextureImageUnits = 16,
        maxVertexTextureImageUnits = 16,
        maxCombinedTextureImageUnits = 48,
        maxFragmentUniformVectors = 224, maxVertexUniformVectors = 256,
        maxVaryingVectors = 16
    )

    // The model library. Devices repeat across regions where the
    // same model is sold there (regional UA build-model suffixes
    // differ where they really do: S911B outside the US).
    // One deliberate exception (v0.194.0 geometry/silicon audit):
    // the Galaxy S24's B build (SM-S921B) is Exynos 2400 silicon
    // — TEN cores and a Samsung Xclipse 940 GPU — whose WebGL
    // renderer string, WebGPU identity and capability caps have
    // no verified public values we could pin honestly. The
    // library therefore carries the Snapdragon U build in every
    // region (an imported unit is an ordinary sight in SG/TW):
    // every detector-visible number then stays a verified one,
    // instead of an Adreno surface bolted onto Exynos silicon
    // with the wrong core count — the contradiction a spec-sheet
    // cross-check reads first. Revisit if verified Xclipse
    // surface values ever surface.
    private fun galaxyS24(model: String, delta: Int) = FpDevice(
        id = model, deviceModel = "Samsung Galaxy S24", uaModel = model,
        userAgent = ua(model), screenWidth = 360, screenHeight = 780,
        devicePixelRatio = 3.0, hardwareConcurrency = 8, deviceMemory = 8,
        webGlVendor = "Qualcomm", webGlRenderer = "Adreno (TM) 750",
        webGl = GL_ADRENO_750,
        webGpuVendor = "qualcomm", webGpuArchitecture = "adreno-7xx",
        fonts = SAMSUNG_FONTS,
        seedDelta = delta
    )

    private fun galaxyS24Plus(delta: Int) = FpDevice(
        id = "SM-S926U", deviceModel = "Samsung Galaxy S24+",
        uaModel = "SM-S926U", userAgent = ua("SM-S926U"),
        // The Plus panel is 1440×3120, but the stock render
        // mode is FHD+ (1080×2340) at density 450 (DPR 2.8125)
        // — the browser-visible screen is 384×832 (public
        // viewport references agree: Blisk / pxtovw device
        // tables). The U build is the Snapdragon one (Adreno
        // 750), carried in every region under the same
        // imported-unit rationale as the base S24 above: the
        // international S24+ is Exynos 2400 / Xclipse 940,
        // whose detector-visible surface has no verified
        // public values.
        screenWidth = 384, screenHeight = 832,
        devicePixelRatio = 2.8125, hardwareConcurrency = 8,
        deviceMemory = 8,
        webGlVendor = "Qualcomm", webGlRenderer = "Adreno (TM) 750",
        webGl = GL_ADRENO_750,
        webGpuVendor = "qualcomm", webGpuArchitecture = "adreno-7xx",
        fonts = SAMSUNG_FONTS,
        seedDelta = delta
    )

    private fun galaxyS23(model: String, delta: Int) = FpDevice(
        id = model, deviceModel = "Samsung Galaxy S23", uaModel = model,
        userAgent = ua(model), screenWidth = 360, screenHeight = 780,
        devicePixelRatio = 3.0, hardwareConcurrency = 8, deviceMemory = 8,
        webGlVendor = "Qualcomm", webGlRenderer = "Adreno (TM) 740",
        webGl = GL_ADRENO_740,
        webGpuVendor = "qualcomm", webGpuArchitecture = "adreno-7xx",
        fonts = SAMSUNG_FONTS,
        seedDelta = delta
    )

    private fun pixel8(delta: Int) = FpDevice(
        id = "Pixel 8", deviceModel = "Google Pixel 8",
        uaModel = "Pixel 8", userAgent = ua("Pixel 8"),
        screenWidth = 412, screenHeight = 915, devicePixelRatio = 2.625,
        // Tensor G3 is a NINE-core part (1+4+4); a Pixel 8
        // reports hardwareConcurrency 9, not 8 (corrected in
        // v0.162.0 — the core count is public spec-sheet data
        // and one of the first numbers a cross-check reads).
        hardwareConcurrency = 9, deviceMemory = 8,
        webGlVendor = "ARM",
        webGlRenderer = "ANGLE (ARM, Mali-G715s MC10, OpenGL ES 3.2)",
        webGl = GL_MALI_G715,
        webGpuVendor = "arm", webGpuArchitecture = "valhall",
        fonts = GOOGLE_FONTS,
        seedDelta = delta
    )

    private fun pixel8Pro(delta: Int) = FpDevice(
        id = "Pixel 8 Pro", deviceModel = "Google Pixel 8 Pro",
        uaModel = "Pixel 8 Pro", userAgent = ua("Pixel 8 Pro"),
        // The Pro's panel is 1344×2992 at DPR 3.0 — CSS screen
        // 448×997, NOT the base Pixel 8's 412×915 (corrected in
        // v0.162.0; it previously borrowed the smaller phone's
        // geometry, a spec-sheet check away from exposure).
        screenWidth = 448, screenHeight = 997, devicePixelRatio = 3.0,
        // 12 GB of RAM on the spec sheet, but the Device Memory
        // API buckets and caps at 8 — the page-visible value is 8.
        // Tensor G3: nine cores, like the base Pixel 8.
        hardwareConcurrency = 9, deviceMemory = 8,
        webGlVendor = "ARM",
        webGlRenderer = "ANGLE (ARM, Mali-G715s MC10, OpenGL ES 3.2)",
        webGl = GL_MALI_G715,
        webGpuVendor = "arm", webGpuArchitecture = "valhall",
        fonts = GOOGLE_FONTS,
        seedDelta = delta
    )

    private fun pixel8a(delta: Int) = FpDevice(
        id = "Pixel 8a", deviceModel = "Google Pixel 8a",
        uaModel = "Pixel 8a", userAgent = ua("Pixel 8a"),
        // Same panel and density as the Pixel 8 (1080×2400 at
        // DPR 2.625 → 412×915) and the same Tensor G3 silicon
        // (nine cores, Mali-G715s MC10), so the whole surface
        // is the Pixel 8's; only the model token differs.
        // Public spec sheets (Google / GSMArena) agree on
        // every number here.
        screenWidth = 412, screenHeight = 915, devicePixelRatio = 2.625,
        hardwareConcurrency = 9, deviceMemory = 8,
        webGlVendor = "ARM",
        webGlRenderer = "ANGLE (ARM, Mali-G715s MC10, OpenGL ES 3.2)",
        webGl = GL_MALI_G715,
        webGpuVendor = "arm", webGpuArchitecture = "valhall",
        fonts = GOOGLE_FONTS,
        seedDelta = delta
    )

    private fun pixel9(delta: Int) = FpDevice(
        id = "Pixel 9", deviceModel = "Google Pixel 9",
        uaModel = "Pixel 9", userAgent = ua("Pixel 9"),
        // Tensor G4: EIGHT cores (1+3+4 — one fewer than the
        // G3's nine, a spec-sheet fact a cross-check reads
        // early) and a Mali-G715 MC7. The panel is 1080×2424
        // at DPR 2.625 → 412×924 (public viewport references).
        // The capability table is the G715 family's, carried
        // over exactly as the Pixel 7a entry carries it for
        // the G710 string — family-level design values, not
        // diffed against a physical Pixel 9 (same standing
        // caveat as FP-LIE-12).
        screenWidth = 412, screenHeight = 924, devicePixelRatio = 2.625,
        hardwareConcurrency = 8, deviceMemory = 8,
        webGlVendor = "ARM",
        webGlRenderer = "ANGLE (ARM, Mali-G715 MC7, OpenGL ES 3.2)",
        webGl = GL_MALI_G715,
        webGpuVendor = "arm", webGpuArchitecture = "valhall",
        fonts = GOOGLE_FONTS,
        seedDelta = delta
    )

    private fun pixel7(delta: Int) = FpDevice(
        id = "Pixel 7", deviceModel = "Google Pixel 7",
        uaModel = "Pixel 7", userAgent = ua("Pixel 7"),
        // Tensor G2 (eight cores) and the same Mali-G710 MC10
        // + 1080×2400 @ 2.625 panel story as the Pixel 7a
        // below; the UA claims Android 14, the version this
        // device normally runs today (the 7a entry makes the
        // same claim on the same basis).
        screenWidth = 412, screenHeight = 915, devicePixelRatio = 2.625,
        hardwareConcurrency = 8, deviceMemory = 8,
        webGlVendor = "ARM",
        webGlRenderer = "ANGLE (ARM, Mali-G710 MC10, OpenGL ES 3.2)",
        webGl = GL_MALI_G715,
        webGpuVendor = "arm", webGpuArchitecture = "valhall",
        fonts = GOOGLE_FONTS,
        seedDelta = delta
    )

    private fun pixel7a(delta: Int) = FpDevice(
        id = "Pixel 7a", deviceModel = "Google Pixel 7a",
        uaModel = "Pixel 7a", userAgent = ua("Pixel 7a"),
        screenWidth = 412, screenHeight = 915, devicePixelRatio = 2.625,
        hardwareConcurrency = 8, deviceMemory = 8,
        webGlVendor = "ARM",
        webGlRenderer = "ANGLE (ARM, Mali-G710 MC10, OpenGL ES 3.2)",
        // The G710 is the G715's immediate predecessor class; the
        // capability table is carried over (recorded in the
        // v0.146.0 checkpoint chapter, not diffed on hardware).
        webGl = GL_MALI_G715,
        webGpuVendor = "arm", webGpuArchitecture = "valhall",
        fonts = GOOGLE_FONTS,
        seedDelta = delta
    )

    private fun galaxyA54(delta: Int) = FpDevice(
        id = "SM-A546B", deviceModel = "Samsung Galaxy A54",
        uaModel = "SM-A546B", userAgent = ua("SM-A546B"),
        screenWidth = 412, screenHeight = 891, devicePixelRatio = 2.625,
        hardwareConcurrency = 8, deviceMemory = 8,
        webGlVendor = "ARM",
        webGlRenderer = "ANGLE (ARM, Mali-G68, OpenGL ES 3.2)",
        webGl = GL_MALI_G68,
        webGpuVendor = "arm", webGpuArchitecture = "valhall",
        fonts = SAMSUNG_FONTS,
        seedDelta = delta
    )

    val UNITED_STATES = FingerprintProfile(
        regionId = "US",
        regionLabel = "美国",
        language = "en-US",
        languageOptions = listOf("en-US", "es-US"),
        noiseSeed = 1401,
        batteryLevel = 0.82,
        batteryCharging = false,
        dateFormatSample = "11/25/2025",
        voices = listOf(
            FpVoice("English (United States)", "en-US", isDefault = true),
            FpVoice("English (United Kingdom)", "en-GB"),
            FpVoice("Español (Estados Unidos)", "es-US")
        ),
        colorGamut = "p3",
        dynamicRangeHigh = true,
        connectionRtt = 50,
        connectionDownlink = 10.0,
        timezones = listOf(
            FpTimezone(
                "America/New_York", "东部时间", "纽约",
                40.7128, -74.0060, "Eastern Standard Time",
                "Eastern Daylight Time"
            ),
            FpTimezone(
                "America/Chicago", "中部时间", "芝加哥",
                41.8781, -87.6298, "Central Standard Time",
                "Central Daylight Time"
            ),
            FpTimezone(
                "America/Denver", "山地时间", "丹佛",
                39.7392, -104.9903, "Mountain Standard Time",
                "Mountain Daylight Time"
            ),
            FpTimezone(
                "America/Los_Angeles", "太平洋时间", "洛杉矶",
                34.0522, -118.2437, "Pacific Standard Time",
                "Pacific Daylight Time"
            )
        ),
        devices = listOf(
            galaxyS24("SM-S921U", 0),
            galaxyS23("SM-S911U", 1),
            pixel8Pro(2),
            pixel8(3),
            pixel8a(4),
            pixel9(5),
            galaxyS24Plus(6),
            pixel7(7)
        )
    )

    val JAPAN = FingerprintProfile(
        regionId = "JP",
        regionLabel = "日本",
        language = "ja-JP",
        languageOptions = listOf("ja-JP"),
        noiseSeed = 1402,
        batteryLevel = 0.67,
        batteryCharging = false,
        dateFormatSample = "2025/11/25",
        voices = listOf(
            FpVoice("日本語", "ja-JP", isDefault = true),
            FpVoice("English (United States)", "en-US"),
            FpVoice("中文 (普通话)", "zh-CN")
        ),
        colorGamut = "p3",
        dynamicRangeHigh = true,
        connectionRtt = 45,
        connectionDownlink = 10.0,
        timezones = listOf(
            FpTimezone(
                "Asia/Tokyo", "日本时间", "东京",
                35.6762, 139.6503, "Japan Standard Time"
            )
        ),
        devices = listOf(
            pixel8(0),
            pixel8Pro(1),
            pixel7a(2),
            galaxyS23("SM-S911B", 3),
            pixel8a(4),
            pixel9(5),
            galaxyS24Plus(6),
            pixel7(7)
        )
    )

    val SINGAPORE = FingerprintProfile(
        regionId = "SG",
        regionLabel = "新加坡",
        language = "en-SG",
        languageOptions = listOf("en-SG", "zh-CN", "ms-MY", "ta-IN"),
        noiseSeed = 1403,
        batteryLevel = 0.91,
        batteryCharging = true,
        dateFormatSample = "25/11/2025",
        voices = listOf(
            FpVoice("English (United States)", "en-US", isDefault = true),
            FpVoice("中文 (普通话)", "zh-CN"),
            FpVoice("Bahasa Melayu", "ms-MY"),
            FpVoice("Tamil", "ta-IN")
        ),
        colorGamut = "p3",
        dynamicRangeHigh = true,
        connectionRtt = 35,
        connectionDownlink = 10.0,
        timezones = listOf(
            FpTimezone(
                "Asia/Singapore", "新加坡时间", "新加坡",
                1.3521, 103.8198, "Singapore Standard Time"
            )
        ),
        devices = listOf(
            galaxyS23("SM-S911B", 0),
            galaxyS24("SM-S921U", 1),
            pixel8Pro(2),
            pixel8(3),
            pixel8a(4),
            pixel9(5),
            galaxyS24Plus(6),
            pixel7(7)
        )
    )

    val TAIWAN = FingerprintProfile(
        regionId = "TW",
        regionLabel = "台湾地区",
        language = "zh-TW",
        languageOptions = listOf("zh-TW"),
        noiseSeed = 1404,
        batteryLevel = 0.74,
        batteryCharging = false,
        dateFormatSample = "2025/11/25",
        voices = listOf(
            FpVoice("中文 (台灣)", "zh-TW", isDefault = true),
            FpVoice("English (United States)", "en-US"),
            FpVoice("中文 (普通话)", "zh-CN")
        ),
        colorGamut = "p3",
        dynamicRangeHigh = true,
        connectionRtt = 50,
        connectionDownlink = 9.2,
        timezones = listOf(
            FpTimezone(
                "Asia/Taipei", "台北时间", "台北",
                25.0330, 121.5654, "Taipei Standard Time"
            )
        ),
        devices = listOf(
            galaxyA54(0),
            galaxyS24("SM-S921U", 1),
            pixel8(2),
            pixel7a(3),
            pixel8a(4),
            pixel9(5),
            galaxyS24Plus(6),
            pixel7(7)
        )
    )

    /** All regions, in picker display order. */
    val all: List<FingerprintProfile> =
        listOf(UNITED_STATES, JAPAN, SINGAPORE, TAIWAN)

    /** The region [id], or the first region when unknown/null. */
    fun region(id: String?): FingerprintProfile =
        all.firstOrNull { it.regionId == id } ?: all.first()

    /**
     * The correlation-rule layer (v0.183.0): fingerprint-suite-
     * style cross-field rules, encoded as a pure checker. Each
     * rule names a contradiction a cross-examining detector
     * could spot by comparing two surfaces of the same story
     * (WebGL renderer against WebGPU identity, UA against the
     * model, the font shelf against the vendor, caps against
     * each other). Returns the broken rules' descriptions —
     * empty means consistent. The consistency tests run this
     * over the whole library (must stay empty) and over
     * hand-broken copies (must be caught), so a future device
     * added with a mismatched GPU or shelf fails CI instead
     * of shipping. Two standing invariants are encoded as
     * rules too: the plugins/pdfViewerEnabled pair must agree
     * (both "no inline viewer" — the state the mode honestly
     * presents, since a PDF navigation here downloads), and
     * screen.orientation is deliberately NOT ruled — it
     * follows the host's real posture, which is the correct
     * answer for a portrait phone profile on a portrait phone.
     */
    fun violations(
        profile: FingerprintProfile,
        device: FpDevice
    ): List<String> {
        val out = mutableListOf<String>()
        // GPU family: WebGL renderer <-> WebGPU identity.
        val isAdreno = device.webGlRenderer.contains("Adreno")
        val isMali = device.webGlRenderer.contains("Mali")
        if (!isAdreno && !isMali) {
            out += "WebGL renderer names an unknown GPU family"
        }
        if (isAdreno && (device.webGpuVendor != "qualcomm" ||
                !device.webGpuArchitecture.startsWith("adreno"))
        ) {
            out += "Adreno renderer but WebGPU identity is not " +
                "qualcomm/adreno"
        }
        if (isMali && (device.webGpuVendor != "arm" ||
                device.webGpuArchitecture != "valhall")
        ) {
            out += "Mali renderer but WebGPU identity is not " +
                "arm/valhall"
        }
        // UA <-> model.
        if (!device.userAgent.contains(device.uaModel)) {
            out += "UA does not carry the device model token"
        }
        if (!device.userAgent.contains("Android") ||
            !device.userAgent.contains("Chrome/")
        ) {
            out += "UA is not an Android Chrome UA"
        }
        // Font shelf <-> vendor (by model-id prefix, the same
        // read the script payload documents).
        val isSamsung = device.id.startsWith("SM-")
        val isPixel = device.id.startsWith("Pixel")
        if (isSamsung && "SamsungOne" !in device.fonts) {
            out += "Galaxy device without SamsungOne on its shelf"
        }
        if (isPixel && "Google Sans" !in device.fonts) {
            out += "Pixel device without Google Sans on its shelf"
        }
        if (!isSamsung && "SamsungOne" in device.fonts) {
            out += "Non-Galaxy device claiming SamsungOne"
        }
        if (!isPixel && "Google Sans" in device.fonts) {
            out += "Non-Pixel device claiming Google Sans"
        }
        // Screen geometry sanity.
        if (device.screenWidth >= device.screenHeight) {
            out += "Screen geometry is not portrait"
        }
        if (device.devicePixelRatio < 2.0 ||
            device.devicePixelRatio > 4.0
        ) {
            out += "DPR outside the plausible phone band"
        }
        // WebGL caps coherence.
        if (device.webGl.maxCubeMapTextureSize >
            device.webGl.maxTextureSize
        ) {
            out += "Cube-map cap exceeds the 2D texture cap"
        }
        if (device.webGl.maxCombinedTextureImageUnits <
            device.webGl.maxTextureImageUnits
        ) {
            out += "Combined texture units below the fragment pool"
        }
        if (device.webGl.maxViewportDim <
            maxOf(device.screenWidth, device.screenHeight)
        ) {
            out += "Max viewport below the screen's long side"
        }
        // Compute/memory plausibility.
        if (device.hardwareConcurrency !in 4..12) {
            out += "Core count outside the plausible phone band"
        }
        if (device.deviceMemory !in 2..16) {
            out += "Device memory outside the plausible band"
        }
        // Platform / UA-CH agreement (v0.192.0): the frozen
        // navigator.platform string and the high-entropy
        // architecture pair are constants of the Android
        // Chrome story; pin them here so a future edit
        // cannot drift one surface away from the others.
        if (PLATFORM != "Linux armv8l") {
            out += "navigator.platform is not the Android " +
                "Chrome frozen value"
        }
        if (UA_PLATFORM != "Android" ||
            UA_ARCHITECTURE != "arm" || UA_BITNESS != "64"
        ) {
            out += "UA-CH platform/architecture/bitness off " +
                "the Android arm64 contract"
        }
        // Region-side agreements.
        if (profile.language !in profile.languageOptions) {
            out += "Region default language not in its own options"
        }
        if (profile.voices.isEmpty() ||
            !profile.voices.first().lang.startsWith(
                profile.language.substringBefore('-')
            )
        ) {
            out += "Voices do not lead with the region's language"
        }
        if (profile.timezones.isEmpty() || profile.devices.isEmpty()) {
            out += "Region with an empty zone or device library"
        }
        return out
    }

    /** The same rules over a fully resolved combination. */
    fun violations(resolved: ResolvedFingerprint): List<String> {
        val out = violations(
            resolved.profile, resolved.device
        ).toMutableList()
        if (resolved.profile.timezones.none {
                it.id == resolved.timezone.id
            }
        ) {
            out += "Resolved zone is not in the region's set"
        }
        if (resolved.profile.devices.none {
                it.id == resolved.device.id
            }
        ) {
            out += "Resolved device is not in the region's library"
        }
        if (resolved.language !in resolved.profile.languageOptions) {
            out += "Resolved language is not in the region's options"
        }
        if (resolved.languages.firstOrNull() != resolved.language) {
            out += "Language chain does not lead with the language"
        }
        return out
    }

    /**
     * navigator.languages for a primary [language]: the primary,
     * then the fallbacks a real device in that language community
     * carries — the base language and English behind non-English
     * primaries, en-US and generic en behind English variants.
     * Pinned by FingerprintProfilesTest (v0.145.0: never a lone
     * entry, the failure the real-device report showed).
     */
    fun languagesFor(language: String): List<String> {
        val out = mutableListOf(language)
        if (language == "en-US") {
            out.add("en")
            return out
        }
        if (language.startsWith("en-")) {
            out.add("en-US")
            out.add("en")
            return out
        }
        val base = language.substringBefore('-')
        if (base != language) out.add(base)
        out.add("en-US")
        out.add("en")
        return out.distinct()
    }

    /**
     * Serialise saved combinations for export (v0.197.0): a
     * small wrapped document so the file names its own kind
     * and version instead of being a bare array a future format
     * change could silently misread.
     */
    fun customProfilesToJson(
        entries: List<CustomFingerprint>
    ): String {
        val arr = org.json.JSONArray()
        for (item in entries) {
            arr.put(item.toJson())
        }
        return org.json.JSONObject()
            .put("app", "TuxunBrowse")
            .put("kind", "fingerprint-profiles")
            .put("version", 1)
            .put("profiles", arr)
            .toString()
    }

    /** Most combinations one imported file may contribute. */
    const val MAX_CUSTOM_PROFILE_IMPORT = 200

    /**
     * Parse an exported combinations file (v0.197.0). Accepts
     * the wrapped document and, leniently, a bare array in the
     * same entry shape. Entries naming an unknown region are
     * dropped (a combination from a build with other regions
     * must not resolve into a cross-region mix); the remaining
     * ids are NOT validated further — applying an entry goes
     * through the same bounded resolve as everything else, so
     * a stale device or language degrades to the region
     * default. Duplicates (same four ids) collapse, and the
     * result is capped at [MAX_CUSTOM_PROFILE_IMPORT] entries
     * (v0.207.0).
     */
    fun parseCustomProfiles(
        raw: String?
    ): List<CustomFingerprint> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = try {
            val trimmed = raw.trim()
            if (trimmed.startsWith("[")) {
                org.json.JSONArray(trimmed)
            } else {
                org.json.JSONObject(trimmed)
                    .optJSONArray("profiles")
                    ?: return emptyList()
            }
        } catch (t: Throwable) {
            return emptyList()
        }
        val knownRegions = all.map { it.regionId }.toSet()
        val out = mutableListOf<CustomFingerprint>()
        // Entry cap + set-based dedupe (v0.207.0 malformed-input
        // sweep): this loop used to run unbounded with a linear
        // duplicate scan per entry — O(n²) over however many
        // entries a file claims, so a bloated or crafted export
        // (hundreds of thousands of tiny entries, well under the
        // import char cap) kept the parse busy effectively
        // forever. A hand-kept combination list is a handful of
        // entries; the cap sits far above real use, and the
        // import toast reports how many actually landed.
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            if (out.size >= MAX_CUSTOM_PROFILE_IMPORT) break
            val obj = arr.optJSONObject(i) ?: continue
            val regionId = obj.optString("r")
            if (regionId !in knownRegions) continue
            val entry = CustomFingerprint(
                regionId = regionId,
                deviceId = obj.optString("d"),
                timezoneId = obj.optString("t"),
                language = obj.optString("l"),
                label = obj.optString("label"),
                seed = obj.optInt("s", 0)
            )
            val key = listOf(
                entry.regionId, entry.deviceId,
                entry.timezoneId, entry.language,
                entry.seed.toString()
            ).joinToString("")
            if (!seen.add(key)) continue
            out += entry
        }
        return out
    }

    /**
     * Resolve stored ids to the live combination. Every component
     * falls back INSIDE its own region's set — an unknown device
     * or a language from another region resolves to the region's
     * default, never to a cross-region mix (v0.146.0).
     */
    fun resolve(
        regionId: String?,
        timezoneId: String?,
        deviceId: String? = null,
        language: String? = null
    ): ResolvedFingerprint {
        val profile = region(regionId)
        return ResolvedFingerprint(
            profile = profile,
            timezone = profile.timezone(timezoneId),
            device = profile.device(deviceId),
            language = profile.languageOrDefault(language)
        )
    }
}
