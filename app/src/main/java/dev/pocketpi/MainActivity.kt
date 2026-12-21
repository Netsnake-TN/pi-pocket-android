package dev.pocketpi

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pocketpi.ui.Motion
import dev.pocketpi.ui.applySystemBarAppearance
import dev.pocketpi.ui.PocketTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    companion object {
        private var live: java.lang.ref.WeakReference<MainActivity>? = null
        fun closeLive() {
            live?.get()?.finishAndRemoveTask()
            live = null
        }
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        // The persisted theme decides the startup look, so read it BEFORE the splash is installed:
        // a light webapp theme must not cold-start on the dark brown splash, and the system bars
        // must take the theme's icon polarity, not the system night mode's (a light page on this
        // dark-mode phone otherwise got light-on-light bars).
        val savedTheme = dev.pocketpi.ui.PageThemeStore.load(this)
        dev.pocketpi.ui.D.apply(savedTheme)
        val themeIsLight = savedTheme.background != null && !savedTheme.isDark
        if (themeIsLight) setTheme(R.style.Theme_PiPocket_Starting_Light)
        val splash = installSplashScreen()
        splash.setOnExitAnimationListener { provider -> provider.remove() }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { !themeIsLight },
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { !themeIsLight },
        )
        super.onCreate(savedInstanceState)
        applySystemBarAppearance(savedTheme.background, savedTheme.nav, savedTheme.isDark)
        live = java.lang.ref.WeakReference(this)
        Guest.attachLog(this)
        // Match the very first window frame to the palette the card will paint, so the system splash
        // does not flash a different colour before the first composition. Always set it: a saved
        // theme OR the fallback brown, so splash, window and Compose field are one colour even on
        // the very first launch with no stored theme.
        window.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(dev.pocketpi.ui.D.bg.toArgb())
        )
        // Icon polarity over the field: dark icons on a light theme, light icons on a dark one.
        // Edge-to-edge alone only makes the field reach the bars; without this the polarity still
        // came from the system night mode.
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = themeIsLight
            isAppearanceLightNavigationBars = themeIsLight
        }
        // enableEdgeToEdge forced the nav bar transparent above; on this device the launch window
        // does not reach behind the nav bar, so the transparent strip showed the wallpaper. Paint
        // the bar itself with the exact field colour (and kill the contrast scrim) — deterministic
        // whether or not the window extends behind it.
        val wa = window.attributes
        Guest.line(
            "launch window: flags=0x${Integer.toHexString(wa.flags)} dimAmount=${wa.dimAmount} " +
                "bg=${window.decorView.background?.javaClass?.simpleName} " +
                "night=${resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK}"
        )
        // A crash is the one log line that never gets written by the app itself: record it ourselves.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                Guest.line("CRASH on ${t.name}: ${e.javaClass.name}: ${e.message}")
                e.stackTrace.take(12).forEach { Guest.line("    at $it") }
            }
            previous?.uncaughtException(t, e)
        }
        setContent {
            PocketTheme {
                LaunchScreen(
                    activity = this@MainActivity,
                    onOpenWeb = { url -> openWeb(url) },
                )
            }
        }
    }

    fun openWeb(url: String) {
        startActivity(WebActivity.intent(this, url))
        // A short cross-fade sells the handoff: the themed startup field and the page share their
        // colours via PageThemeStore, so the motion reads as one continuous surface, not a flash.
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        // The web window is the app now. Leaving this behind would put an extra activity in the
        // back stack, so Back from the web UI would land on a stale startup screen.
        finish()
    }

    private fun darkUi(): Boolean =
        (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
}

/** Human words for the phases; the enum names are for the log, never for a screen. */
private fun phaseLabel(p: Guest.Phase): String = when (p) {
    Guest.Phase.Idle -> "Starting"
    Guest.Phase.Rootfs -> "Preparing the Linux userland"
    Guest.Phase.Node -> "Installing Node.js"
    Guest.Phase.Pocket -> "Installing Pi Pocket"
    Guest.Phase.Starting -> "Starting Pi Pocket"
    Guest.Phase.Ready -> "Ready"
    Guest.Phase.Failed -> "Something failed"
}

/**
 * The floating start card. It shows only while there is something to wait for; the instant the
 * server answers it asks for the web window and this activity goes away.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LaunchScreen(activity: MainActivity, onOpenWeb: (String) -> Unit) {
    val state by Guest.state.collectAsStateWithLifecycle()
    val boot by Guest.boot.collectAsStateWithLifecycle()
    val operation by Guest.operation.collectAsStateWithLifecycle()
    val bootProgress by animateFloatAsState(
        targetValue = operation?.fraction ?: boot.fraction,
        animationSpec = Motion.expressive(),
        label = "bootProgress",
    )
    val scope = rememberCoroutineScope()
    val ready = state.phase == Guest.Phase.Ready && state.url != null

    // Ask about a restore before provisioning: a backup means this is probably a reinstall, and
    // spending the 200 MB download first would throw the backup away.
    var askRestore by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    var updateOffer by remember { mutableStateOf<String?>(null) }
    var restoreError by remember { mutableStateOf<String?>(null) }
    var elapsed by remember { mutableStateOf(0L) }
    var lastProgressAt by remember { mutableStateOf(0L) }
    var seenFraction by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1000)
            elapsed++
            val f = Guest.operation.value?.fraction ?: Guest.boot.value.fraction
            // Fraction reset -> new operation started: treat as a fresh start.
            if (f < seenFraction - 0.05f) {
                seenFraction = 0f
                lastProgressAt = elapsed
            }
            // Fraction advanced -> visible progress is happening: never "slow" in that window.
            if (f > seenFraction + 0.001f) {
                seenFraction = f
                lastProgressAt = elapsed
            }
        }
    }
    val prefs = activity.getSharedPreferences("pi-pocket", android.content.Context.MODE_PRIVATE)
    var showOnboarding by remember { mutableStateOf(!prefs.getBoolean("onboarding_done", false)) }
    var installedVer by remember { mutableStateOf(Guest.installedPocketVersion()) }

    LaunchedEffect(showOnboarding) {
        // Nothing touches the guest, network or foreground service until the person has seen and
        // dismissed onboarding. The dialog is a gate, not a cosmetic overlay.
        if (showOnboarding || started) return@LaunchedEffect
        GuestService.start(activity)
        // Re-entering the card with the runtime already up (WebActivity handed back) must not touch
        // the boot: a second provision would stop the working server and start it again for nothing.
        if (Guest.state.value.phase == Guest.Phase.Ready) {
            started = true
            return@LaunchedEffect
        }
        val backupKey = Guest.backupKey(activity)
        val restoredKey = prefs.getString("last_restored_backup", null)
        if (backupKey != null && backupKey != restoredKey && !Guest.isProvisioned()) {
            askRestore = true
        } else {
            started = true
            // App-wide scope, deliberately: this takes tens of seconds and must survive an activity
            // recreation (Android killing a backgrounded app). On the composition scope a restart
            // cancelled the boot halfway and left the card reporting a phantom failure.
            Guest.provisionInBackground(activity)
        }
    }

    LaunchedEffect(ready, state.url) {
        if (ready) state.url?.let(onOpenWeb)
    }

    // Check npm off the boot path: provisioning and the page load own the first seconds. A skip is
    // remembered per version, while the available version is stored for the drawer's persistent chip.
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        installedVer = Guest.installedPocketVersion()
        Guest.latestPocketVersion { latest ->
            val installed = Guest.installedPocketVersion()
            if (latest != null && Guest.isNewer(latest, installed)) {
                UpdatePrefs.setAvailable(activity, latest)
                if (UpdatePrefs.skipped(activity) != latest) updateOffer = latest
            } else {
                UpdatePrefs.setAvailable(activity, null)
            }
        }
    }

    remember { dev.pocketpi.ui.D.apply(dev.pocketpi.ui.PageThemeStore.load(activity)) }
    val backdrop = dev.pocketpi.ui.D.bg
    val card = dev.pocketpi.ui.D.surface
    val ink = dev.pocketpi.ui.D.text
    val sub = dev.pocketpi.ui.D.muted
    val accent = dev.pocketpi.ui.D.clay
    val track = dev.pocketpi.ui.D.insetDeep

    if (!showOnboarding) {
        dev.pocketpi.ui.UnifiedProgress(
            stage = if (state.phase == Guest.Phase.Failed) {
                state.detail.ifBlank { "starting the runtime" }
            } else {
                operation?.label ?: boot.label
            },
            fraction = bootProgress,
            step = operation?.step?.takeIf { it > 0 } ?: (boot.index + 1),
            total = operation?.total?.takeIf { it > 0 } ?: boot.total,
            elapsedMs = elapsed * 1000,
            slow = elapsed >= 45 && elapsed - lastProgressAt >= 45,
            version = if (installedVer == "?") "Preparing runtime" else "v$installedVer",
            failure = if (state.phase == Guest.Phase.Failed) {
                state.detail.ifBlank { "The last step failed. View the log for details." }
            } else null,
            onRetry = { started = true; Guest.provisionInBackground(activity) },
            onLogs = { dev.pocketpi.ui.shareLogFile(activity) },
        )
    }
    if (showOnboarding) {
        dev.pocketpi.ui.PermissionOnboarding(activity) {
            activity.getSharedPreferences("pi-pocket", android.content.Context.MODE_PRIVATE)
                .edit().putBoolean("onboarding_done", true).apply()
            showOnboarding = false
        }
    }
    if (askRestore) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {
                askRestore = false
                started = true
                Guest.provisionInBackground(activity)
            },
            containerColor = dev.pocketpi.ui.D.surface,
            titleContentColor = dev.pocketpi.ui.D.text,
            textContentColor = dev.pocketpi.ui.D.muted,
            title = { Text("Back up found") },
            text = {
                Text(
                    "A backup from a previous install is in Download (${
                        Guest.backupInfo(activity) ?: "a backup"
                    }). Restoring it is quicker than setting up again, and keeps your sessions.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askRestore = false
                    started = true
                    Guest.restoreInBackground(activity) { result ->
                        if (result.startsWith("restored")) {
                            prefs.edit().putString("last_restored_backup", Guest.backupKey(activity)).apply()
                            dev.pocketpi.WebActivity.reloadAuthenticated()
                        } else restoreError = result
                    }
                }) { Text("Restore it", color = dev.pocketpi.ui.D.clay) }
            },
            dismissButton = {
                TextButton(onClick = {
                    askRestore = false
                    started = true
                    Guest.provisionInBackground(activity)
                }) { Text("Set up fresh", color = dev.pocketpi.ui.D.muted) }
            },
        )
    }
    if (updateOffer != null) {
        val target = updateOffer!!
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { UpdatePrefs.setSkipped(activity, target); updateOffer = null },
            containerColor = dev.pocketpi.ui.D.surface,
            titleContentColor = dev.pocketpi.ui.D.text,
            textContentColor = dev.pocketpi.ui.D.muted,
            title = { Text("Update Pi Pocket to $target?") },
            text = { Text("A newer server is available (installed ${Guest.installedPocketVersion()}). Updating restarts the server; your sessions and data are kept.") },
            confirmButton = {
                TextButton(onClick = {
                    updateOffer = null
                    val started = Guest.updatePocketInBackground(activity, target) { detail ->
                        UpdatePrefs.setAvailable(activity, null)
                        installedVer = Guest.installedPocketVersion()
                        val message = if (installedVer == target) "Updated to $target successfully" else "Update failed: $detail"
                        android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_LONG).show()
                    }
                    if (!started) {
                        android.widget.Toast.makeText(activity, "Update could not start", android.widget.Toast.LENGTH_LONG).show()
                    }
                }) { Text("Update", color = dev.pocketpi.ui.D.clay) }
            },
            dismissButton = {
                TextButton(onClick = {
                    UpdatePrefs.setSkipped(activity, target)
                    updateOffer = null
                }) { Text("Skip", color = dev.pocketpi.ui.D.muted) }
            },
        )
    }
    if (restoreError != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {},
            containerColor = dev.pocketpi.ui.D.surface,
            titleContentColor = dev.pocketpi.ui.D.text,
            textContentColor = dev.pocketpi.ui.D.muted,
            title = { Text("Restore failed") },
            text = { Text(restoreError ?: "Unknown error") },
            confirmButton = {
                TextButton(onClick = {
                    restoreError = null
                    started = true
                    Guest.restoreInBackground(activity) { result ->
                        if (result.startsWith("restored")) {
                            prefs.edit().putString("last_restored_backup", Guest.backupKey(activity)).apply()
                            dev.pocketpi.WebActivity.reloadAuthenticated()
                        } else restoreError = result
                    }
                }) { Text("Retry", color = dev.pocketpi.ui.D.clay) }
            },
            dismissButton = {
                TextButton(onClick = {
                    restoreError = null
                    started = true
                    Guest.provisionInBackground(activity)
                }) { Text("Set up fresh", color = dev.pocketpi.ui.D.muted) }
            },
        )
    }
}

/** A failure needs words and a way out; a spinner over a stack trace is not one. */
@Composable
private fun FailedBody(
    state: Guest.State,
    activity: MainActivity,
    scope: kotlinx.coroutines.CoroutineScope,
    onRetry: () -> Unit,
) {
    Text(
        "Pi Pocket could not start",
        style = MaterialTheme.typography.titleMedium,
        color = dev.pocketpi.ui.D.danger,
    )
    Spacer(Modifier.height(6.dp))
    Text(
        state.detail.ifBlank { "The last step failed. The log has the exact command and its output." },
        style = MaterialTheme.typography.bodySmall,
        color = dev.pocketpi.ui.D.muted,
        maxLines = 4,
    )
    Spacer(Modifier.height(16.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            onRetry()
            Guest.provisionInBackground(activity)
        }) { Text("Retry") }
        TextButton(onClick = { Guest.restartInBackground(activity) { } }) { Text("Restart server") }
    }
}

// The loading mark is the stock M3 Expressive LoadingIndicator from Material3 1.5.0.

