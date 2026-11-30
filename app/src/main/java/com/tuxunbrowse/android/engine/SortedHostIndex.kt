package com.tuxunbrowse.android.engine

/**
 * Read-only host set over one sorted text blob: the hosts of a
 * blocklist asset, one per line, in ascending order.
 *
 * Why not a HashSet: the shipped lists hold ~390k hosts, and
 * building a HashSet of them at cold start (read lines, allocate
 * a String per host, insert) took a second or two — during which
 * only the 40-entry hand-reviewed supplement could answer, so a
 * page opened immediately after install saw almost no blocking
 * (v0.231.0; a user testing right after the v0.229.0 update
 * measured supplement-only coverage). The index instead keeps
 * the asset bytes as they are and records each line's offset in
 * a single pass; a lookup is a binary search over those offsets.
 * Load drops to a byte read plus one linear pass, and memory
 * drops from ~390k String objects to the blob plus an IntArray.
 *
 * Ordering contract: lines compare by unsigned byte value,
 * which for the lowercase-ASCII hosts the lists contain is the
 * same as String.compareTo. The build script asserts the
 * assets are lowercase ASCII and sorted; unit tests pin the
 * index answering exactly like the equivalent Set.
 */
class SortedHostIndex private constructor(
    private val blob: ByteArray,
    private val offsets: IntArray
) {

    /** Number of hosts in the index. */
    val size: Int get() = offsets.size

    /** True when [host] is one of the indexed lines. */
    fun contains(host: String): Boolean {
        if (offsets.isEmpty()) return false
        val key = host.toByteArray(Charsets.UTF_8)
        var lo = 0
        var hi = offsets.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = compareLine(mid, key)
            when {
                cmp == 0 -> return true
                cmp < 0 -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        return false
    }

    /** The host stored at [index] (tests enumerate through it). */
    fun hostAt(index: Int): String {
        val start = offsets[index]
        var end = start
        while (end < blob.size && blob[end] != NEWLINE) end++
        return String(blob, start, end - start, Charsets.UTF_8)
    }

    /** Sign of (line [index] − [key]) in unsigned byte order. */
    private fun compareLine(index: Int, key: ByteArray): Int {
        val start = offsets[index]
        var end = start
        while (end < blob.size && blob[end] != NEWLINE) end++
        val lineLength = end - start
        val shared = minOf(lineLength, key.size)
        for (i in 0 until shared) {
            val a = blob[start + i].toInt() and 0xFF
            val b = key[i].toInt() and 0xFF
            if (a != b) return a - b
        }
        return lineLength - key.size
    }

    companion object {

        private const val NEWLINE: Byte = 10

        /**
         * Builds an index over [bytes] in one pass. The bytes
         * must be the hosts one per line in ascending order
         * (the shipped asset format); a trailing newline is
         * expected but not required.
         */
        fun fromBytes(bytes: ByteArray): SortedHostIndex {
            if (bytes.isEmpty()) {
                return SortedHostIndex(bytes, IntArray(0))
            }
            var lines = 0
            for (b in bytes) if (b == NEWLINE) lines++
            if (bytes[bytes.size - 1] != NEWLINE) lines++
            val offsets = IntArray(lines)
            var next = 0
            offsets[next++] = 0
            for (i in bytes.indices) {
                if (bytes[i] == NEWLINE && i + 1 < bytes.size) {
                    offsets[next++] = i + 1
                }
            }
            return SortedHostIndex(bytes, offsets)
        }

        /**
         * Builds an index from raw list lines (sorts and
         * de-duplicates them first). Used by unit tests to
         * install the shipped assets through the same matcher
         * the production loader uses.
         */
        fun fromLines(lines: Collection<String>): SortedHostIndex {
            val sorted = lines
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSortedSet()
            val joined = sorted.joinToString("\n")
            return fromBytes(joined.toByteArray(Charsets.UTF_8))
        }
    }
}
