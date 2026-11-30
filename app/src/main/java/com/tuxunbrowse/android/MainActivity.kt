package com.tuxunbrowse.android

import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import com.tuxunbrowse.android.data.Store
import com.tuxunbrowse.android.data.ThemeMode
import com.tuxunbrowse.android.ui.BrowserApp
import com.tuxunbrowse.android.ui.DarkBg
import com.tuxunbrowse.android.ui.PaperBg
import com.tuxunbrowse.android.ui.TuxunBrowseTheme

class MainActivity : ComponentActivity() {

    companion object {
        /**
         * Memory-pressure bridge (v0.78.0): BrowserApp registers
         * its pressure-sleep handler here while it is composed and
         * clears it again on dispose, so the reference never
         * outlives the UI. onTrimMemory itself stays a thin shell —
         * all policy (which levels trigger, how far to squeeze)
         * lives in the pure functions next to the engine-sleep pass.
         */
        @Volatile
        var trimMemoryListener: ((Int) -> Unit)? = null
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        trimMemoryListener?.invoke(level)
    }

    /** A web link handed to us by another app (we are a browser). */
    private var externalUrl by mutableStateOf<String?>(null)

    /**
     * Text another app shared to us (ACTION_SEND, v0.73.0). Kept
     * apart from [externalUrl] on purpose: a VIEW intent is a link
     * to open at once, while shared text is a question — BrowserApp
     * shows a dialog and lets the user choose open / save / cancel,
     * and the text may not even contain a URL.
     */
    private var sharedText by mutableStateOf<String?>(null)

    /**
     * The one theme-mode state the whole activity reads: MainActivity
     * picks the colour scheme from it and BrowserApp's settings page
     * writes it (through the callback below), so changing the setting
     * re-themes every screen at once — no screen can lag behind.
     */
    private var themeMode by mutableStateOf(ThemeMode.SYSTEM)

    /**
     * The darkness the window background was last painted with
     * (see the SideEffect in onCreate): null until first paint,
     * so the background is only re-set when the resolved theme
     * actually flips, not on every recomposition.
     */
    private var appliedWindowDark: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        themeMode = Store(this).themeMode
        // Only full http:// or https:// links are taken in (v0.31.0);
        // the manifest's VIEW filter already limits us to those two
        // schemes, and BrowserApp.openUrl re-checks at its own gate.
        externalUrl = intent?.dataString?.takeIf {
            val scheme = it.take(8).lowercase()
            scheme.startsWith("http://") || scheme.startsWith("https://")
        }
        sharedText = extractSharedText(intent)
        setContent {
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // enableEdgeToEdge() picks the system-bar icon shade from
            // the *system* theme, but the app theme can be forced the
            // other way in settings — dark icons would vanish on the
            // dark UI (and vice versa). Keep the bar icons matched to
            // the theme actually on screen.
            //
            // The window background has the same split: the platform
            // theme (values / values-night) resolves it from the
            // system night mode only, so with a forced theme it
            // stayed on the system side behind the UI — most
            // visible before the first Compose frame paints, the
            // exact flash the night resource exists to prevent for
            // the follow-system case. Paint it from the resolved
            // theme too, from the scheme's own background values.
            // (The system-drawn starting window still follows the
            // platform theme; no app code runs early enough to
            // reach it.)
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
                if (appliedWindowDark != darkTheme) {
                    appliedWindowDark = darkTheme
                    window.setBackgroundDrawable(
                        ColorDrawable((if (darkTheme) DarkBg else PaperBg).toArgb())
                    )
                }
            }
            TuxunBrowseTheme(darkTheme = darkTheme) {
                BrowserApp(
                    initialUrl = externalUrl,
                    onInitialUrlConsumed = { externalUrl = null },
                    sharedText = sharedText,
                    onSharedTextConsumed = { sharedText = null },
                    onThemeModeChanged = { themeMode = it }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        externalUrl = intent.dataString?.takeIf {
            val scheme = it.take(8).lowercase()
            scheme.startsWith("http://") || scheme.startsWith("https://")
        }
        extractSharedText(intent)?.let { sharedText = it }
    }

    /**
     * The text of an ACTION_SEND share (text/plain only, matching
     * the manifest filter), or null for any other intent. Blank
     * shares count as no share at all. The text is capped at
     * intake (v0.199.0): EXTRA_TEXT is unbounded, and the share
     * dialog downstream renders what it is handed — see
     * capSharedText for the bound and its rationale.
     */
    private fun extractSharedText(intent: Intent?): String? {
        if (intent?.action != Intent.ACTION_SEND) return null
        if (intent.type != "text/plain") return null
        return intent.getStringExtra(Intent.EXTRA_TEXT)
            ?.takeIf { it.isNotBlank() }
            ?.let { com.tuxunbrowse.android.data.capSharedText(it) }
    }
}
