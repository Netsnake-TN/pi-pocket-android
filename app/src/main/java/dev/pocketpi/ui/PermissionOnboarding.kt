package dev.pocketpi.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import dev.pocketpi.ui.Motion
import dev.pocketpi.ui.actionHaptics
import dev.pocketpi.ui.tap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect

private data class PermissionPage(
    val key: String,
    val title: String,
    val detail: String,
    val consequence: String,
    val icon: ImageVector,
    val button: String,
    val granted: () -> Boolean,
    val request: () -> Unit,
)

/** First-run setup: welcome, privacy, then one permission at a time. Every grant is user-tapped. */
@Composable
fun PermissionOnboarding(activity: Activity, onDone: () -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    val haptics = actionHaptics()
    fun act(block: () -> Unit) { haptics.tap(); block() }

    val dialogBackground = dev.pocketpi.ui.D.bg
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var pendingKey by remember { mutableStateOf<String?>(null) }
    val states = remember { mutableStateMapOf<String, String>() }
    val autoAdvanced = remember { mutableSetOf<String>() }
    LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { tick++ }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        pendingKey?.let { states[it] = if (ok) "Granted" else "Denied" }
        tick++
    }

    fun granted(permission: String) = android.content.pm.PackageManager.PERMISSION_GRANTED ==
        activity.checkSelfPermission(permission)
    fun openAllFiles() = runCatching {
        activity.startActivity(
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${activity.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        runCatching {
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    fun settings(action: String, data: Uri? = null) = runCatching {
        activity.startActivity(Intent(action).let { i ->
            data?.let(i::setData)
            i.putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    val permissionPages = listOf(
        PermissionPage(
            "notifications", "Notifications",
            "Agent replies, approvals and the live status card appear in the shade.",
            "Without this, alerts still arrive in the app but not as Android notifications.",
            Icons.Filled.Notifications, "Enable",
            { Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS) },
            {
                if (Build.VERSION.SDK_INT >= 33) { pendingKey = "notifications"; ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
                else settings(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            },
        ),
        PermissionPage(
            "microphone", "Microphone",
            "Voice input in the web app can hear you when you start dictation.",
            "Without this, dictation is unavailable until you allow it in Settings.",
            Icons.Filled.Mic, "Allow",
            { granted(Manifest.permission.RECORD_AUDIO) },
            { pendingKey = "microphone"; ask.launch(Manifest.permission.RECORD_AUDIO) },
        ),
        PermissionPage(
            "camera", "Camera",
            "The web app can use the camera when a page asks for video input.",
            "Without this, camera capture is unavailable until you allow it in Settings.",
            Icons.Filled.CameraAlt, "Allow",
            { granted(Manifest.permission.CAMERA) },
            { pendingKey = "camera"; ask.launch(Manifest.permission.CAMERA) },
        ),
        PermissionPage(
            "files", "All files access",
            "The Linux guest can reach shared storage, so downloads and project files stay usable.",
            "Without this, the guest can still run, but shared files are out of reach.",
            Icons.Filled.Folder, "Open settings",
            { runCatching { Environment.isExternalStorageManager() }.getOrDefault(false) },
            { openAllFiles() },
        ),
        PermissionPage(
            "battery", "Battery optimization",
            "The server stays alive while the screen is off or the app is in the background.",
            "Without this, Android may pause the server between visits.",
            Icons.Filled.BatteryFull, "Exempt",
            {
                (activity.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager)
                    .isIgnoringBatteryOptimizations(activity.packageName)
            },
            {
                settings(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${activity.packageName}"),
                )
            },
        ),
    )

    @Suppress("UNUSED_VARIABLE") val refreshed = tick
    LaunchedEffect(page, tick) {
        if (page !in 2..6) return@LaunchedEffect
        val p = permissionPages[page - 2]
        val ok = p.granted() || states[p.key] == "Granted"
        if (ok && p.key !in autoAdvanced) {
            autoAdvanced += p.key
            states[p.key] = "Granted"
            delay(450)
            page++
        }
    }
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        val dialogWindow = findDialogWindow(LocalView.current)
        LaunchedEffect(Unit, dialogBackground) {
            dialogWindow?.let { w ->
                val color = dialogBackground.toArgb()
                w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                w.setDimAmount(0f)
                w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(color))
                w.decorView.setBackgroundColor(color)
                w.statusBarColor = color
                w.navigationBarColor = color
                w.isNavigationBarContrastEnforced = false
            }
        }
        Column(
            Modifier.fillMaxSize().background(dialogBackground).statusBarsPadding().navigationBarsPadding().padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (page > 0) {
                LinearProgressIndicator(
                    progress = { page / 7f },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = D.clay,
                    trackColor = D.inset,
                )
            }
            Spacer(Modifier.height(if (page > 0) 24.dp else 12.dp))
            AnimatedContent(page, transitionSpec = { Motion.popEnter togetherWith Motion.popExit }) { current ->
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when {
                        current == 0 -> {
                            StartupBadge(color = D.clay, ink = D.onClay)
                            Text("Pi Pocket, in your pocket", style = titleStyle(), textAlign = TextAlign.Start)
                            Text(
                                "A real Pi coding workspace on your phone. Review diffs, answer approvals and steer long-running sessions while you are away from your desk.",
                                style = bodyStyle(),
                            )
                        }
                        current == 1 -> {
                            Text("Your data stays yours", style = titleStyle())
                            Text(
                                "Sessions and logs are stored on this device. Optional debug logs redact tokens, private addresses and emails before sharing. Backups contain credentials and session data — keep them private.",
                                style = bodyStyle(),
                            )
                        }
                        current in 2..6 -> {
                            val p = permissionPages[current - 2]
                            val isGranted = p.granted()
                            val status = if (isGranted) "Granted" else states[p.key] ?: "Not yet granted"
                            Text("Step ${current - 1} of 5", style = labelStyle())
                            Box(
                                Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(D.tonal),
                                contentAlignment = Alignment.Center,
                            ) { Icon(p.icon, contentDescription = null, modifier = Modifier.size(28.dp), tint = D.clay) }
                            Text(p.title, style = titleStyle())
                            Text(p.detail, style = bodyStyle())
                            StatusChip(status, isGranted || status == "Granted")
                            Text(p.consequence, style = smallStyle())
                        }
                        else -> {
                            Text("You're set up", style = titleStyle())
                            Text(
                                "You can change any of these later from the drawer. Pi Pocket works with any combination.",
                                style = bodyStyle(),
                            )
                            permissionPages.forEach { p ->
                                val ok = p.granted()
                                val status = if (ok) "Granted" else states[p.key]?.takeIf { it == "Skipped" } ?: "Not granted"
                                SummaryRow(p.title, status)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (page > 0) {
                    TextButton(onClick = { act { page-- } }) { Text("Back", color = D.muted) }
                }
                when (page) {
                    0, 1 -> Button(
                        onClick = { act { page++ } },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = D.clay, contentColor = D.onClay),
                    ) { Text("Continue") }
                    in 2..6 -> {
                        val p = permissionPages[page - 2]
                        val ready = p.granted() || states[p.key] == "Skipped"
                        Button(
                            onClick = {
                                act {
                                    if (ready) {
                                        if (states[p.key] == null) states[p.key] = "Granted"
                                        page++
                                    } else {
                                        p.request()
                                        states[p.key] = "Pending"
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = D.clay, contentColor = D.onClay),
                        ) { Text(if (ready) "Continue" else p.button, maxLines = 1, softWrap = false) }
                        TextButton(onClick = { act { states[p.key] = "Skipped"; page++ } }) {
                            Text("Skip", color = D.muted)
                        }
                    }
                    else -> Button(
                        onClick = { act(onDone) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = D.clay, contentColor = D.onClay),
                    ) { Text("Finish") }
                }
            }
        }
    }
}

private fun findDialogWindow(view: android.view.View): android.view.Window? {
    var parent: android.view.ViewParent? = view.parent
    while (parent != null) {
        if (parent is DialogWindowProvider) return parent.window
        parent = parent.parent
    }
    return null
}

@Composable private fun titleStyle() = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, color = D.text)
@Composable private fun bodyStyle() = TextStyle(fontSize = 16.sp, color = D.muted, lineHeight = 24.sp)
@Composable private fun smallStyle() = TextStyle(fontSize = 13.sp, color = D.muted, lineHeight = 18.sp)
@Composable private fun labelStyle() = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = D.clay)

@Composable
private fun StatusChip(text: String, ok: Boolean) {
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (ok) D.selected else D.inset)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (ok) Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(14.dp), tint = D.ok)
        Text(text, style = TextStyle(fontSize = 13.sp, color = if (ok) D.ok else D.muted))
    }
}

@Composable
private fun SummaryRow(title: String, status: String) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).background(D.surface).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = TextStyle(fontSize = 14.sp, color = D.text, fontWeight = FontWeight.Medium))
        Text(status, style = TextStyle(fontSize = 13.sp, color = if (status == "Granted") D.ok else D.muted))
    }
}
