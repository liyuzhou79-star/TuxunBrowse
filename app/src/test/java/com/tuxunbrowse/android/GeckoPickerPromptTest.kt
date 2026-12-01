package com.tuxunbrowse.android

import com.tuxunbrowse.android.engine.GeckoDateTimeParts
import com.tuxunbrowse.android.engine.GeckoPickerKind
import com.tuxunbrowse.android.engine.formatGeckoDateTime
import com.tuxunbrowse.android.engine.normalizeGeckoColor
import com.tuxunbrowse.android.engine.parseGeckoDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import java.io.File
import java.time.LocalDate

/**
 * Gecko value-picker wiring (v0.290.0).
 *
 * The user ordered the three dead Gecko form controls wired
 * (the checkpoint's recorded item ⑰) plus the Gecko force-zoom
 * switch (default OFF, also the user's call). The engine side
 * of both is pinned here against the pinned GeckoView 132 AAR
 * itself — callback signatures and type constants read by
 * reflection / direct constant access, exactly the facts the
 * wiring was written against — and the value codecs (date /
 * time / week / color strings) are pinned as pure functions,
 * because a malformed confirm value is silently dropped by
 * the page's input and would look like "the picker does
 * nothing". The UI side is pinned at the source level, like
 * the rest of the prompt family.
 */
class GeckoPickerPromptTest {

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

    private fun tabControllerSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/engine/TabController.kt"
    )

    private fun browserAppSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/ui/BrowserApp.kt"
    )

    private fun storeSource(): String = sourceOf(
        "src/main/java/com/tuxunbrowse/android/data/Store.kt"
    )

    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var from = 0
        while (true) {
            val at = haystack.indexOf(needle, from)
            if (at < 0) return count
            count++
            from = at + needle.length
        }
    }

    @Test
    fun promptDelegateCarriesTheThreePickerCallbacks() {
        val methods = GeckoSession.PromptDelegate::class.java
            .declaredMethods.associateBy { it.name }
        for ((name, promptType) in listOf(
            "onChoicePrompt" to "ChoicePrompt",
            "onDateTimePrompt" to "DateTimePrompt",
            "onColorPrompt" to "ColorPrompt"
        )) {
            val method = methods[name]
            assertNotNull("missing PromptDelegate.$name", method)
            assertEquals(
                "GeckoResult",
                method!!.returnType.simpleName
            )
            assertEquals(
                listOf("GeckoSession", promptType),
                method.parameterTypes.map { it.simpleName }
            )
        }
    }

    @Test
    fun choiceAndDateTimeTypeConstantsMatchTheWiring() {
        // The tab layer maps these ints onto GeckoPickerKind;
        // a renumbered constant would silently misroute every
        // picker, so the values themselves are pinned (read by
        // reflection, the same facts javap showed).
        fun intConst(cls: Class<*>, name: String): Int =
            cls.getField(name).getInt(null)
        val choiceType =
            GeckoSession.PromptDelegate.ChoicePrompt.Type::class.java
        assertEquals(1, intConst(choiceType, "MENU"))
        assertEquals(2, intConst(choiceType, "SINGLE"))
        assertEquals(3, intConst(choiceType, "MULTIPLE"))
        val dateTimeType =
            GeckoSession.PromptDelegate.DateTimePrompt.Type::class.java
        assertEquals(1, intConst(dateTimeType, "DATE"))
        assertEquals(2, intConst(dateTimeType, "MONTH"))
        assertEquals(3, intConst(dateTimeType, "WEEK"))
        assertEquals(4, intConst(dateTimeType, "TIME"))
        assertEquals(5, intConst(dateTimeType, "DATETIME_LOCAL"))
    }

    @Test
    fun forceUserScalableSetterExistsOnRuntimeSettings() {
        // Runtime-level by design (there is no session-level
        // setter); the app calls exactly this method.
        val setter = GeckoRuntimeSettings::class.java.getMethod(
            "setForceUserScalableEnabled",
            java.lang.Boolean.TYPE
        )
        assertEquals("GeckoRuntimeSettings", setter.returnType.simpleName)
    }

    @Test
    fun dateTimeValuesRoundTripForEveryKind() {
        val date = GeckoDateTimeParts(2026, 3, 5, 9, 7, 0)
        assertEquals(
            "2026-03-05",
            formatGeckoDateTime(GeckoPickerKind.DATE, date)
        )
        // A date value carries no clock: the parse side leaves
        // the clock fields at "now", so only the date fields
        // round-trip.
        val dateBack = parseGeckoDateTime(
            GeckoPickerKind.DATE,
            formatGeckoDateTime(GeckoPickerKind.DATE, date)
        )
        assertEquals(2026, dateBack.year)
        assertEquals(3, dateBack.month)
        assertEquals(5, dateBack.day)
        assertEquals(
            "2026-03",
            formatGeckoDateTime(GeckoPickerKind.MONTH, date)
        )
        val monthBack = parseGeckoDateTime(
            GeckoPickerKind.MONTH,
            formatGeckoDateTime(GeckoPickerKind.MONTH, date)
        )
        assertEquals(2026, monthBack.year)
        assertEquals(3, monthBack.month)
        assertEquals(
            "09:07",
            formatGeckoDateTime(GeckoPickerKind.TIME, date)
        )
        // A time value carries no date: the parse side fills
        // the date fields with "today", so only the clock
        // fields round-trip.
        val timeBack = parseGeckoDateTime(
            GeckoPickerKind.TIME,
            formatGeckoDateTime(GeckoPickerKind.TIME, date)
        )
        assertEquals(9, timeBack.hour)
        assertEquals(7, timeBack.minute)
        assertEquals(0, timeBack.second)
        assertEquals(
            "2026-03-05T09:07",
            formatGeckoDateTime(GeckoPickerKind.DATETIME, date)
        )
        assertEquals(
            date,
            parseGeckoDateTime(
                GeckoPickerKind.DATETIME,
                formatGeckoDateTime(GeckoPickerKind.DATETIME, date)
            )
        )
        // Seconds survive when the input carries them.
        val withSeconds = date.copy(second = 30)
        assertEquals(
            "09:07:30",
            formatGeckoDateTime(GeckoPickerKind.TIME, withSeconds)
        )
        val secondsBack =
            parseGeckoDateTime(GeckoPickerKind.TIME, "09:07:30")
        assertEquals(9, secondsBack.hour)
        assertEquals(7, secondsBack.minute)
        assertEquals(30, secondsBack.second)
    }

    @Test
    fun weekValuesUseTheIsoWeekOfTheMonday() {
        // 2026-01-05 is the Monday of ISO week 2026-W02.
        val monday = GeckoDateTimeParts(2026, 1, 5, 0, 0, 0)
        assertEquals(
            "2026-W02",
            formatGeckoDateTime(GeckoPickerKind.WEEK, monday)
        )
        // Only the date fields are pinned: a week value has no
        // clock fields, so the parse side leaves them at "now".
        val weekBack =
            parseGeckoDateTime(GeckoPickerKind.WEEK, "2026-W02")
        assertEquals(2026, weekBack.year)
        assertEquals(1, weekBack.month)
        assertEquals(5, weekBack.day)
        // A mid-week day formats to its own week's Monday value
        // and parses back to that Monday.
        val wednesday = GeckoDateTimeParts(2026, 1, 7, 0, 0, 0)
        assertEquals(
            "2026-W02",
            formatGeckoDateTime(GeckoPickerKind.WEEK, wednesday)
        )
    }

    @Test
    fun unparseableDateTimeFallsBackToNow() {
        val today = LocalDate.now()
        for (bad in listOf("", "garbage", "2026-13-40", "25:61")) {
            val parts = parseGeckoDateTime(GeckoPickerKind.DATE, bad)
            assertEquals(today.year, parts.year)
            assertEquals(today.monthValue, parts.month)
            assertEquals(today.dayOfMonth, parts.day)
        }
    }

    @Test
    fun colorValuesNormalizeOrReject() {
        assertEquals("#a1b2c3", normalizeGeckoColor("#A1B2C3"))
        assertEquals("#aabbcc", normalizeGeckoColor("#abc"))
        assertEquals("#000000", normalizeGeckoColor("#000000"))
        assertNull(normalizeGeckoColor("red"))
        assertNull(normalizeGeckoColor("#12345"))
        assertNull(normalizeGeckoColor("#gggggg"))
        assertNull(normalizeGeckoColor(""))
        // The hash-less six-digit form is accepted by design.
        assertEquals("#123456", normalizeGeckoColor("123456"))
    }

    @Test
    fun pickerWiringPresentInSources() {
        val tc = tabControllerSource()
        val app = browserAppSource()
        // Tab layer: the three overrides, the picker handler
        // parameter, and the flatten/kind mapping entry points.
        assertEquals(1, occurrences(tc, "override fun onChoicePrompt"))
        assertEquals(
            1, occurrences(tc, "override fun onDateTimePrompt")
        )
        assertEquals(1, occurrences(tc, "override fun onColorPrompt"))
        assertTrue(tc.contains("onGeckoPickerPrompt"))
        assertTrue(tc.contains("flattenGeckoChoices"))
        // Runtime layer: the force-zoom replay reads the pref
        // and calls the engine setter, and runtime creation
        // applies it next to the privacy settings.
        assertTrue(tc.contains("applyForceUserScalable"))
        assertTrue(tc.contains("setForceUserScalableEnabled"))
        assertTrue(tc.contains("getBoolean(\"gecko_force_zoom\", false)"))
        // UI layer: the picker is settled with the cancel answer
        // on tab removal and on dispose, exactly like the JS
        // prompt — and the tab-creation call passes the handler.
        assertEquals(
            2,
            occurrences(app, "pickerPromptRequest?.respond?.invoke(null)")
        )
        assertTrue(app.contains("onGeckoPickerPrompt = "))
        assertTrue(app.contains("GeckoPickerKind.CHOICE_MULTIPLE"))
        assertTrue(app.contains("GeckoPickerKind.DATETIME"))
        assertTrue(app.contains("GeckoPickerKind.COLOR"))
    }

    @Test
    fun forceZoomSwitchDefaultsOffAndIsWiredInSettings() {
        val store = storeSource()
        val app = browserAppSource()
        // Default OFF is the user's explicit call for this
        // feature; the persisted key starts false.
        assertTrue(
            store.contains("safeBoolean(KEY_GECKO_FORCE_ZOOM, false)")
        )
        assertTrue(
            store.contains(
                "KEY_GECKO_FORCE_ZOOM = \"gecko_force_zoom\""
            )
        )
        // The settings row exists, is named for TalkBack, and a
        // toggle replays onto the live runtime; the backup
        // restore path replays it too (two call sites in the UI
        // layer: settings switch + applyBackup).
        assertTrue(app.contains("Text(\"强制缩放\")"))
        assertTrue(app.contains("contentDescription = \"强制缩放\""))
        assertEquals(
            2,
            occurrences(app, "GeckoHolder.applyForceUserScalable(")
        )
    }
}
