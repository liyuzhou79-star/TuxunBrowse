package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.FingerprintProfiles
import com.tuxunbrowse.android.engine.FingerprintScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fingerprint payload (v0.144.0) carries the resolved
 * profile's own values into the page — and nothing from another
 * profile. Pure string assembly, so the checks are exact.
 */
class FingerprintScriptTest {

    @Test
    fun payloadCarriesTheResolvedProfile() {
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", "America/New_York")
        )
        assertTrue(payload.contains("America/New_York"))
        assertTrue(payload.contains("Eastern Standard Time"))
        assertTrue(payload.contains("SM-S921U"))
        assertTrue(payload.contains("Adreno (TM) 750"))
        assertTrue(payload.contains("en-US"))
        assertTrue(payload.contains("40.7128"))
        assertTrue(payload.contains("-74.006"))
        // The surface pieces are all in place.
        assertTrue(payload.contains("getTimezoneOffset"))
        assertTrue(payload.contains("getCurrentPosition"))
        assertTrue(payload.contains("getImageData"))
        assertTrue(payload.contains("0x9246"))
        // v0.149.0: the framebuffer readback carries noise too.
        assertTrue(payload.contains("readPixels"))
        // v0.150.0: colour depth and touch points are pinned too.
        assertTrue(payload.contains("colorDepth"))
        assertTrue(payload.contains("maxTouchPoints"))
        // v0.152.0: audio noise applies once per buffer (WeakMap).
        assertTrue(payload.contains("WeakMap"))
        // v0.157.0: the offscreen canvas path is noised too.
        assertTrue(payload.contains("OffscreenCanvasRenderingContext2D"))
        assertTrue(payload.contains("convertToBlob"))
        assertTrue(payload.contains("getChannelData"))
        assertTrue(payload.contains("getBoundingClientRect"))
        assertTrue(payload.contains("getBattery"))
        assertTrue(payload.contains("RTCPeerConnection"))
        assertTrue(payload.contains("userAgentData"))
        // Another region's identity must not leak in.
        assertFalse(payload.contains("Asia/Tokyo"))
        assertFalse(payload.contains("Pixel 8"))
    }

    @Test
    fun payloadHooksTheLocalDateFace() {
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", "Asia/Tokyo")
        )
        // v0.207.0: the local component face speaks for the
        // profile zone too — before this, only the offset and
        // toString did, and getHours()/toTimeString() answered
        // for the host zone, contradicting the claimed offset
        // whenever host and profile differed.
        for (name in listOf(
            "getFullYear", "getMonth", "getDate", "getDay",
            "getHours", "getMinutes", "getSeconds", "getYear",
            "setFullYear", "setMonth", "setDate", "setHours",
            "setMinutes", "setSeconds", "setYear",
            "toDateString", "toTimeString",
            "fpLocalDate", "fpFromLocal", "fpParse", "FpDate"
        )) {
            assertTrue("missing $name", payload.contains(name))
        }
    }

    @Test
    fun payloadFollowsThePickedZoneInsideTheRegion() {
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", "America/Los_Angeles")
        )
        assertTrue(payload.contains("America/Los_Angeles"))
        assertTrue(payload.contains("34.0522"))
        assertFalse(payload.contains("America/New_York"))
    }

    @Test
    fun payloadCarriesJapanInJapanese() {
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", null)
        )
        assertTrue(payload.contains("Asia/Tokyo"))
        assertTrue(payload.contains("ja-JP"))
        assertTrue(payload.contains("Mali-G715s"))
        assertTrue(payload.contains("35.6762"))
    }

    @Test
    fun payloadIsStableForTheSameProfile() {
        // v0.145.0: a real fingerprint browser's profile presents
        // the SAME fingerprint across sessions — the payload is a
        // pure function of the profile (seed is the profile's own
        // constant) and must contain no per-build randomness.
        val resolved = FingerprintProfiles.resolve("JP", null)
        assertEquals(
            FingerprintScript.payload(resolved),
            FingerprintScript.payload(resolved)
        )
        assertFalse(
            FingerprintScript.payload(resolved).contains("Math.random")
        )
    }

    @Test
    fun payloadCarriesTheV1450Surfaces() {
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", null)
        )
        // Voice list names the region's engine.
        assertTrue(payload.contains("getVoices"))
        assertTrue(payload.contains("日本語"))
        // WebGL capability table, not only the strings.
        assertTrue(payload.contains("3379"))
        assertTrue(payload.contains("16384"))
        // Panel, network and device-list stories.
        assertTrue(payload.contains("matchMedia"))
        assertTrue(payload.contains("color-gamut"))
        assertTrue(payload.contains("connection"))
        assertTrue(payload.contains("enumerateDevices"))
        // Font-metric scaling and UA-CH form factors.
        assertTrue(payload.contains("measureText"))
        assertTrue(payload.contains("formFactors"))
        // Japan observes no DST: no daylight name in the payload.
        assertTrue(payload.contains("DAYLIGHT_NAME = null"))
    }

    @Test
    fun payloadCarriesDaylightNamesForTheStates() {
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", "America/New_York")
        )
        assertTrue(payload.contains("Eastern Daylight Time"))
        // Taiwan's smaller GPU carries its own combined-unit cap.
        val tw = FingerprintScript.payload(
            FingerprintProfiles.resolve("TW", null)
        )
        assertTrue(tw.contains("35661: 48"))
    }

    @Test
    fun payloadFollowsThePickedDevice() {
        // v0.146.0: the model library pick drives the whole
        // hardware story — a Pixel picked inside the US region
        // reports the Pixel's UA, GPU strings and caps, and none
        // of the default Galaxy's identity leaks through.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve(
                "US", null, deviceId = "Pixel 8 Pro"
            )
        )
        assertTrue(payload.contains("Pixel 8 Pro"))
        assertTrue(payload.contains("Mali-G715s"))
        assertFalse(payload.contains("SM-S921U"))
        assertFalse(payload.contains("Adreno"))
        // …and the languages follow a picked in-region language.
        val spanish = FingerprintScript.payload(
            FingerprintProfiles.resolve(
                "US", null, language = "es-US"
            )
        )
        assertTrue(spanish.contains("'es-US','es','en-US','en'"))
    }

    @Test
    fun payloadCarriesTheWebGpuIdentity() {
        // v0.159.0: the WebGPU section ships in every payload,
        // with the picked device's GPU family — a Mali profile
        // must not carry the Qualcomm strings, and vice versa.
        val jp = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", null)
        )
        assertTrue(jp.contains("requestAdapter"))
        assertTrue(jp.contains("'arm'"))
        assertTrue(jp.contains("'valhall'"))
        assertFalse(jp.contains("qualcomm"))
        val us = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", null)
        )
        assertTrue(us.contains("'qualcomm'"))
        assertTrue(us.contains("'adreno-7xx'"))
        assertFalse(us.contains("valhall"))
    }

    @Test
    fun payloadCoversTheWholeIntlFamily() {
        // v0.163.0: every Intl constructor's default locale
        // must follow the profile, not only Date/NumberFormat —
        // Collator and PluralRules resolvedOptions were the
        // host-locale holes a thorough cross-check reads.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", null)
        )
        for (name in listOf(
            "Collator", "PluralRules", "RelativeTimeFormat",
            "ListFormat", "DisplayNames", "Segmenter"
        )) {
            assertTrue("missing Intl wrap: $name",
                payload.contains(name))
        }
    }

    @Test
    fun payloadUaVersionFollowsTheSharedConstant() {
        // v0.175.0: UA string, UA-CH brands and the full
        // version list all read the ONE version constant, at
        // the current stable channel — a stale build number
        // (6778) anywhere in the payload fails here.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", null)
        )
        assertTrue(
            payload.contains(
                FingerprintProfiles.CHROME_FULL_VERSION
            )
        )
        assertTrue(payload.contains("Chrome/142"))
        assertFalse(payload.contains("6778"))
        assertFalse(payload.contains("'131'"))
        // v0.176.0: the live path's host-followed combination
        // carries the HOST engine's version through the same
        // payload fields — UA string and UA-CH alike.
        val hostPayload = FingerprintScript.payload(
            FingerprintProfiles.withHostChrome(
                FingerprintProfiles.resolve("US", null),
                FingerprintProfiles.HostChrome(
                    "140", "140.0.7339.207"
                )
            )
        )
        assertTrue(hostPayload.contains("Chrome/140.0.7339.207"))
        assertTrue(hostPayload.contains("'140.0.7339.207'"))
    }

    @Test
    fun payloadCarriesTheStealthPass() {
        // v0.177.0: every installed wrapper is registered for
        // a native-looking toString, takes the original's
        // name/length, and lands non-enumerable like a native
        // method — the registry and its helpers must be in
        // every payload, ahead of the sections that use them.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", null)
        )
        assertTrue(payload.contains("FP_TOSTRING"))
        assertTrue(payload.contains("[native code]"))
        assertTrue(payload.contains("function fixFn("))
        assertTrue(payload.contains("function fixFnAs("))
        assertTrue(payload.contains("function setMethod("))
        assertTrue(payload.contains("fpFnToString"))
        // The registry is installed before the first section
        // that registers into it.
        assertTrue(
            payload.indexOf("FP_TOSTRING") <
                payload.indexOf("userAgentData")
        )
    }

    @Test
    fun payloadCarriesAudioStaticsAndShaderPrecision() {
        // v0.181.0: the AudioContext constructor story
        // (48000 by construction, maxChannelCount pinned 2)
        // and the shader-precision pins must ride along.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", null)
        )
        assertTrue(payload.contains("FpAudioContext"))
        assertTrue(payload.contains("sampleRate: 48000"))
        assertTrue(payload.contains("'maxChannelCount'"))
        assertTrue(payload.contains("getShaderPrecisionFormat"))
        assertTrue(payload.contains("Reflect.construct"))
    }

    @Test
    fun canvasNoiseIsOneSharedRule() {
        // v0.182.0 cross-path reconciliation: exactly ONE
        // noise rule definition rides in the payload, the 2D
        // paths delegate to it, readPixels calls it too, and
        // the old divergent readPixels rule (499-byte stride,
        // its own hash) is gone — same seed and buffer
        // position must give the same delta on every path.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", null)
        )
        assertTrue(payload.contains("function noiseBytes("))
        assertTrue(payload.contains("noiseBytes(img.data)"))
        assertTrue(payload.contains("noiseBytes(pixels)"))
        assertEquals(1, payload.split("% 211").size - 1)
        assertFalse(payload.contains("i += 499"))
        assertFalse(payload.contains("SEED * 31 + i * 11"))
    }

    @Test
    fun payloadCarriesTheFontShelf() {
        // v0.174.0: document.fonts.check answers known system
        // families from the picked device's stock shelf — the
        // US default Galaxy carries SamsungOne in its profile
        // set, the JP default Pixel carries Google Sans.
        val us = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", null)
        )
        assertTrue(us.contains("FontFaceSet"))
        assertTrue(us.contains("FP_FONT_SET"))
        assertTrue(us.contains("'samsungone': 1"))
        val jp = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", null)
        )
        assertTrue(jp.contains("'google sans': 1"))
        assertTrue(jp.contains("'google sans text': 1"))
    }

    @Test
    fun payloadCarriesLeakProofLiveWebRtc() {
        // v0.160.0: the WebRTC API stays present (a real Chrome
        // phone has it) with the leak paths closed — relay-only
        // ICE plus candidate filtering — and getUserMedia
        // refuses like an ungranted device instead of being
        // undefined.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", null)
        )
        assertTrue(payload.contains("iceTransportPolicy"))
        assertTrue(payload.contains("'relay'"))
        assertTrue(payload.contains("typ (host|srflx|prflx)"))
        assertTrue(payload.contains("NotAllowedError"))
        assertFalse(
            payload.contains("'RTCPeerConnection', undefined")
        )
        assertFalse(payload.contains("'getUserMedia', undefined"))
    }

    @Test
    fun chargingStoryMatchesTheProfile() {
        val sg = FingerprintScript.payload(
            FingerprintProfiles.resolve("SG", null)
        )
        assertTrue(sg.contains("def(b, 'charging', true)"))
        // v0.225.0: the level drifts slowly around the profile
        // base by (seed, hour bucket); chargingTime derives
        // from the DRIFTED level — 0 would only be true at a
        // full battery, and SG's story is charging at 0.91.
        assertTrue(sg.contains("var battBase = 0.91;"))
        assertTrue(sg.contains("Math.round((1 - battLevel) * 3600)"))
        assertTrue(sg.contains("battBucket"))
        assertTrue(sg.contains("def(b, 'level', battLevel)"))
        val us = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", null)
        )
        assertTrue(us.contains("def(b, 'charging', false)"))
        assertTrue(us.contains("var battBase = 0.82;"))
        // A discharging profile never claims a finite
        // chargingTime: the ternary's else arm is Infinity.
        assertTrue(us.contains(": Infinity);"))
    }

    // v0.165.0 startup audit: the payload is memoised per
    // resolved profile (it used to be re-assembled on the main
    // thread at every page start). Same profile -> the very same
    // string instance; a different profile -> its own payload;
    // switching back reproduces the first profile's bytes exactly.
    @Test
    fun payloadIsMemoisedForTheSameProfile() {
        val resolved = FingerprintProfiles.resolve("US", "America/New_York")
        val first = FingerprintScript.payload(resolved)
        val second = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", "America/New_York")
        )
        assertSame(first, second)
    }

    @Test
    fun payloadCacheDoesNotMixProfiles() {
        val us = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", "America/New_York")
        )
        val jp = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", "Asia/Tokyo")
        )
        assertNotSame(us, jp)
        assertTrue(jp.contains("Asia/Tokyo"))
        assertFalse(jp.contains("America/New_York"))
        assertTrue(us.contains("America/New_York"))
        assertFalse(us.contains("Asia/Tokyo"))
    }

    @Test
    fun payloadCacheRebuildAfterSwitchKeepsTheSameBytes() {
        val first = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", "America/New_York")
        )
        FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", "Asia/Tokyo")
        )
        val rebuilt = FingerprintScript.payload(
            FingerprintProfiles.resolve("US", "America/New_York")
        )
        assertEquals(first, rebuilt)
    }
    @Test
    fun platformContractIsTheAndroidChromeOne() {
        // v0.192.0: the frozen platform string and the
        // UA-CH architecture pair are the real Android
        // Chrome answers; a report calling "Linux armv8l"
        // a 32-bit tell is misreading a legacy constant.
        assertEquals("Linux armv8l", FingerprintProfiles.PLATFORM)
        assertEquals("Android", FingerprintProfiles.UA_PLATFORM)
        assertEquals("arm", FingerprintProfiles.UA_ARCHITECTURE)
        assertEquals("64", FingerprintProfiles.UA_BITNESS)
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", "Asia/Tokyo")
        )
        // Platform is pinned on the prototype AND the
        // instance; the UA-CH block reads the same
        // single-sourced constants.
        assertTrue(payload.contains("Linux armv8l"))
        assertTrue(payload.contains("architecture: 'arm'"))
        assertTrue(payload.contains("bitness: '64'"))
        assertTrue(payload.contains("platform: 'Android'"))
    }

    @Test
    fun halfCoveredFacesAreClosed() {
        // v0.208.0: the half-covered faces audit. Geolocation
        // answers are built on the real interface prototypes
        // (a plain literal failed instanceof and the string
        // tags — verified by running the section in Node
        // against stub interfaces), watch ids are unique and
        // clearWatch really cancels, the permissions query
        // agrees with the delivered position, and the two
        // stock-preference media queries answer for the stock
        // persona instead of the host OS.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", "Asia/Tokyo")
        )
        assertTrue(payload.contains("GeolocationCoordinates"))
        assertTrue(payload.contains("GeolocationPosition"))
        assertTrue(payload.contains("nextWatchId"))
        assertTrue(payload.contains("clearTimeout(watches[id])"))
        assertTrue(
            payload.contains(
                "fpPermissionStatus('geolocation', 'granted')"
            )
        )
        assertTrue(payload.contains("prefers-reduced-motion"))
        assertTrue(payload.contains("forced-colors"))
        // The notifications mapping the geolocation answer
        // now shares a builder with must still be in place.
        assertTrue(payload.contains("fpPermissionStatus("))
        assertTrue(payload.contains("'notifications'"))
    }

    @Test
    fun screenGeometryFollowsPosture() {
        // v0.192.0: the payload carries the dynamic
        // posture-aware screen getters, not a static pair.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", "Asia/Tokyo")
        )
        assertTrue(payload.contains("fpLandscape"))
        assertTrue(payload.contains("defDyn"))
        assertTrue(payload.contains("412"))
        assertTrue(payload.contains("915"))
    }

    @Test
    fun payloadBrandsFollowTheClaimedMajor() {
        // v0.210.0: the brand list is computed from the
        // claimed major (Chromium's seeded algorithm), not
        // the old frozen triple — a host-followed 157
        // combination carries 157's exact measured list,
        // GREASE spelling, version and order alike, in both
        // the low-entropy list and the full version list.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.withHostChrome(
                FingerprintProfiles.resolve("JP", null),
                FingerprintProfiles.HostChrome(
                    "157", "157.0.8103.50"
                )
            )
        )
        assertTrue(payload.contains(
            "{ brand: 'Not-A.Brand', version: '99' }"))
        assertTrue(payload.contains(
            "{ brand: 'Google Chrome', version: '157' }"))
        assertTrue(payload.contains(
            "{ brand: 'Not-A.Brand', version: '99.0.0.0' }"))
        assertTrue(payload.contains(
            "{ brand: 'Chromium', version: '157.0.8103.50' }"))
        // The frozen triple's fingerprints are gone: the
        // old GREASE spelling at '24' and Chromium-first
        // ordering for every version alike.
        assertFalse(payload.contains("'Not=A?Brand'"))
    }

    @Test
    fun sensorStreamPausesWithoutAudienceOrVisibility() {
        // v0.233.0 (startup/memory audit): the synthetic sensor
        // stream used to tick at 50 ms in every alive fingerprint
        // WebView whether or not the page was visible or anyone
        // was listening. The tick now serves only a visible
        // document with at least one type audience (registered
        // listener or on* handler). Behaviour verified against
        // the real payload in scratch/fp_audit_37 (14 checks:
        // hidden pause, per-type gating, stream shape intact).
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", null)
        )
        assertTrue(payload.contains("if (document.hidden) return;"))
        assertTrue(payload.contains(
            "listeners.deviceorientation.length > 0"))
        assertTrue(payload.contains(
            "listeners.deviceorientationabsolute.length > 0"))
        assertTrue(payload.contains(
            "listeners.devicemotion.length > 0"))
        assertTrue(payload.contains(
            "propHandlers.deviceorientation !== null"))
        assertTrue(payload.contains(
            "if (!wantOrientation && !wantAbsolute && !wantMotion) return;"))
        // The stream itself is unchanged for a visible page
        // with an audience: same cadence, same interval field.
        assertTrue(payload.contains("}, 50);"))
        assertTrue(payload.contains("interval: 50"))
    }

    @Test
    fun payloadCoversTheColdSurfaces() {
        // v0.210.0: downlinkMax joins the connection story,
        // the absolute orientation type joins the sensor
        // interception AND its synthetic stream, and
        // getGamepads answers the empty-slot array.
        val payload = FingerprintScript.payload(
            FingerprintProfiles.resolve("JP", null)
        )
        assertTrue(payload.contains("'downlinkMax', Infinity"))
        assertTrue(payload.contains("deviceorientationabsolute"))
        assertTrue(payload.contains("absolute: true"))
        assertTrue(payload.contains("getGamepads"))
        assertTrue(payload.contains("[null, null, null, null]"))
    }
}
