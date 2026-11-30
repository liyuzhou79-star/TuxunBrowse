package com.tuxunbrowse.android

import com.tuxunbrowse.android.data.historyBucketLabel
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * History bucket labels (v0.272.0 time-presentation audit).
 * The grouping rule used to be three equality checks inline in
 * the history screen, which sent every date AFTER today to
 * "更早": visits are stamped with the wall clock, so a clock
 * set ahead while browsing and later corrected leaves future
 * dates on the newest entries, and the old rule labelled those
 * newest rows as the oldest ones. The rule is now the pure
 * [historyBucketLabel]; future dates count as "今天".
 */
class HistoryBucketLabelTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 1)

    @Test
    fun todayYesterdayAndOlder() {
        assertEquals("今天", historyBucketLabel(today, today))
        assertEquals("昨天", historyBucketLabel(today.minusDays(1), today))
        assertEquals("更早", historyBucketLabel(today.minusDays(2), today))
        assertEquals("更早", historyBucketLabel(today.minusDays(400), today))
    }

    @Test
    fun futureDatesAreTodayNotOlder() {
        assertEquals("今天", historyBucketLabel(today.plusDays(1), today))
        assertEquals("今天", historyBucketLabel(today.plusDays(30), today))
        assertEquals("今天", historyBucketLabel(today.plusYears(3), today))
    }

    @Test
    fun monthAndYearBoundaries() {
        // Leap-year February: Mar 1's yesterday is Feb 29.
        val mar1 = LocalDate.of(2024, 3, 1)
        assertEquals("昨天", historyBucketLabel(LocalDate.of(2024, 2, 29), mar1))
        assertEquals("更早", historyBucketLabel(LocalDate.of(2024, 2, 28), mar1))
        // New year: Jan 1's yesterday is last year's Dec 31.
        val jan1 = LocalDate.of(2025, 1, 1)
        assertEquals("昨天", historyBucketLabel(LocalDate.of(2024, 12, 31), jan1))
        assertEquals("今天", historyBucketLabel(LocalDate.of(2025, 1, 2), jan1))
    }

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

    @Test
    fun historyScreenDelegatesToThePureRule() {
        val app = sourceOf(
            "src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
        )
        assertTrue(app.contains("return historyBucketLabel(date, today)"))
        // The old equality-only shape must not come back.
        assertFalse(app.contains("date == today -> \"今天\""))
        assertFalse(app.contains("date == yesterday -> \"昨天\""))
    }
}
