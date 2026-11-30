package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Concurrency rescan (v0.275.0). The audit re-read four faces:
 *
 * 1. Stored-table writers, thread by thread. Every table whose
 *    writes are a load-modify-save cycle was traced to its writer
 *    threads. All of them run on the main thread only — bookmarks,
 *    history, compat/desktop site lists, custom fingerprints, site
 *    permissions and both tab archives (debounced collectors and
 *    the ON_PAUSE settler are all main-thread) — EXCEPT two: the
 *    Gecko download records (added from the download copy executor,
 *    removed from the downloads screen's IO dispatcher) and the
 *    download origins (recorded on the main thread, pruned and
 *    removed on that same IO dispatcher). Two overlapping cycles
 *    on those tables silently lost one side's change. The five
 *    read-modify-write entry points now run under one class-level
 *    lock — class-level because the writers reach the tables
 *    through several Store instances, so an instance lock would
 *    not close the window. Pinned here by source shape.
 * 2. Tab collections: the tab/fingerprint/bookmark/history state
 *    lists are mutated only from main-thread paths — UI handlers,
 *    lifecycle observers and engine callbacks (WebViewClient on
 *    the main thread, GeckoView session delegates on the UI
 *    thread); the one background WebView callback
 *    (shouldInterceptRequest) posts its counter increment to the
 *    view's main thread, and the one JavascriptInterface posts to
 *    the main looper before touching state.
 * 3. Lazy singletons: GeckoHolder.ensure is @Synchronized,
 *    AdBlocker publishes its indexes through @Volatile fields
 *    behind a latch, the fingerprint payload cache double-checks
 *    under a monitor — no double-initialisation or half-built
 *    reads found.
 * 4. Counters and state machines: the blocked counter's five
 *    accesses stay under their instance lock (v0.139.0 — its
 *    writers all share the one shell Store instance), the Gecko
 *    download tracker's cross-thread fields are ConcurrentHashMap
 *    / AtomicLong / @Volatile by design, and the translate bridge
 *    re-posts every engine answer to the main handler before it
 *    touches state.
 */
class ConcurrencyRescanTest {

    private fun sourceOf(rel: String): String {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val direct = File(dir, rel)
            if (direct.isFile) return direct.readText()
            val inApp = File(dir, "app/$rel")
            if (inApp.isFile) return inApp.readText()
            dir = dir.parentFile
        }
        error("$rel not found from ${System.getProperty("user.dir")}")
    }

    private fun storeSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/data/Store.kt"
    )

    /** The body of one member function, up to the next member. */
    private fun functionBody(src: String, signature: String): String {
        val start = src.indexOf(signature)
        assertTrue("missing: $signature", start >= 0)
        val rest = src.substring(start)
        val next = rest.indexOf("\n    fun ", 1)
        val nextProp = rest.indexOf("\n    val ", 1)
        val nextVar = rest.indexOf("\n    var ", 1)
        val ends = listOf(next, nextProp, nextVar).filter { it > 0 }
        return if (ends.isEmpty()) rest else rest.substring(0, ends.min())
    }

    @Test
    fun downloadTablesLockExistsOnceOnTheClass() {
        val src = storeSource()
        assertEquals(
            1, src.split("private val downloadTablesLock = Any()").size - 1
        )
    }

    @Test
    fun geckoDownloadReadModifyWritesRunUnderTheLock() {
        val src = storeSource()
        assertTrue(
            functionBody(src, "fun addGeckoDownload(")
                .contains("synchronized(downloadTablesLock)")
        )
        assertTrue(
            functionBody(src, "fun removeGeckoDownload(")
                .contains("synchronized(downloadTablesLock)")
        )
    }

    @Test
    fun downloadOriginReadModifyWritesRunUnderTheLock() {
        val src = storeSource()
        assertTrue(
            functionBody(src, "fun recordDownloadOrigin(")
                .contains("synchronized(downloadTablesLock)")
        )
        assertTrue(
            functionBody(src, "fun removeDownloadOrigins(")
                .contains("synchronized(downloadTablesLock)")
        )
        assertTrue(
            functionBody(src, "fun pruneDownloadOrigins(")
                .contains("synchronized(downloadTablesLock)")
        )
    }

    @Test
    fun exactlyFiveWritersHoldTheDownloadTablesLock() {
        val src = storeSource()
        assertEquals(
            5, src.split("synchronized(downloadTablesLock)").size - 1
        )
    }

    @Test
    fun blockedCounterKeepsItsInstanceLock() {
        val src = storeSource()
        // Getter, note, restore, flush, reset — the v0.139.0 set.
        assertEquals(
            5, src.split("synchronized(blockedCounterLock)").size - 1
        )
    }
}
