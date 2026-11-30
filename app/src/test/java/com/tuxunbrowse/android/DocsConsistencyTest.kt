package com.tuxunbrowse.android

import com.tuxunbrowse.android.data.GECKOVIEW_VERSION
import com.tuxunbrowse.android.engine.FingerprintProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Documentation drift pins from the v0.244.0 milestone sweep.
 *
 * The sweep found the public documents had quietly fallen
 * behind the code: the README badge and its "current version"
 * line still named v0.219.0 (24 versions stale), the package
 * size still said ~187 MB after the block lists grew it to
 * ~190 MB, the self-check was still described as "twenty-odd
 * probes" after growing to 44 rows, and the benchmark's
 * storage note still capped the library at 4 regions x 4
 * models after the v0.225.0 expansion to 8 per region. Each
 * number below is DERIVED from the live source of truth (the
 * build file, the profile library, the probe script), never
 * restated as a second hand-written copy — a future change
 * that moves a number must move the document in the same
 * push, or this test fails and says which line.
 */
class DocsConsistencyTest {

    private fun locateUpwards(rel: String): File {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val direct = File(dir, rel)
            if (direct.isFile) return direct
            dir = dir.parentFile
        }
        error("$rel not found upwards from ${System.getProperty("user.dir")}")
    }

    private fun buildVersionName(): String {
        val gradle = locateUpwards("app/build.gradle.kts").readText()
        val m = Regex("""versionName\s*=\s*"([0-9.]+)"""").find(gradle)
        return m?.groupValues?.get(1)
            ?: error("versionName not found in build.gradle.kts")
    }

    private fun readme(): String =
        locateUpwards("README.md").readText()

    @Test
    fun readmeVersionBadgeAndCurrentVersionMatchTheBuild() {
        val version = buildVersionName()
        val readme = readme()
        assertTrue(
            "README badge must name the build version v$version " +
                "(update the badge when bumping)",
            readme.contains("badge/Android-v$version-")
        )
        assertTrue(
            "README 'current version' line must link v$version " +
                "(update it when bumping)",
            readme.contains("releases/tag/v$version")
        )
    }

    @Test
    fun benchmarkComboCapMatchesTheModelLibrary() {
        val regions = FingerprintProfiles.all
        val perRegion = regions.map { it.devices.size }.toSet()
        assertEquals(
            "regions must share one library size for the " +
                "benchmark's single cap figure to be honest",
            1, perRegion.size
        )
        val expected = "（${regions.size} 地区 × ${perRegion.first()} 机型）"
        val benchmark = locateUpwards(
            "docs/FINGERPRINT_BENCHMARK.md"
        ).readText()
        assertTrue(
            "benchmark storage note must cap the library at " +
                "$expected (derived from FingerprintProfiles)",
            benchmark.contains(expected)
        )
    }

    @Test
    fun diagnosticsGeckoVersionMatchesTheShippedDependency() {
        // The diagnostics card's GeckoView row is the one value
        // on the About page that is NOT read live: it restates
        // the dependency version as a hand-kept constant
        // (GECKOVIEW_VERSION in Store.kt), because the running
        // app has no PackageManager-style read for its own
        // bundled engine. Hand-kept pairs drift exactly the way
        // the README numbers did before this file existed, so
        // the pair is pinned here: bump the dependency without
        // the constant (or the reverse) and CI says which side.
        val gradle = locateUpwards("app/build.gradle.kts").readText()
        val m = Regex(
            """org\.mozilla\.geckoview:geckoview:([0-9.]+)"""
        ).find(gradle)
        val dependency = m?.groupValues?.get(1)
            ?: error("geckoview dependency not found in build.gradle.kts")
        assertEquals(
            "GECKOVIEW_VERSION (diagnostics card) must equal the " +
                "shipped geckoview dependency version",
            dependency, GECKOVIEW_VERSION
        )
    }

    @Test
    fun readmeSelfCheckQuantifierMatchesTheProbeRows() {
        val app = locateUpwards(
            "app/src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
        ).readText()
        val probeStart = app.indexOf("private fun fpSelfCheckProbe")
        assertTrue(probeStart >= 0)
        // The probe script is one raw string; bound the scan
        // at the next top-level declaration after it.
        val probeEnd = app.indexOf(
            "\nprivate fun ", probeStart + 1
        ).let { if (it < 0) app.length else it }
        val probe = app.substring(probeStart, probeEnd)
        val rowNames = Regex("""row\('([^']+)'""")
            .findAll(probe)
            .map { it.groupValues[1] }
            .toSet()
        // Each probe grades exactly one row; try/catch twins
        // share the name, so the unique-name count is the
        // row count a user sees.
        val tensWord = when (rowNames.size / 10) {
            2 -> "二十多"
            3 -> "三十多"
            4 -> "四十多"
            5 -> "五十多"
            else -> error("probe rows ${rowNames.size} out of pinned range")
        }
        assertTrue(
            "README must describe the self-check as " +
                "${tensWord}项探针 (${rowNames.size} probe rows)",
            readme().contains("${tensWord}项探针")
        )
    }
}
