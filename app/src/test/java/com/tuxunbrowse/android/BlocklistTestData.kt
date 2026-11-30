package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.AdBlocker
import java.io.File

/**
 * Shared access to the shipped blocklist assets for unit tests
 * (v0.229.0). The assets live under src/main/assets; following the
 * BackupKeyAccountingTest precedent, the file is located by
 * walking up from the test working directory and trying both the
 * module-relative and repo-relative shapes.
 */
object BlocklistTestData {

    fun assetLines(assetName: String): List<String> =
        assetFile(assetName).readLines().filter { it.isNotBlank() }

    /** The asset's raw bytes (the production loader's input). */
    fun assetBytes(assetName: String): ByteArray =
        assetFile(assetName).readBytes()

    private fun assetFile(assetName: String): File {
        val rel = "src/main/assets/$assetName"
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val direct = File(dir, rel)
            if (direct.isFile) return direct
            val inApp = File(dir, "app/$rel")
            if (inApp.isFile) return inApp
            dir = dir.parentFile
        }
        error("blocklist asset $assetName not found from " +
            System.getProperty("user.dir"))
    }

    @Volatile
    private var installed = false

    /**
     * Installs the shipped assets into [AdBlocker] exactly the way
     * the production loader does, once per test JVM.
     */
    @Synchronized
    fun ensureInstalled() {
        if (installed) return
        AdBlocker.installSets(
            assetLines(AdBlocker.STANDARD_ASSET),
            assetLines(AdBlocker.STRICT_ASSET)
        )
        installed = true
    }
}
