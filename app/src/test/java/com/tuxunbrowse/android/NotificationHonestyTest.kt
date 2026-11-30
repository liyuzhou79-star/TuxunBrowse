package com.tuxunbrowse.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Notification-honesty pins from the v0.249.0 system-integration
 * audit.
 *
 * The finding: GeckoView delivers web notifications ONLY through
 * a WebNotificationDelegate the app registers on the runtime
 * (verified against the pinned 132 AAR — GeckoRuntime carries
 * setWebNotificationDelegate and nothing else displays them).
 * This build never registered one, yet the Gecko desktop-
 * notification flow asked the per-site question, collected the
 * system's POST_NOTIFICATIONS permission on Android 13+, and
 * answered the engine ALLOW — a granted promise with no display
 * behind it, plus a system permission taken for a capability
 * that does not exist here.
 *
 * The fix follows the build's own precedent for unshipped
 * capabilities (XR, screen capture): deny without a prompt.
 * These pins keep the honest shape:
 *
 * 1. The desktop-notification branch answers deny directly and
 *    never reaches the per-site prompt or the system request.
 * 2. No code anywhere requests POST_NOTIFICATIONS, and the
 *    manifest no longer declares it.
 * 3. The app still builds no notifications of its own (the only
 *    notifications a user can see are the system DownloadManager's,
 *    posted by the system for system downloads).
 * 4. The README website-permissions line no longer lists
 *    notifications among the ask-first permissions and says
 *    plainly that web notifications are refused.
 */
class NotificationHonestyTest {

    private fun locate(rel: String): File {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) {
            val direct = File(dir, rel)
            if (direct.isFile) return direct
            val inApp = File(dir, "app/$rel")
            if (inApp.isFile) return inApp
            dir = dir.parentFile
        }
        error("$rel not found from ${System.getProperty("user.dir")}")
    }

    private fun mainSource(rel: String): String =
        locate("src/main/$rel").readText()

    private fun browserAppText(): String = mainSource(
        "java/com/tuxunbrowse/android/ui/BrowserApp.kt"
    )

    @Test
    fun geckoDesktopNotificationIsDeniedWithoutPromptOrSystemRequest() {
        val app = browserAppText()
        val branch = app
            .substringAfter("PERMISSION_DESKTOP_NOTIFICATION ->")
            .substringBefore("PERMISSION_STORAGE_ACCESS")
        assertTrue(
            "the branch must answer deny",
            branch.contains("respond(deny)")
        )
        assertFalse(
            "the branch must not raise the per-site prompt",
            branch.contains("requestSitePermission")
        )
        assertFalse(
            "the branch must not request the system permission",
            branch.contains("requestSysPermissions")
        )
        assertFalse(
            "the branch must not answer allow on any path",
            branch.contains("respond(allow)")
        )
    }

    @Test
    fun noPostNotificationsRequestOrDeclarationRemains() {
        val app = browserAppText()
        assertFalse(
            "no code may reference the POST_NOTIFICATIONS permission",
            app.contains("POST_NOTIFICATIONS")
        )
        val manifest = mainSource("AndroidManifest.xml")
        assertFalse(
            "the manifest must not declare POST_NOTIFICATIONS",
            manifest.contains(
                "uses-permission android:name=" +
                    "\"android.permission.POST_NOTIFICATIONS\""
            )
        )
        // The display path itself stays uncalled: if a delegate
        // is ever registered for real, this audit must be redone
        // and the grant flow restored with it. (Call shape, with
        // the parenthesis: the fixing comment in the branch names
        // the method while explaining why it is never called.)
        assertFalse(app.contains("setWebNotificationDelegate("))
    }

    @Test
    fun appBuildsNoNotificationsOfItsOwn() {
        val app = browserAppText()
        assertFalse(app.contains("NotificationCompat"))
        assertFalse(app.contains("createNotificationChannel"))
        assertEquals(
            "no source file may build notifications",
            0,
            listOf("engine/TabController.kt").count {
                mainSource("java/com/tuxunbrowse/android/$it")
                    .contains("NotificationCompat")
            }
        )
    }

    @Test
    fun readmeNoLongerPromisesNotificationPermissionFlow() {
        var dir: File? = File(System.getProperty("user.dir"))
        var readme: File? = null
        while (dir != null && readme == null) {
            val candidate = File(dir, "README.md")
            if (candidate.isFile) readme = candidate
            dir = dir.parentFile
        }
        val text = (readme ?: error("README.md not found")).readText()
        val line = text.lines().firstOrNull {
            it.contains("网站权限：")
        } ?: error("README website-permissions line not found")
        assertFalse(
            "notifications must not be listed as an ask-first " +
                "permission (they are refused, never granted)",
            line.contains("位置或通知时")
        )
        assertTrue(
            "the refusal must be stated where the flow is described",
            line.contains("网页通知暂不支持")
        )
    }
}
