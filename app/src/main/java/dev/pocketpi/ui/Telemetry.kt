package dev.pocketpi.ui

import androidx.compose.animation.core.animateFloatAsState

import android.app.Activity
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.net.TrafficStats
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pocketpi.Guest
import dev.pocketpi.WebActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin


/** Palette roles for the drawer, derived from the page theme. */
internal object D {
    private var p by mutableStateOf(fallback(isDark = true))

    val bg: Color get() = p.bg
    val scrim: Color get() = p.scrim
    val surface: Color get() = p.surface
    val surfaceBorder: Color get() = p.surfaceBorder
    val inset: Color get() = p.inset
    val threadContainer: Color get() = p.threadContainer
    val insetDeep: Color get() = p.insetDeep
    val insetDeepBorder: Color get() = p.insetDeepBorder
    val selected: Color get() = p.selected
    val tonal: Color get() = p.tonal
    val onTonal: Color get() = p.onTonal
    val text: Color get() = p.text
    val muted: Color get() = p.muted
    val clay: Color get() = p.clay
    val onClay: Color get() = p.onClay
    val heroBg: Color get() = p.heroBg
    val heroText: Color get() = p.heroText
    val heroContainer: Color get() = p.heroContainer
    val link: Color get() = p.link
    val purple: Color get() = p.purple
    val amber: Color get() = p.amber
    val ok: Color get() = p.ok
    val danger: Color get() = p.danger
    val dangerBg: Color get() = p.dangerBg
    val switchOff: Color get() = p.switchOff
    val dark: Boolean get() = p.dark

    private var lastTheme: PageTheme? = null

    /** Swap the palette to match the page; returns true only when the tokens actually changed. */
    fun apply(theme: PageTheme): Boolean {
        if (theme == lastTheme) return false
        lastTheme = theme
        p = fromTheme(theme)
        // The palette is applied, so this line records what the drawer actually painted and when.
        // It separates "bridge never fired" from "composed before the palette landed".
        runCatching {
            dev.pocketpi.Guest.line(
                "palette: applied bg=#%06X dark=%s".format(
                    (theme.background ?: 0) and 0xFFFFFF,
                    theme.isDark.toString(),
                )
            )
        }
        return true
    }

    fun fallback(isDark: Boolean): Palette = if (isDark) Palette(
        bg = Color(0xFF1F1B1A),
        scrim = Color(0xB30C0A0A),
        surface = Color(0xFF2A2625),
        surfaceBorder = Color(0xFF3A3532),
        inset = Color(0xFF171313),
        threadContainer = Color(0xFF312D2C),
        insetDeep = Color(0xFF130F0F),
        insetDeepBorder = Color(0xFF34302D),
        selected = Color(0xFF3B3633),
        tonal = Color(0xFF38322F),
        onTonal = Color(0xFFD6CCC6),
        text = Color(0xFFF1ECE8),
        muted = Color(0xFFA39B95),
        clay = Color(0xFFEE9A80),
        onClay = Color(0xFF3A1C12),
        heroBg = Color(0xFF3D2820),
        heroText = Color(0xFFF6E4DC),
        heroContainer = Color(0xFF5A382C),
        link = Color(0xFF6AA2DC),
        purple = Color(0xFFC39BD0),
        amber = Color(0xFFE8C07A),
        ok = Color(0xFF86D6A0),
        danger = Color(0xFFF08A93),
        dangerBg = Color(0xFF3D2024),
        switchOff = Color(0xFF7D7570),
        dark = true,
    ) else Palette(
        bg = Color(0xFFF7F3F0),
        scrim = Color(0x8C0C0A0A),
        surface = Color(0xFFFFFFFF),
        surfaceBorder = Color(0xFFE6DFD9),
        inset = Color(0xFFEFE8E3),
        threadContainer = Color(0xFFF6F0EB),
        insetDeep = Color(0xFFE9E1DB),
        insetDeepBorder = Color(0xFFD8CFC8),
        selected = Color(0xFFE2D9D2),
        tonal = Color(0xFFEFE6E0),
        onTonal = Color(0xFF54483F),
        text = Color(0xFF1E1915),
        muted = Color(0xFF6E655D),
        clay = Color(0xFFB4552F),
        onClay = Color(0xFFFFFFFF),
        heroBg = Color(0xFFF3DFD4),
        heroText = Color(0xFF2A1B12),
        heroContainer = Color(0xFFE7C6B3),
        link = Color(0xFF2C63A8),
        purple = Color(0xFF7E4E8C),
        amber = Color(0xFF8A6413),
        ok = Color(0xFF2E7D4F),
        danger = Color(0xFFB3323F),
        dangerBg = Color(0xFFF7DEE0),
        switchOff = Color(0xFF9A9089),
        dark = false,
    )

    /** Map the page's tokens onto the drawer's roles, deriving the rest by mixing. */
    private fun fromTheme(t: PageTheme): Palette {
        if (t.background == null) return fallback(t.isDark)

        val bg = Color(t.background)
        // The painted text colour is the opposite end of the palette: comparing it with the
        // background classifies mid-tone light themes correctly, where an absolute cutoff
        // (0.5) called them dark. Fall back to the luminance floor without text.
        val dark = t.text?.let { Color(it).luminance() > bg.luminance() }
            ?: (bg.luminance() < 0.18f)
        val on = Color(t.text ?: if (dark) 0xFFF1ECE8.toInt() else 0xFF1E1915.toInt())
        // Muted falls back to an OPAQUE mix, not a translucent copy: these labels sit on the drawer
        // background, in tiles and in cards, and a 62%-alpha text renders differently on each.
        val muted = t.muted?.let { Color(it) } ?: lerp(on, bg, 0.34f)
        val accent = t.accent?.let { Color(it) } ?: Color(0xFFEE9A80)
        // The accent ink must actually contrast with the accent: clay #EE9A80 has luminance ~0.43,
        // where white is only ~2.2:1 but the dark brown reaches ~7:1.
        val accentInk = if (accent.luminance() > 0.35f) Color(0xFF3A1C12) else Color.White

        // Surfaces the page does not name are mixed from its own two ends: how far bg sits from the
        // text colour is the theme's actual contrast budget.
        fun toward(f: Float) = lerp(bg, on, f)
        // A surface the page names is used as-is; one it does not is mixed toward the text colour,
        // so "further from the background" always means "more contrast" in that theme's direction.
        val surface = t.card?.let { Color(it) }
            ?: if (dark) toward(0.06f) else toward(0.006f)
        val line = t.line?.let { Color(it) }
            ?: if (dark) toward(0.13f) else toward(0.10f)
        // An inset is a RECESS, so it always moves away from the surface toward the background's
        // opposite: black over a dark surface, a light grey over a white one. Mixing a light theme
        // toward white instead made every tile invisible against the card it sat in.
        val recess = if (dark) Color(0xFF000000) else on

        return Palette(
            bg = bg,
            // A scrim has to darken the page in both modes; a light theme needs less of it.
            scrim = if (dark) Color(0xB3000000) else Color(0x73000000),
            surface = surface,
            surfaceBorder = line,
            inset = lerp(surface, recess, if (dark) 0.45f else 0.055f),
            // Thread rows sit one step ABOVE the dialog surface, between it and a role row: the theme
            // equivalent of surfaceContainerLow. Mixing toward recess instead made them read as black.
            // Measured from the reference: thread ~= 39% of the surface->role-row step.
            threadContainer = lerp(surface, on, (if (dark) 0.07f else 0.05f) * 0.39f),
            insetDeep = lerp(surface, recess, if (dark) 0.62f else 0.09f),
            insetDeepBorder = lerp(surface, on, if (dark) 0.16f else 0.12f),
            selected = lerp(surface, on, if (dark) 0.12f else 0.09f),
            tonal = lerp(surface, on, if (dark) 0.07f else 0.05f),
            onTonal = muted,
            text = on,
            muted = muted,
            clay = accent,
            onClay = accentInk,
            heroBg = lerp(bg, accent, if (dark) 0.20f else 0.14f),
            heroText = on,
            heroContainer = lerp(bg, accent, if (dark) 0.34f else 0.26f),
            link = lerp(accent, if (dark) Color(0xFF8FB8EC) else Color(0xFF2C63A8), 0.55f),
            purple = if (dark) Color(0xFFC39BD0) else Color(0xFF7E4E8C),
            amber = if (dark) Color(0xFFE8C07A) else Color(0xFFB58422),
            ok = if (dark) Color(0xFF86D6A0) else Color(0xFF2E7D4F),
            danger = if (dark) Color(0xFFF08A93) else Color(0xFFB3323F),
            dangerBg = lerp(bg, if (dark) Color(0xFFF08A93) else Color(0xFFB3323F), if (dark) 0.16f else 0.12f),
            switchOff = lerp(surface, on, if (dark) 0.42f else 0.55f),
            dark = dark,
        )
    }
}

/** One complete set of drawer colours. */
internal data class Palette(
    val bg: Color,
    val scrim: Color,
    val surface: Color,
    val surfaceBorder: Color,
    val inset: Color,
    val threadContainer: Color,
    val insetDeep: Color,
    val insetDeepBorder: Color,
    val selected: Color,
    val tonal: Color,
    val onTonal: Color,
    val text: Color,
    val muted: Color,
    val clay: Color,
    val onClay: Color,
    val heroBg: Color,
    val heroText: Color,
    val heroContainer: Color,
    val link: Color,
    val purple: Color,
    val amber: Color,
    val ok: Color,
    val danger: Color,
    val dangerBg: Color,
    val switchOff: Color,
    val dark: Boolean,
)

/** One 1-second sample of what the runtime costs the phone. */
data class Sample(
    val cpuPct: Float?,              // app + descendant processes
    val ramUsedGb: Float,              // device-wide used RAM, for the sparkline
    val appPssMb: Float,               // the whole app tree, for the Memory tile
    val netDownKBs: Float,
    val netUpKBs: Float,
    val tempC: Float?,
    val procs: List<ProcSample>,     // the process tree, for the count and Inspect
    val corePct: List<Float> = emptyList(), // per-core usage, for the CPU core strip
)

data class ProcSample(
    val pid: Int,
    val name: String,
    val cpuPct: Float,
    val memMb: Int? = null,
    val cmdline: String = "",
    val threads: List<ThreadRow> = emptyList(),
    val idleThreads: Int = 0,
)

/** Cumulative CPU ticks per pid, kept between samples so the next one can take a delta. */
private var lastTicks: Map<Int, Long> = emptyMap()
private var lastThreadTicks: Map<String, Long> = emptyMap()
private var lastNet: Pair<Long, Long>? = null
private var lastSampleAt: Long = 0L

/**
 * Serializes [sampleOnce]. The deltas above are shared state: the drawer samples every 2 s and
 * GuestService every 5 s, and without this lock each call consumes the other's tick window, so
 * per-process/per-core CPU% drifts and the drawer and the notification disagree.
 */
private val sampleLock = Mutex()

/** Age of the newest sample: lets a second caller skip a redundant /proc walk. */
fun sampleAgeMs(): Long =
    if (lastSampleAt == 0L) Long.MAX_VALUE else SystemClock.elapsedRealtime() - lastSampleAt

/** Latest 1 Hz sample, shared with the ongoing notification (same source as the drawer). */
@Volatile var latestSample: Sample? = null

/**
 * Walks /proc once: the app's descendants (the runtime tree), with per-process CPU deltas.
 *
 * Serialized on [sampleLock] because the delta state is shared: two callers at different cadences
 * (the drawer at 2 s, GuestService at 5 s) would otherwise steal each other's tick window.
 */
internal suspend fun sampleOnce(myPid: Int, ctx: Context): Sample =
    sampleLock.withLock { sampleLocked(myPid, ctx) }

private fun sampleLocked(myPid: Int, ctx: Context): Sample {
    val now = SystemClock.elapsedRealtime()
    val dtMs = if (lastSampleAt == 0L) 0L else (now - lastSampleAt).coerceAtLeast(1L)
    lastSampleAt = now

    // One /proc pass: pid -> (name, ppid, utime+stime). `comm` may contain spaces and parentheses,
    // so split after the LAST ')' and index from field 3 (state); utime is field 14 (index 11).
    data class P(val name: String, val ppid: Int, val ticks: Long, val cmdline: String)
    val all = HashMap<Int, P>()
    val dir = File("/proc")
    val candidates = dir.listFiles { f -> f.name.toIntOrNull() != null } ?: emptyArray()
    for (f in candidates) {
        runCatching {
            val text = File(f, "stat").readText()
            val close = text.lastIndexOf(')')
            if (close <= 0) return@runCatching
            val pid = f.name.toInt()
            val rest = text.substring(close + 2).split(" ")
            if (rest.size < 13) return@runCatching
            val ppid = rest[1].toIntOrNull() ?: return@runCatching
            val ticks = (rest[11].toLongOrNull() ?: 0L) + (rest[12].toLongOrNull() ?: 0L)
            var name = text.substring(text.indexOf('(') + 1, close)
            if (name.length > 24) name = name.take(24)
            val cmdline = runCatching {
                java.io.File(f, "cmdline").readText().replace('\u0000', ' ').trim()
            }.getOrDefault("")
            all[pid] = P(name, ppid, ticks, cmdline)
        }
    }

    // Descendants of the app process: the runtime and everything it spawns (node, esbuild, shells).
    val childrenOf = HashMap<Int, MutableList<Int>>()
    for ((pid, p) in all) childrenOf.getOrPut(p.ppid) { mutableListOf() }.add(pid)
    val tree = ArrayDeque<Int>()
    tree.add(myPid)
    val mine = HashSet<Int>()
    var ticks = 0L
    while (tree.isNotEmpty()) {
        val pid = tree.removeFirst()
        if (!mine.add(pid)) continue
        val p = all[pid] ?: continue
        ticks += p.ticks
        childrenOf[pid]?.forEach { tree.add(it) }
    }
    // Some guest processes are reparented to init rather than staying under this activity, so they
    // are not in the descendant tree. Include the runtime that matters — the Node server — without
    // double-counting. WebView renderers stay out: they are separate-UID external processes, not
    // app processes, and carry no role in the process dialog.
    val roleExtras = all.filter { (pid, p) ->
        pid != myPid && p.cmdline.contains("/home/node/bin/node", ignoreCase = true)
    }.keys
    roleExtras.forEach { pid -> if (mine.add(pid)) ticks += all[pid]?.ticks ?: 0L }

    var cpuPct: Float? = null
    val dtTicks = dtMs / 10L // USER_HZ is 100 on Linux: 10 ms per tick
    val perProc = ArrayList<ProcSample>()
    if (dtTicks > 0) {
        var delta = 0L
        for (pid in mine) {
            val cur = all[pid]?.ticks ?: 0L
            val prev = lastTicks[pid]
            val d = if (prev != null && cur > prev) cur - prev else 0L
            delta += d
            // Every live descendant belongs in Inspect. Reporting only processes whose ticks moved
            // in this one-second window made an idle guest look like a single process.
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            perProc.add(
                ProcSample(
                    pid,
                    all[pid]!!.name,
                    (100f * d / (dtTicks * cores)).coerceIn(0f, 100f),
                    cmdline = all[pid]!!.cmdline,
                )
            )
        }
        // Cores matter: a busy runtime on 8 cores is 800% of one core, not 100.
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        cpuPct = (100f * delta / (dtTicks * cores)).coerceIn(0f, 100f)
    }
    lastTicks = mine.mapNotNull { pid -> all[pid]?.let { pid to it.ticks } }.toMap()
    perProc.sortByDescending { it.cpuPct }

    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    val mi = android.app.ActivityManager.MemoryInfo()
    am.getMemoryInfo(mi)
    val ramUsedGb = ((mi.totalMem - mi.availMem) / (1024f * 1024f * 1024f))

    // Proportional set size of the app's own process tree. /proc/<pid>/status still works inside
    // the guest for its children; android's getProcessMemoryInfo reports the Java process, and
    // VmRSS of each descendant adds the native Node/server processes the app actually pays for.
    val pss = runCatching { am.getProcessMemoryInfo(intArrayOf(android.os.Process.myPid())) }
        .getOrNull()?.firstOrNull()?.totalPss
    var appPssKb = (pss ?: 0).toLong()
    val memByPid = HashMap<Int, Int>()
    memByPid[android.os.Process.myPid()] = ((pss ?: 0) / 1024L).toInt()
    for (pid in mine) {
        if (pid == android.os.Process.myPid()) continue
        val rss = runCatching {
            java.io.File("/proc/" + pid + "/status").readLines().firstOrNull { it.startsWith("VmRSS:") }
                ?.split("\\s+".toRegex())?.getOrNull(1)?.toLongOrNull()
        }.getOrNull() ?: 0L
        appPssKb += rss
        memByPid[pid] = (rss / 1024L).toInt()
    }

    val uid = android.os.Process.myUid()
    val rx = TrafficStats.getUidRxBytes(uid)
    val tx = TrafficStats.getUidTxBytes(uid)
    var netDown = 0f
    var netUp = 0f
    lastNet?.let { (prx, ptx) ->
        val s = dtMs / 1000f
        if (s > 0f) {
            netDown = (max(0L, rx - prx) / 1024f) / s
            netUp = (max(0L, tx - ptx) / 1024f) / s
        }
    }
    lastNet = rx to tx

    // Temperature from the sticky battery broadcast: works without a receiver and without
    // BatteryManager's property constants (one of which the toolchain would not resolve).
    val tempRaw = runCatching {
        ctx.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
    }.getOrNull() ?: Int.MIN_VALUE
    val tempC = if (tempRaw != Int.MIN_VALUE) tempRaw / 10f else null

    // Per-core usage of Pi Pocket's own thread tree. /proc/<pid>/task/<tid>/stat is readable for
    // descendant threads even where /proc/stat is hidden, and field 39 names the core the thread
    // ran on. Each thread's utime+stime delta is credited to that core.
    val threadNow = HashMap<String, Long>()
    val coreTicks = HashMap<Int, Long>()
    val threadRowsByPid = HashMap<Int, MutableList<ThreadRow>>()
    val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    if (dtTicks > 0L) {
        for (pid in mine) {
            val tasks = runCatching { java.io.File("/proc/$pid/task").listFiles() }.getOrNull() ?: continue
            for (task in tasks) {
                val tid = task.name.toIntOrNull() ?: continue
                val text = runCatching { java.io.File(task, "stat").readText() }.getOrNull() ?: continue
                val close = text.lastIndexOf(')')
                if (close <= 0) continue
                val fields = text.substring(close + 2).split(' ')
                val cpuId = fields.getOrNull(36)?.toIntOrNull()
                val nowTicks = (fields.getOrNull(11)?.toLongOrNull() ?: 0L) +
                    (fields.getOrNull(12)?.toLongOrNull() ?: 0L)
                val key = "$pid/$tid"
                val delta = nowTicks - (lastThreadTicks[key] ?: nowTicks)
                if (delta > 0L) {
                    if (cpuId != null) coreTicks[cpuId] = (coreTicks[cpuId] ?: 0L) + delta
                    val name = runCatching { java.io.File(task, "comm").readText().trim() }
                        .getOrDefault("thread-$tid")
                    val cpu = (100f * delta.toFloat() / (dtTicks.toFloat() * cores)).coerceIn(0f, 100f)
                    threadRowsByPid.getOrPut(pid) { mutableListOf() }.add(ThreadRow(name, tid, cpu))
                }
                threadNow[key] = nowTicks
            }
        }
    }
    lastThreadTicks = threadNow
    val corePct = (0 until cores).map { id ->
        (100f * (coreTicks[id] ?: 0L).toFloat() / dtTicks.toFloat()).coerceIn(0f, 100f)
    }
    val enriched = perProc.map { ps ->
        val rows = threadRowsByPid[ps.pid] ?: emptyList()
        val top = rows.sortedByDescending { it.cpu }.take(5)
        ps.copy(
            memMb = memByPid[ps.pid],
            threads = top,
            idleThreads = (rows.size - top.size).coerceAtLeast(0),
        )
    }

    val result = Sample(cpuPct, ramUsedGb, appPssKb / 1024f, netDown, netUp, tempC, enriched, corePct)
    latestSample = result
    return result
}

internal fun uptimeText(startedAtMs: Long): String {
    if (startedAtMs == 0L) return "—"
    val s = ((SystemClock.elapsedRealtime() - startedAtMs) / 1000L).coerceAtLeast(0L)
    return String.format("%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
}

internal fun cookie9Path(radius: Float, center: Offset): Path {
    val path = Path()
    val lobes = 9
    val amp = 0.075f
    val steps = 180
    for (i in 0..steps) {
        val t = i * (2.0 * Math.PI / steps)
        val r = radius * (1f - amp + amp * cos(lobes * t).toFloat())
        val x = center.x + r * cos(t).toFloat()
        val y = center.y + r * sin(t).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

/**
 * The status icon: a clay cookie with the state glyph inside. Healthy draws a check, Degraded an
 * exclamation, Problem a cross; while a restart runs, a rotating arc stands in for the check.
 */
@Composable
internal fun CookieStatus(healthy: Boolean, degraded: Boolean, working: Boolean, sizeDp: Int) {
    val spin = rememberInfiniteTransition(label = "cookie")
    val angle by spin.animateFloat(
        0f, 360f,
        infiniteRepeatable(tween(1100, easing = LinearEasing)),
        label = "angle",
    )
    Canvas(Modifier.size(sizeDp.dp).semantics {
        contentDescription = when {
            working -> "working"
            healthy -> "healthy"
            degraded -> "needs attention"
            else -> "stopped"
        }
    }) {
        val r = min(size.width, size.height) / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        val path = cookie9Path(r * 0.98f, c)
        clipPath(path) {
            drawRect(color = D.clay, topLeft = Offset.Zero, size = size)
        }
        val stroke = Stroke(width = r * 0.13f, cap = StrokeCap.Round)
        when {
            working -> {
                drawArc(
                    color = D.onClay,
                    startAngle = angle,
                    sweepAngle = 120f,
                    useCenter = false,
                    topLeft = Offset(c.x - r * 0.45f, c.y - r * 0.45f),
                    size = Size(r * 0.9f, r * 0.9f),
                    style = stroke,
                )
            }
            healthy -> {
                val k = r * 0.42f
                drawLine(D.onClay, Offset(c.x - k * 0.7f, c.y + k * 0.05f), Offset(c.x - k * 0.15f, c.y + k * 0.6f), stroke.width, StrokeCap.Round)
                drawLine(D.onClay, Offset(c.x - k * 0.15f, c.y + k * 0.6f), Offset(c.x + k * 0.75f, c.y - k * 0.5f), stroke.width, StrokeCap.Round)
            }
            degraded -> {
                val k = r * 0.4f
                drawLine(D.onClay, Offset(c.x, c.y - k), Offset(c.x, c.y + k * 0.35f), stroke.width, StrokeCap.Round)
                drawCircle(D.onClay, radius = stroke.width * 0.7f, center = Offset(c.x, c.y + k * 0.75f))
            }
            else -> {
                val k = r * 0.4f
                drawLine(D.onClay, Offset(c.x - k, c.y - k), Offset(c.x + k, c.y + k), stroke.width, StrokeCap.Round)
                drawLine(D.onClay, Offset(c.x + k, c.y - k), Offset(c.x - k, c.y + k), stroke.width, StrokeCap.Round)
            }
        }
    }
}

/**
 * A short moving average: the sampler is 1 Hz and a single spike should not make the trend look
 * like a saw blade. The headline value stays exact; only the drawn line is smoothed.
 */
private fun smoothSeries(src: List<Float>): List<Float> {
    if (src.size < 3) return src
    return src.indices.map { i ->
        when (i) {
            0 -> (src[0] * 2f + src[1]) / 3f
            src.lastIndex -> (src.last() * 2f + src[src.lastIndex - 1]) / 3f
            else -> (src[i - 1] + src[i] + src[i + 1]) / 3f
        }
    }
}

/** Catmull-Rom points as cubic beziers: a continuous curve through every sample, no corners. */
private fun smoothPath(points: List<Offset>, closeToBaseline: Boolean, baseline: Float): Path {
    val path = Path()
    if (points.isEmpty()) return path
    fun cp(a: Offset, b: Offset, c: Offset, t: Float) = Offset(
        b.x + (c.x - a.x) / 6f * t,
        (b.y + (c.y - a.y) / 6f * t).coerceIn(0f, baseline),
    )
    path.moveTo(points[0].x, points[0].y)
    for (i in 0 until points.size - 1) {
        val p0 = points.getOrElse(i - 1) { points[i] }
        val p1 = points[i]
        val p2 = points[i + 1]
        val p3 = points.getOrElse(i + 2) { p2 }
        val c1 = cp(p0, p1, p2, 0.85f)
        val c2 = cp(p1, p2, p3, 0.85f)
        path.cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
    }
    if (closeToBaseline) {
        path.lineTo(points.last().x, baseline)
        path.lineTo(points.first().x, baseline)
        path.close()
    }
    return path
}

/** Exponential moving average: keeps a noisy live series readable without overshooting. */
private fun emaSeries(src: List<Float>, alpha: Float = 0.45f): List<Float> {
    if (src.isEmpty()) return src
    val out = ArrayList<Float>(src.size)
    var prev = src.first()
    out.add(prev)
    for (i in 1 until src.size) {
        prev += alpha * (src[i] - prev)
        out.add(prev)
    }
    // The chart's last point must equal the value printed above it.
    out[out.lastIndex] = src.last()
    return out
}

/** Fritsch-Carlson monotone cubic spline: smooth, and never invents overshoot on flat data. */
private fun monotonePath(points: List<Offset>, closeToBaseline: Boolean = false, baseline: Float = 0f): Path {
    val path = Path()
    if (points.isEmpty()) return path
    if (points.size == 1) {
        path.moveTo(points[0].x, points[0].y)
        return path
    }
    val n = points.size
    val d = FloatArray(n - 1) { i ->
        val dx = (points[i + 1].x - points[i].x).takeIf { it != 0f } ?: 1f
        (points[i + 1].y - points[i].y) / dx
    }
    val m = FloatArray(n)
    m[0] = d[0]
    m[n - 1] = d[n - 2]
    for (i in 1 until n - 1) {
        m[i] = if (d[i - 1] * d[i] <= 0f) 0f else (d[i - 1] + d[i]) / 2f
    }
    for (i in 0 until n - 1) {
        if (d[i] == 0f) {
            m[i] = 0f; m[i + 1] = 0f
        } else {
            val a = m[i] / d[i]
            val b = m[i + 1] / d[i]
            val s = a * a + b * b
            if (s > 9f) {
                val t = 3f / kotlin.math.sqrt(s)
                m[i] = t * a * d[i]
                m[i + 1] = t * b * d[i]
            }
        }
    }
    path.moveTo(points[0].x, points[0].y)
    for (i in 0 until n - 1) {
        val p0 = points[i]; val p1 = points[i + 1]
        val dx = (p1.x - p0.x) / 3f
        path.cubicTo(p0.x + dx, p0.y + m[i] * dx, p1.x - dx, p1.y - m[i + 1] * dx, p1.x, p1.y)
    }
    if (closeToBaseline) {
        path.lineTo(points.last().x, baseline)
        path.lineTo(points.first().x, baseline)
        path.close()
    }
    return path
}

/** A telemetry tile: fixed header, value with unit, secondary line, then a smooth anchored chart. */
@Composable
internal fun SparklineTile(
    label: String,
    value: String,
    unit: String = "",
    secondary: String,
    series: List<Float>,
    line: Color,
    scaleFloor: Float,
    modifier: Modifier = Modifier,
    area: Boolean = true,
    secondSeries: List<Float>? = null,
    secondColor: Color? = null,
    compact: Boolean = false,
    legend: @Composable (() -> Unit)? = null,
    headerAccessory: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val values = if (series.size >= 2) emaSeries(series)
        else listOf(series.firstOrNull() ?: 0f, series.firstOrNull() ?: 0f)
    val second = secondSeries?.let {
        if (it.size >= 2) emaSeries(it) else listOf(it.firstOrNull() ?: 0f, it.firstOrNull() ?: 0f)
    }
    val description = "$label $value$unit, $secondary"
    val minHeight = if (compact) 128.dp else 168.dp
    val labelSize = if (compact) 11.sp else 12.sp
    val valueSize = if (compact) 20.sp else 26.sp
    val unitSize = if (compact) 11.sp else 13.sp
    val subSize = if (compact) 10.sp else 12.sp
    val chartHeight = if (compact) 44.dp else 68.dp
    val inset = if (compact) 10.dp else 12.dp
    Column(
        modifier
            .heightIn(min = minHeight)
            .clip(RoundedCornerShape(16.dp))
            .background(D.surface)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .semantics { contentDescription = description }
            .padding(inset),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = TextStyle(fontSize = labelSize, color = D.muted),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            headerAccessory?.invoke()
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = TextStyle(
                    fontSize = valueSize, color = D.text,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                maxLines = 1,
                softWrap = false,
            )
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(3.dp))
                Text(unit, style = TextStyle(fontSize = unitSize, color = D.muted), modifier = Modifier.padding(bottom = 3.dp), maxLines = 1, softWrap = false)
            }
        }
        if (legend != null) {
            Spacer(Modifier.height(2.dp))
            legend()
        } else {
            Text(secondary, style = TextStyle(fontSize = subSize, color = D.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(if (compact) 6.dp else 8.dp))
        Canvas(Modifier.fillMaxWidth().height(chartHeight).clipToBounds()) {
            val top = maxOf(
                scaleFloor,
                (values.maxOrNull() ?: 0f) * 1.25f,
                (second?.maxOrNull() ?: 0f) * 1.25f,
            ).coerceAtLeast(0.001f)
            // Inset the plot so the 4 dp end dot is never clipped by the tile edge.
            val pad = 5.dp.toPx()
            val chartW = (size.width - pad * 2f).coerceAtLeast(1f)
            val chartH = (size.height - pad * 2f).coerceAtLeast(1f)
            val baseline = pad + chartH
            fun chart(list: List<Float>): List<Offset> =
                list.indices.map { i ->
                    Offset(
                        pad + chartW * i / (list.size - 1f).coerceAtLeast(1f),
                        pad + chartH * (1f - (list[i] / top).coerceIn(0f, 1f)),
                    )
                }
            // Faint gridlines, then the secondary series, fill and primary line.
            drawLine(
                D.text.copy(alpha = 0.04f),
                Offset(pad, pad + chartH / 2f), Offset(size.width - pad, pad + chartH / 2f),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
            drawLine(
                D.text.copy(alpha = 0.07f),
                Offset(pad, baseline), Offset(size.width - pad, baseline),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())),
            )
            if (values.size >= 2) {
                val points = chart(values)
                if (area) {
                    drawPath(
                        monotonePath(points, closeToBaseline = true, baseline = baseline),
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(line.copy(alpha = 0.55f), line.copy(alpha = 0.08f)),
                            startY = pad, endY = baseline,
                        ),
                    )
                }
                second?.takeIf { it.size >= 2 }?.let { s2 ->
                    drawPath(
                        monotonePath(chart(s2)),
                        secondColor ?: D.purple,
                        style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                drawPath(
                    monotonePath(points),
                    line,
                    style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                val last = points.last()
                drawCircle(D.surface, radius = 6.dp.toPx(), center = last)
                drawCircle(line, radius = 4.dp.toPx(), center = last)
            }
        }
    }
}

/** The connected 1m / 5m / 30m button group in the telemetry section header. */
@Composable
internal fun WindowSelector(selected: Int, onChange: (Int) -> Unit) {
    val labels = listOf("1m", "5m", "30m")
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(D.tonal)
            .padding(2.dp)
    ) {
        labels.forEachIndexed { i, label ->
            val first = i == 0
            val last = i == labels.size - 1
            val shape = RoundedCornerShape(
                topStart = if (first) 10.dp else 3.dp, topEnd = if (last) 10.dp else 3.dp,
                bottomStart = if (first) 10.dp else 3.dp, bottomEnd = if (last) 10.dp else 3.dp,
            )
            val active = selected == i
            Box(
                Modifier
                    .clip(shape)
                    .height(if (active) 32.dp else 28.dp)
                    .background(if (active) D.heroContainer else Color.Transparent)
                    .clickable { onChange(i) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = TextStyle(
                        fontSize = 12.sp,
                        color = if (active) D.clay else D.muted,
                        fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.SemiBold
                        else androidx.compose.ui.text.font.FontWeight.Normal,
                    ),
                )
            }
        }
    }
}

/** Section label: 12sp medium, letter-spaced, muted per the v4 change note. */
@Composable
internal fun SectionLabel(text: String) {
    Text(
        text,
        style = TextStyle(
            fontSize = 13.sp,
            color = D.clay,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            letterSpacing = 0.3.sp,
        ),
    )
}

/** Radius for a row inside a segmented list: 22 dp on the group's outer corners, 4 dp inside. */
internal fun segShape(index: Int, count: Int): RoundedCornerShape {
    val big = 24.dp
    val small = 4.dp
    return when {
        count == 1 -> RoundedCornerShape(big)
        index == 0 -> RoundedCornerShape(topStart = big, topEnd = big, bottomStart = small, bottomEnd = small)
        index == count - 1 -> RoundedCornerShape(topStart = small, topEnd = small, bottomStart = big, bottomEnd = big)
        else -> RoundedCornerShape(small)
    }
}

@Composable
internal fun SegItem(index: Int, count: Int, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(segShape(index, count))
            .background(D.surface)
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

/** Material icon chevron for navigation rows. */
@Composable
internal fun Chevron(color: Color) {
    androidx.compose.material3.Icon(
        Icons.Filled.ChevronRight,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
        tint = color,
    )
}

@Composable
internal fun SwitchWithCheck(checked: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = actionHaptics()
    Switch(
        checked = checked,
        onCheckedChange = { v -> haptics.tap(); onChange(v) },
        colors = SwitchDefaults.colors(
            checkedTrackColor = D.clay,
            checkedThumbColor = D.onClay,
            uncheckedTrackColor = D.inset,
            uncheckedThumbColor = D.switchOff,
            uncheckedBorderColor = D.switchOff,
        ),
        thumbContent = if (checked) {
            {
                androidx.compose.material3.Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                    tint = D.clay,
                )
            }
        } else null,
        modifier = Modifier.semantics { contentDescription = if (checked) "on" else "off" },
    )
}

private const val PROCESS_CAP = 32 // Android's default phantom-process cap

private data class PermInfo(
    val label: String, val supporting: String, val granted: Boolean, val glyph: Int, val action: String,
)

private data class AttentionItem(
    val title: String, val subtitle: String, val action: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector, val onClick: () -> Unit,
)

/** Processes live in the telemetry grid as a small limit track; tapping opens the full list. */
@Composable
private fun ProcessesTile(count: Int, cap: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val frac = (count.toFloat() / cap).coerceIn(0f, 1f)
    val color = when {
        count >= 31 -> D.danger
        count >= 28 -> D.amber
        count >= 24 -> D.amber
        else -> D.ok
    }
    Column(
        modifier
            .heightIn(min = 168.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(D.surface)
            .clickable { onClick() }
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Processes", style = TextStyle(fontSize = 12.sp, color = D.muted), modifier = Modifier.weight(1f), maxLines = 1)
                Text("limit $cap", style = TextStyle(fontSize = 11.sp, color = D.muted), maxLines = 1)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "$count",
                    style = TextStyle(fontSize = 26.sp, color = color, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
                Spacer(Modifier.width(3.dp))
                Text("/ $cap", style = TextStyle(fontSize = 13.sp, color = D.muted), modifier = Modifier.padding(bottom = 3.dp), maxLines = 1)
            }
            Text("safe margin ${cap - count}", style = TextStyle(fontSize = 12.sp, color = D.muted), maxLines = 1)
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(D.insetDeep)
            ) {
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(color))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            Text("Inspect", style = TextStyle(fontSize = 12.sp, color = D.link))
            Chevron(D.muted)
        }
    }
}

/** Eight per-core bars grouped as the device's clusters (1 prime, 3 performance, 4 efficiency). */
@Composable
private fun CoreStrip(
    levels: List<Float>,
    modifier: Modifier = Modifier,
    container: Color = D.inset,
    onClick: (() -> Unit)? = null,
) {
    val groups = if (levels.size == 8) listOf(1, 3, 4) else listOf(levels.size)
    val labels = listOf("Prime", "Performance", "Efficiency")
    Column(
        modifier
            .heightIn(min = 92.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("CPU cores", style = TextStyle(fontSize = 12.sp, color = D.muted), modifier = Modifier.weight(1f))
            Text("${levels.size} cores", style = TextStyle(fontSize = 11.sp, color = D.muted, fontFeatureSettings = "tnum"))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            levels.forEachIndexed { i, level ->
                if (groups.size == 3 && (i == groups[0] || i == groups[0] + groups[1])) {
                    Spacer(Modifier.width(6.dp))
                }
                val frac = (level / 100f).coerceIn(0.14f, 1f)
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(D.tonal)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .fillMaxHeight(frac)
                            .clip(RoundedCornerShape(4.dp))
                            .background(D.purple),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        if (groups.size == 3) {
            Row(Modifier.fillMaxWidth()) {
                groups.forEachIndexed { i, size ->
                    Text(
                        labels[i],
                        style = TextStyle(fontSize = 11.sp, color = D.muted),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(size.toFloat()),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailChart(
    title: String,
    value: String,
    series: List<Float>,
    floor: Float,
    topLabel: String,
    midLabel: String,
    color: Color,
    secondSeries: List<Float>? = null,
) {
    val values = if (series.size >= 2) emaSeries(series)
        else listOf(series.firstOrNull() ?: 0f, series.firstOrNull() ?: 0f)
    val second = secondSeries?.let {
        if (it.size >= 2) emaSeries(it) else listOf(it.firstOrNull() ?: 0f, it.firstOrNull() ?: 0f)
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(D.surface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = TextStyle(fontSize = 15.sp, color = D.text), modifier = Modifier.weight(1f))
            Text(value, style = TextStyle(fontSize = 22.sp, color = color, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontFeatureSettings = "tnum"))
        }
        Row(Modifier.fillMaxWidth().height(120.dp)) {
            Column(
                Modifier.width(32.dp).fillMaxHeight().padding(end = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    topLabel, style = TextStyle(fontSize = 10.sp, color = D.muted),
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End, maxLines = 1,
                )
                Text(
                    midLabel, style = TextStyle(fontSize = 10.sp, color = D.muted),
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End, maxLines = 1,
                )
                Text(
                    "0", style = TextStyle(fontSize = 10.sp, color = D.muted),
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.End, maxLines = 1,
                )
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Canvas(Modifier.fillMaxSize().clipToBounds()) {
                    val top = maxOf(floor, (values.maxOrNull() ?: 0f) * 1.25f, (second?.maxOrNull() ?: 0f) * 1.25f).coerceAtLeast(0.001f)
                    val pad = 4.dp.toPx()
                    val w = (size.width - pad * 2f).coerceAtLeast(1f)
                    val h = (size.height - pad * 2f).coerceAtLeast(1f)
                    val base = pad + h
                    val dashed = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                    for (i in 0..2) {
                        val y = pad + h * i / 2f
                        drawLine(D.text.copy(alpha = 0.08f), Offset(pad, y), Offset(size.width - pad, y), 1.dp.toPx(), pathEffect = dashed)
                    }
                    for (i in 0..4) {
                        val x = pad + w * i / 4f
                        drawLine(D.text.copy(alpha = 0.05f), Offset(x, pad), Offset(x, base), 1.dp.toPx(), pathEffect = dashed)
                    }
                    fun points(list: List<Float>) = list.indices.map { i ->
                        Offset(pad + w * i / (list.size - 1f).coerceAtLeast(1f), pad + h * (1f - (list[i] / top).coerceIn(0f, 1f)))
                    }
                    val pts = points(values)
                    drawPath(
                        monotonePath(pts, closeToBaseline = true, baseline = base),
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            listOf(color.copy(alpha = 0.55f), color.copy(alpha = 0.08f)), startY = pad, endY = base,
                        ),
                    )
                    second?.let { drawPath(monotonePath(points(it)), D.purple, style = Stroke(1.5.dp.toPx())) }
                    drawPath(monotonePath(pts), color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    val last = pts.last()
                    drawCircle(D.surface, radius = 6.dp.toPx(), center = last)
                    drawCircle(color, radius = 4.dp.toPx(), center = last)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 32.dp, end = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("60 s", "45", "30", "15", "now").forEach {
                Text(it, style = TextStyle(fontSize = 10.sp, color = D.muted), maxLines = 1)
            }
        }
    }
}

/** A details sheet in the reference style: axes, grid, time labels and one card per metric. */
@Composable
private fun TelemetryDetails(
    cpu: List<Float>, cpuNow: Float?, coreLevels: List<Float>,
    memory: List<Float>, memTotalGb: Float, network: List<Float>, upload: List<Float>,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DetailChart(
            "CPU", cpuNow?.let { String.format("%.1f%%", it) } ?: "—",
            cpu, 50f, "50%", "25%", D.purple,
        )
        CoreStrip(coreLevels, Modifier.fillMaxWidth(), container = D.surface)
        DetailChart(
            "Memory", String.format("%.2f GB", memory.lastOrNull() ?: 0f),
            memory, 4f, "4 GB", "2 GB", D.clay,
        )
        DetailChart(
            "Network", String.format("%.0f KB/s", network.lastOrNull() ?: 0f),
            network, 64f, "64", "32", D.ok, upload,
        )
    }
}

/** Compact per-core load marks for the CPU tile header, on the tile's own surface. */
@Composable
private fun CoreMini(levels: List<Float>) {
    val bars = if (levels.isEmpty()) List(8) { 0f } else levels.takeLast(8)
    Canvas(
        Modifier
            .size(width = (bars.size * 4).dp, height = 16.dp)
            .semantics { contentDescription = "CPU cores" }
    ) {
        val barW = 2.6.dp.toPx()
        val gap = 2.dp.toPx()
        bars.forEachIndexed { i, raw ->
            val level = raw.coerceIn(0f, 1f)
            val h = (size.height * (0.2f + 0.8f * level)).coerceAtLeast(2.dp.toPx())
            drawRoundRect(
                color = lerp(D.muted, D.clay, 0.28f + 0.72f * level),
                topLeft = Offset(i * (barW + gap), size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f),
            )
        }
    }
}

/** Full-width process row: limit, margin, flat track and the Inspect action. */
@Composable
private fun ProcessesRow(count: Int, cap: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val frac = (count.toFloat() / cap).coerceIn(0f, 1f)
    val color = if (count >= 28) D.danger else if (count >= 24) D.amber else D.ok
    Row(
        modifier
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(D.surface)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("Processes", style = TextStyle(fontSize = 11.sp, color = D.muted), maxLines = 1)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "$count",
                    style = TextStyle(fontSize = 20.sp, color = color, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
                Spacer(Modifier.width(4.dp))
                Text("/ $cap", style = TextStyle(fontSize = 12.sp, color = D.muted), modifier = Modifier.padding(bottom = 2.dp), maxLines = 1)
            }
        }
        Box(
            Modifier.weight(0.7f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(D.insetDeep)
        ) {
            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(color))
        }
        Text("Inspect", style = TextStyle(fontSize = 11.sp, color = D.link), maxLines = 1, softWrap = false)
        Chevron(D.muted)
    }
}

/** Ask Android to exempt the app from battery optimisation; fall back to the settings list. */
private fun openBatteryRequest(context: android.content.Context) {
    val app = android.net.Uri.parse("package:${context.packageName}")
    val direct = android.content.Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, app)
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    dev.pocketpi.Guest.line("battery: requesting optimisation exemption")
    runCatching { context.startActivity(direct) }.onFailure { error ->
        dev.pocketpi.Guest.line("battery: direct request unavailable (${error.javaClass.simpleName}) — opening settings")
        runCatching {
            context.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

private fun sizeMb(text: String): Float {
    val m = Regex("""(?i)([0-9.]+)\s*([kmg]?)""").find(text) ?: return 0f
    val value = m.groupValues[1].toFloatOrNull() ?: return 0f
    return value * when (m.groupValues[2].lowercase()) {
        "g" -> 1024f
        "k" -> 1f / 1024f
        else -> 1f
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format("%.0f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}

private data class BackupDisplay(val size: String, val date: String, val atMillis: Long?)

/** Parses the stored backup summary into a locale-formatted date and size. */
private fun parseBackup(info: String?): BackupDisplay? {
    if (info.isNullOrBlank()) return null
    val parts = info.split(" · ", limit = 2)
    val size = parts[0].trim()
    val rawDate = parts.getOrNull(1)?.trim().orEmpty()
    val parsed = runCatching {
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).parse(rawDate)
    }.getOrNull()
    val date = parsed?.let {
        java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault()).format(it)
    } ?: rawDate
    return BackupDisplay(size, date, parsed?.time)
}

/** Ellipsizes long ids/paths in the middle so their head and tail stay readable. */
private fun middleEllipsize(text: String, max: Int): String {
    if (text.length <= max || max < 3) return text
    val keep = max - 1
    val head = (keep + 1) / 2
    val tail = keep - head
    return text.take(head) + "…" + text.takeLast(tail)
}

/** Formats a metric series for the selected window (1m / 5m / 30m at 2 s), downsampled to a
 * fixed point count so changing the range visibly changes the plotted span. */
private fun window(series: List<Float>, windowIndex: Int): List<Float> {
    val n = intArrayOf(30, 150, 900)[windowIndex]
    // Always return a snapshot, never the live mutable list. Compose remembers the chart by this
    // value; returning the same list object froze the drawn path while the number kept updating.
    val slice = if (series.size <= n) series.toList() else series.takeLast(n)
    if (slice.size <= 48) return slice
    return (0 until 48).map { i ->
        val from = i * slice.size / 48
        val to = maxOf(from + 1, (i + 1) * slice.size / 48)
        slice.subList(from, to).sum() / (to - from)
    }
}

/** Material 3 drawer: runtime health, telemetry, device details and settings. */
@OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)
@Composable
fun TelemetryDrawer(activity: WebActivity, onClose: () -> Unit, open: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("pi-pocket", Context.MODE_PRIVATE) }
    // Drawer-owned scope for the actions that call a suspend Guest function (storage, diagnostics).
    // The activity's lifecycleScope is not available here: Telemetry.kt only knows an Activity.
    val drawerScope = androidx.compose.runtime.rememberCoroutineScope()

    // --- sampled state: one 2 s sample while the drawer is visible ------------------------
    var sample by remember { mutableStateOf<Sample?>(null) }
    val cpuSeries = remember { mutableListOf<Float>() }
    val ramSeries = remember { mutableListOf<Float>() }      // Pi Pocket's own footprint, GB
    val deviceRamSeries = remember { mutableListOf<Float>() } // device-wide used, GB (sub-line only)
    val downSeries = remember { mutableListOf<Float>() }
    val upSeries = remember { mutableListOf<Float>() }
    var windowIndex by remember { mutableIntStateOf(0) }

    var memTotalBytes by remember { mutableLongStateOf(0L) }
    var memAvailBytes by remember { mutableLongStateOf(0L) }
    var batteryPct by remember { mutableIntStateOf(0) }
    var appDataBytes by remember { mutableLongStateOf(-1L) }

    val about = remember { Guest.about(context) }
    val phaseState = Guest.state.collectAsState()

    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        // The drawer content stays composed while closed; sample only while the user can see it.
        val myPid = android.os.Process.myPid()
        appDataBytes = -1L
        while (true) {
            val s = withContext(Dispatchers.IO) { sampleOnce(myPid, context) }
            sample = s
            s.cpuPct?.let { cpuSeries.add(it) }
            ramSeries.add((s.appPssMb / 1024f).coerceAtLeast(0f))
            deviceRamSeries.add(s.ramUsedGb)
            downSeries.add(s.netDownKBs)
            upSeries.add(s.netUpKBs)
            for (list in listOf(cpuSeries, ramSeries, deviceRamSeries, downSeries, upSeries)) {
                while (list.size > 900) list.removeAt(0)
            }
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val mi = android.app.ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            memTotalBytes = mi.totalMem
            memAvailBytes = mi.availMem
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
            batteryPct = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
            delay(2000)
        }
    }

    var wake by remember { mutableStateOf(prefs.getBoolean("wake_lock", true)) }
    var screen by remember { mutableStateOf(prefs.getBoolean("keep_screen_on", false)) }
    var autoRestart by remember { mutableStateOf(prefs.getBoolean("auto_restart", true)) }
    var batteryUnrestricted by remember {
        mutableStateOf(
            (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager)
                .isIgnoringBatteryOptimizations(context.packageName)
        )
    }
    var inspecting by remember { mutableStateOf(false) }
    var detailsMetric by remember { mutableStateOf<String?>(null) }
    var installedVersion by remember { mutableStateOf(Guest.installedPocketVersion()) }
    var debugLog by remember { mutableStateOf(Guest.debugLogging()) }
    var permissionsOpen by remember { mutableStateOf(false) }
    val meterStroke = androidx.compose.material3.WavyProgressIndicatorDefaults.linearIndicatorStroke
    val meterTrackStroke = androidx.compose.material3.WavyProgressIndicatorDefaults.linearTrackStroke
    var permTick by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        permTick++
        batteryUnrestricted = (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    }
    val requestPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permTick++
        batteryUnrestricted = (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    }
    var latestVersion by remember { mutableStateOf(dev.pocketpi.UpdatePrefs.available(context)) }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    var busy by remember { mutableStateOf(false) }
    var reloading by remember { mutableStateOf(false) }
    var operation by remember { mutableStateOf<Pair<String, String>?>(null) }
    val guestOperation by Guest.operation.collectAsState()
    val webProgress by activity.webProgress.collectAsState()
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var backupInfo by remember { mutableStateOf(Guest.backupInfo(context)) }
    var usage by remember { mutableStateOf<Guest.Usage?>(null) }
    var cleanable by remember { mutableStateOf<Long?>(null) }
    var cleaned by remember { mutableStateOf<Long?>(null) }
    /** Steps the last cleanup could not finish. Empty after a fully successful run. */
    var cleanFailures by remember { mutableStateOf<List<String>>(emptyList()) }
    var storageOpen by remember { mutableStateOf(false) }
    // Both values can change outside this composable (the startup dialog updates npm), so refresh
    // each time the drawer opens instead of freezing them at first composition.
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        installedVersion = Guest.installedPocketVersion()
        backupInfo = Guest.backupInfo(context)
        Guest.line("drawer: refresh installed=$installedVersion")
        Guest.latestPocketVersion { found ->
            Guest.line("drawer: npm latest=$found")
            latestVersion = found
            dev.pocketpi.UpdatePrefs.setAvailable(
                context,
                found?.takeIf { Guest.isNewer(it, installedVersion) }
            )
        }
        usage = withContext(Dispatchers.IO) { Guest.usage() }
    }

    val phase = phaseState.value.phase
    val detail = phaseState.value.detail
    val healthy = phase == Guest.Phase.Ready
    val allHealthy = healthy && batteryUnrestricted && (about["webview"] ?: "?") != "?"
    val working = phase == Guest.Phase.Starting
    val degraded = phase == Guest.Phase.Rootfs || phase == Guest.Phase.Node ||
        phase == Guest.Phase.Pocket
    val stopped = phase == Guest.Phase.Idle || phase == Guest.Phase.Failed

    val procCount = sample?.procs?.size ?: 0
    val highLoad = rememberHighLoad(sample)
    val processesState = buildProcessesUi(sample, highLoad)
    val uptime = uptimeText(Guest.serverStartedAt)
    val bigFont = LocalDensity.current.fontScale > 1.25f
    val browserHost = remember { dev.pocketpi.GuestProxy.lanAddress() ?: "127.0.0.1" }

    ModalDrawerSheet(
        modifier = Modifier.width(316.dp),
        drawerContainerColor = D.bg,
        drawerShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        // No inset padding on the sheet itself: it must paint to the very bottom edge so it merges
        // with the navigation bar instead of stopping above it and leaving a strip of page colour
        // between the drawer and the bar. The CONTENT below takes the insets instead.
        windowInsets = WindowInsets(0, 0, 0, 0),
    ) {
        Box(Modifier.fillMaxSize().background(D.bg)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // The toolbar is a real sibling BELOW the scroll viewport (weight(1f) on the scroll), so
            // nothing can ever scroll underneath it — a 96 dp bottom padding only worked until a
            // section grew taller than that, and Backup visibly clipped under the bar.
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, start = 10.dp, end = 10.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // ---- 1. Hero: header + status in one shape -------------------------------
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomEnd = 16.dp, bottomStart = 16.dp))
                        .background(D.heroBg)
                        .padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Pi Pocket", style = TextStyle(fontSize = 26.sp, color = D.heroText, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
                            Spacer(Modifier.height(4.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(D.heroContainer)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        "v$installedVersion",
                                        style = TextStyle(fontSize = 12.sp, color = D.heroText.copy(alpha = 0.8f), fontFamily = FontFamily.Monospace),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                                if (latestVersion?.let { Guest.isNewer(it, installedVersion) } == true) {
                                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(D.amber))
                                }
                                Text(
                                    "up $uptime",
                                    style = TextStyle(fontSize = 12.sp, color = D.heroText.copy(alpha = 0.7f), fontFamily = FontFamily.Monospace),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                dev.pocketpi.Guest.line("drawer: closed")
                                onClose()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(50))
                                .background(D.heroContainer),
                        ) {
                            androidx.compose.material3.Icon(
                                Icons.Filled.Close,
                                contentDescription = "Close drawer",
                                modifier = Modifier.size(22.dp),
                                tint = D.heroText,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    val openInChrome: () -> Unit = {
                        drawerScope.launch {
                            val target = withContext(Dispatchers.IO) {
                                val host = dev.pocketpi.GuestProxy.lanAddress()
                                val path = Guest.signInLinkPath()
                                host?.let { h -> path?.let { p -> "http://$h:${Guest.PORT}$p" } }
                            }
                            if (target == null) {
                                snackbar.showSnackbar("Could not prepare a browser sign-in link")
                                return@launch
                            }
                            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(target))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                .setPackage("com.android.chrome")
                            if (intent.resolveActivity(context.packageManager) != null) {
                                context.startActivity(intent)
                            } else {
                                intent.setPackage(null)
                                runCatching { context.startActivity(intent) }.onFailure {
                                    snackbar.showSnackbar("No browser is installed")
                                }
                            }
                        }
                    }
                    val statusBlock: @Composable () -> Unit = {
                        Column {
                            Text(
                                when {
                                    allHealthy -> "All systems healthy"
                                    healthy -> "Running with warnings"
                                    working -> "Working…"
                                    degraded -> "Needs attention"
                                    else -> "Something stopped"
                                },
                                style = TextStyle(fontSize = 18.sp, color = D.heroText, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                                maxLines = 2,
                            )
                            Text(
                                when {
                                    healthy -> "Serving on $browserHost:${Guest.PORT}"
                                    degraded -> detail.ifBlank { "Starting up" }
                                    else -> detail.ifBlank { "The server is not running" }
                                },
                                style = TextStyle(fontSize = 12.sp, color = D.heroText.copy(alpha = 0.75f)),
                                maxLines = if (bigFont) 2 else 1,
                                softWrap = bigFont,
                                overflow = if (bigFont) TextOverflow.Clip else TextOverflow.Ellipsis,
                            )
                            if (healthy) {
                                Spacer(Modifier.height(6.dp))
                                FilledTonalButton(
                                    onClick = openInChrome,
                                    colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                        containerColor = D.heroContainer,
                                        contentColor = D.clay,
                                    ),
                                ) {
                                    androidx.compose.material3.Icon(
                                        Icons.Filled.OpenInBrowser,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open in Chrome", style = TextStyle(fontSize = 12.sp), maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                    if (bigFont) {
                        Column {
                            CookieStatus(healthy = healthy, degraded = degraded, working = working, sizeDp = 52)
                            Spacer(Modifier.height(10.dp))
                            statusBlock()
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CookieStatus(healthy = healthy, degraded = degraded, working = working, sizeDp = 52)
                            Spacer(Modifier.width(12.dp))
                            statusBlock()
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    // Status chips: Runtime, Node, WebView, Keepalive.
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, androidx.compose.ui.Alignment.CenterHorizontally),
                    ) {
                        Chip("Runtime", healthy)
                        Chip("Node", healthy)
                        Chip("WebView", (about["webview"] ?: "?") != "?")
                        Chip("Keepalive", batteryUnrestricted)
                    }
                }

                // ---- 2. Needs attention: only when something actually needs action ---------
                val updateAvailable = latestVersion?.takeIf { Guest.isNewer(it, installedVersion) }
                val permRows = remember(permTick) {
                    fun granted(permission: String) = android.content.pm.PackageManager.PERMISSION_GRANTED ==
                        context.checkSelfPermission(permission)
                    val pm = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                    listOf(
                        PermInfo(
                            "Notifications", "Alerts, approvals and the live status card",
                            if (Build.VERSION.SDK_INT >= 33) granted(android.Manifest.permission.POST_NOTIFICATIONS) else true,
                            12, "notify",
                        ),
                        PermInfo("Microphone", "Voice input in the web app", granted(android.Manifest.permission.RECORD_AUDIO), 13, "mic"),
                        PermInfo("Camera", "Camera input in the web app", granted(android.Manifest.permission.CAMERA), 14, "camera"),
                        PermInfo(
                            "All files access", "Shared storage inside the Linux guest",
                            runCatching { android.os.Environment.isExternalStorageManager() }.getOrDefault(false), 15, "files",
                        ),
                        PermInfo(
                            "Battery optimization", "Exempt from Android's background limits",
                            pm.isIgnoringBatteryOptimizations(context.packageName), 9, "battery",
                        ),
                    )
                }
                val missingPerms = permRows.filter { !it.granted }
                val permSummary = when {
                    missingPerms.isEmpty() -> "All granted"
                    missingPerms.size == 1 && missingPerms[0].action == "battery" -> "Battery: Optimized"
                    else -> missingPerms.joinToString(", ") { if (it.action == "battery") "Battery: Optimized" else it.label } + " need attention"
                }
                fun performPermAction(row: PermInfo) {
                    when (row.action) {
                        "notify" -> if (Build.VERSION.SDK_INT >= 33)
                            requestPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        else runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                        "mic" -> requestPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                        "camera" -> requestPermission.launch(android.Manifest.permission.CAMERA)
                        "files" -> runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    android.net.Uri.parse("package:${context.packageName}"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }.onFailure {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                        "battery" -> openBatteryRequest(context)
                    }
                }
                val backup = parseBackup(backupInfo)
                val backupStale = backup == null || (backup.atMillis != null && System.currentTimeMillis() - backup.atMillis > 7L * 24 * 3600 * 1000)
                fun startBackup() {
                    if (busy) return
                    busy = true
                    operation = "Backing up" to "Archiving the Linux guest. Keep the screen on."
                    backupStatus = "backing up..."
                    runCatching {
                        Guest.backupInBackground(context) { result ->
                            backupStatus = result
                            backupInfo = Guest.backupInfo(context)
                            busy = false
                            operation = null
                        }
                    }.onFailure { error ->
                        backupStatus = "backup failed: ${error.message ?: "unknown error"}"
                        busy = false
                        operation = null
                    }
                }
                fun startUpdate() {
                    val target = updateAvailable ?: return
                    if (busy) return
                    busy = true
                    operation = "Updating Pi Pocket" to "Installing $target"
                    runCatching {
                        val started = Guest.updatePocketInBackground(context, target) { result ->
                            installedVersion = Guest.installedPocketVersion()
                            val ok = installedVersion == target
                            dev.pocketpi.UpdatePrefs.setAvailable(context, if (ok) null else target)
                            latestVersion = if (ok) null else target
                            Guest.clearOperation()
                            busy = false
                            operation = null
                            drawerScope.launch {
                                snackbar.showSnackbar(if (ok) "Updated to $installedVersion" else "Update failed: $result")
                            }
                        }
                        if (!started) {
                            Guest.clearOperation()
                            busy = false
                            operation = null
                            drawerScope.launch { snackbar.showSnackbar("Update could not start") }
                        }
                    }.onFailure {
                        Guest.clearOperation()
                        busy = false
                        operation = null
                    }
                }
                fun startRestore() {
                    if (busy || backup == null) return
                    busy = true
                    operation = "Restoring backup" to "Replacing guest files, then starting the server again."
                    runCatching {
                        Guest.restoreInBackground(context) { result ->
                            backupInfo = Guest.backupInfo(context)
                            Guest.clearOperation()
                            busy = false
                            operation = null
                            if (!result.startsWith("restored")) drawerScope.launch { snackbar.showSnackbar(result) }
                        }
                    }.onFailure {
                        Guest.clearOperation()
                        busy = false
                        operation = null
                        drawerScope.launch { snackbar.showSnackbar("Restore could not start: ${it.message}") }
                    }
                }
                val attention = buildList {
                    if (updateAvailable != null) add(
                        AttentionItem(
                            "Update available", "Pi Pocket server $updateAvailable",
                            "Update", Icons.Filled.Refresh, { startUpdate() },
                        )
                    )
                    if (missingPerms.isNotEmpty()) add(
                        AttentionItem(
                            "Permission issue", permSummary,
                            "Fix", Icons.Filled.VerifiedUser, { performPermAction(missingPerms.first()) },
                        )
                    )
                    if (backupStale) add(
                        AttentionItem(
                            "Backup",
                            if (backup == null) "No backup yet" else "Last backup is over 7 days old",
                            "Back up", Icons.Filled.CloudUpload, { startBackup() },
                        )
                    )
                    if (procCount >= 24) add(
                        AttentionItem(
                            "Process limit", "$procCount of $PROCESS_CAP used",
                            "Inspect", Icons.Filled.Memory, { inspecting = true },
                        )
                    )
                }
                if (attention.isNotEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(lerp(D.surface, D.amber, 0.16f))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "Needs attention · ${attention.size}",
                            style = TextStyle(fontSize = 13.sp, color = D.amber, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                        )
                        attention.forEach { item ->
                            if (bigFont) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            Modifier.size(36.dp).clip(RoundedCornerShape(50)).background(D.tonal),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            androidx.compose.material3.Icon(item.icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = D.amber)
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text(item.title, style = TextStyle(fontSize = 14.sp, color = D.text, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 3)
                                            Text(item.subtitle, style = TextStyle(fontSize = 12.sp, color = D.muted), maxLines = 5, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    Box(
                                        Modifier
                                            .align(Alignment.End)
                                            .clip(RoundedCornerShape(50))
                                            .background(if (item.action == "Update") D.amber else D.heroContainer)
                                            .clickable { item.onClick() }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            item.action,
                                            style = TextStyle(fontSize = 12.sp, color = if (item.action == "Update") D.bg else D.clay, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        Modifier.size(36.dp).clip(RoundedCornerShape(50)).background(D.tonal),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        androidx.compose.material3.Icon(item.icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = D.amber)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(item.title, style = TextStyle(fontSize = 14.sp, color = D.text, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 2)
                                        Text(item.subtitle, style = TextStyle(fontSize = 12.sp, color = D.muted), maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    }
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(if (item.action == "Update") D.amber else D.heroContainer)
                                            .clickable { item.onClick() }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                    ) {
                                        Text(
                                            item.action,
                                            style = TextStyle(fontSize = 12.sp, color = if (item.action == "Update") D.bg else D.clay, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ---- 3. Live telemetry (whole app process tree) -------------------------------
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("Live telemetry")
                    Spacer(Modifier.weight(1f))
                    WindowSelector(windowIndex) { windowIndex = it }
                }
                val memTotalGb = (memTotalBytes / (1024f * 1024f * 1024f)).coerceAtLeast(0.01f)
                val memFreeGb =
                    (memAvailBytes / (1024f * 1024f * 1024f)).coerceIn(0f, memTotalGb)
                val appMemGb = ramSeries.lastOrNull() ?: 0f
                val cpuNow = sample?.cpuPct
                val downNow = downSeries.lastOrNull() ?: 0f
                val upNow = upSeries.lastOrNull() ?: 0f
                val cpuAvg = if (cpuSeries.isNotEmpty()) cpuSeries.average().toFloat() else 0f
                val cpuPeak = cpuSeries.maxOrNull() ?: cpuNow ?: 0f
                val coreLevels = sample?.corePct?.takeIf { it.isNotEmpty() }
                    ?: List(Runtime.getRuntime().availableProcessors().coerceIn(1, 8)) { 0f }
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val half = if (bigFont) maxWidth else (maxWidth - 8.dp) / 2
                        val memoryTile: @Composable (Modifier) -> Unit = { tileModifier ->
                            SparklineTile(
                                label = "Memory",
                                value = String.format("%.2f", appMemGb),
                                unit = "GB",
                                secondary = "",
                                legend = {
                                    Column {
                                        Text(
                                            "Free memory available",
                                            style = TextStyle(fontSize = 10.sp, color = D.muted),
                                            maxLines = 1,
                                        )
                                        Text(
                                            String.format("%.1f/%.1f GB", memFreeGb, memTotalGb),
                                            style = TextStyle(fontSize = 10.sp, color = D.text),
                                            maxLines = 1,
                                        )
                                    }
                                },
                                series = window(ramSeries, windowIndex),
                                line = D.clay,
                                scaleFloor = 4f,
                                compact = true,
                                modifier = tileModifier,
                                onClick = { detailsMetric = "memory" },
                            )
                        }
                        val networkTile: @Composable (Modifier) -> Unit = { tileModifier ->
                            SparklineTile(
                                label = "Network",
                                value = String.format("%.0f", downNow),
                                unit = "KB/s",
                                secondary = "download and upload in KB/s",
                                series = window(downSeries, windowIndex),
                                line = D.ok,
                                scaleFloor = 64f,
                                secondSeries = window(upSeries, windowIndex),
                                secondColor = D.purple,
                                compact = true,
                                legend = {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            "↓ DOWN",
                                            style = TextStyle(fontSize = 10.sp, color = D.ok, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                                            maxLines = 1, softWrap = false,
                                        )
                                        Text(
                                            String.format("↑ UP %.0f KB/s", upNow),
                                            style = TextStyle(fontSize = 10.sp, color = D.purple, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                                            maxLines = 1, softWrap = false,
                                        )
                                    }
                                },
                                modifier = tileModifier,
                                onClick = { detailsMetric = "network" },
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SparklineTile(
                                label = "CPU",
                                value = cpuNow?.let { String.format("%.1f", it) } ?: "—",
                                unit = "%",
                                secondary = String.format("avg %.0f%% · peak %.0f%%", cpuAvg, cpuPeak),
                                series = window(cpuSeries, windowIndex),
                                line = D.purple,
                                scaleFloor = 50f,
                                headerAccessory = { CoreMini(coreLevels) },
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { detailsMetric = "cpu" },
                            )
                            if (bigFont) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    memoryTile(Modifier.fillMaxWidth())
                                    networkTile(Modifier.fillMaxWidth())
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    memoryTile(Modifier.width(half))
                                    networkTile(Modifier.width(half))
                                }
                            }
                            ProcessesRow(
                                count = processesState.runningCount,
                                cap = processesState.roles.size,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { inspecting = true },
                            )
                        }
                    }
                }
                // ---- 4. Settings: full-width rows -------------------------------------------
                SectionLabel("Settings")
                SegmentedGroup(3) { index ->
                    when (index) {
                        0 -> SwitchRow(
                            "Run with screen off",
                            "Keeps Pi Pocket working while locked",
                            wake, index, 3, 6,
                        ) { v ->
                            wake = v
                            prefs.edit().putBoolean("wake_lock", v).apply()
                            dev.pocketpi.GuestService.start(activity)
                        }
                        1 -> SwitchRow(
                            "Keep screen on",
                            "Leave the display awake while open",
                            screen, index, 3, 7,
                        ) { v ->
                            screen = v
                            prefs.edit().putBoolean("keep_screen_on", v).apply()
                            if (v) activity.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            else activity.window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        }
                        2 -> SwitchRow(
                            "Restart if runtime stops",
                            "Relaunch the server if it exits",
                            autoRestart, index, 3, 8,
                        ) { v ->
                            autoRestart = v
                            prefs.edit().putBoolean("auto_restart", v).apply()
                        }
                    }
                }

                // ---- 5. Data: backup, restore and app data in one grouped card --------------
                SectionLabel("Data")
                SegmentedGroup(3) { index ->
                    when (index) {
                        0 -> ActionRow(
                            headline = "Back up now",
                            supporting = when {
                                busy -> "Backing up…"
                                backup != null -> "Last backup: ${backup.date} · ${backup.size}"
                                else -> "No backup yet"
                            },
                            index = 0, count = 3, glyph = 17,
                            trailing = if (busy || bigFont) null else "Back up",
                        ) { startBackup() }
                        1 -> ActionRow(
                            headline = "Restore backup",
                            supporting = if (backup != null) "From ${backup.date}" else "No backup yet",
                            index = 1, count = 3, glyph = 18,
                            trailing = null,
                        ) { startRestore() }
                        else -> {
                            LaunchedEffect(storageOpen) {
                                if (storageOpen) {
                                    usage = withContext(Dispatchers.IO) { Guest.usage() }
                                    cleanable = withContext(Dispatchers.IO) { Guest.cleanableBytes() }
                                }
                            }
                            Column {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { storageOpen = !storageOpen },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    TonalGlyph(21)
                                    Column(Modifier.weight(1f)) {
                                        Text("App data", style = TextStyle(fontSize = 15.sp, color = D.text), maxLines = 2)
                                        Text(
                                            usage?.let { it.total } ?: "Checking app data size…",
                                            style = TextStyle(fontSize = 12.sp, color = D.muted),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Chevron(D.muted)
                                }
                                if (storageOpen) {
                                    Spacer(Modifier.height(10.dp))
                                    Box(Modifier.fillMaxWidth().height(1.dp).background(D.surfaceBorder))
                                    Spacer(Modifier.height(10.dp))
                                    val snapshot = usage
                                    if (snapshot == null) {
                                        Text("Checking app data size…", style = TextStyle(fontSize = 12.sp, color = D.muted))
                                    } else {
                                        val breakdown = snapshot.rows.map { it.first to sizeMb(it.second) }
                                        val totalMb = breakdown.sumOf { it.second.toDouble() }.toFloat()
                                        val palette = listOf(D.clay, D.purple, D.ok, D.amber, D.link)
                                        Text(
                                            snapshot.total,
                                            style = TextStyle(
                                                fontSize = 22.sp, color = D.text,
                                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                                fontFeatureSettings = "tnum",
                                            ),
                                        )
                                        Text("Used by the guest", style = TextStyle(fontSize = 11.sp, color = D.muted))
                                        Spacer(Modifier.height(10.dp))
                                        if (totalMb > 0f) {
                                            Row(
                                                Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(D.tonal),
                                            ) {
                                                breakdown.forEachIndexed { i, (_, mb) ->
                                                    if (mb > 0f) {
                                                        Box(
                                                            Modifier.weight(mb / totalMb).fillMaxHeight()
                                                                .background(palette[i % palette.size]),
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(Modifier.height(10.dp))
                                            breakdown.forEachIndexed { i, (name, mb) ->
                                                Row(
                                                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(palette[i % palette.size]))
                                                    Text(name, Modifier.weight(1f), style = TextStyle(fontSize = 13.sp, color = D.text), maxLines = 1)
                                                    Text(
                                                        String.format("%.0f%%", mb / totalMb * 100f),
                                                        style = TextStyle(fontSize = 11.sp, color = D.muted, fontFeatureSettings = "tnum"),
                                                    )
                                                    Text(
                                                        snapshot.rows[i].second,
                                                        style = TextStyle(fontSize = 13.sp, color = D.muted, fontFeatureSettings = "tnum"),
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        "App data survives updates; clean up removes guest caches and old runtime copies.",
                                        style = TextStyle(fontSize = 12.sp, color = D.muted),
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "Cleanable now: ${cleanable?.let(::formatBytes) ?: "checking…"}",
                                        style = TextStyle(fontSize = 12.sp, color = D.text),
                                    )
                                    cleaned?.let { freed ->
                                        // A run where a step failed still reports what it freed, but
                                        // the combined line names the steps so a partial result is not
                                        // mistaken for a complete one.
                                        Text(
                                            if (cleanFailures.isEmpty())
                                                "Last cleanup freed ${formatBytes(freed)}"
                                            else
                                                "Last cleanup freed ${formatBytes(freed)} · could not clear " +
                                                    cleanFailures.joinToString(", "),
                                            style = TextStyle(
                                                fontSize = 12.sp,
                                                color = if (cleanFailures.isEmpty()) D.ok else D.danger,
                                            ),
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                busy = true
                                                operation = "Cleaning app data" to "Removing guest caches and old runtime copies."
                                                drawerScope.launch {
                                                    try {
                                                        val result = Guest.cleanUp()
                                                        cleaned = result.freed
                                                        cleanFailures = result.failures
                                                        usage = withContext(Dispatchers.IO) { Guest.usage() }
                                                        cleanable = withContext(Dispatchers.IO) { Guest.cleanableBytes() }
                                                        android.widget.Toast.makeText(
                                                            context,
                                                            if (result.failures.isEmpty())
                                                                "Cleaned ${formatBytes(result.freed)}"
                                                            else
                                                                "Freed ${formatBytes(result.freed)}; " +
                                                                    "could not clear ${result.failures.joinToString(", ")}",
                                                            android.widget.Toast.LENGTH_SHORT,
                                                        ).show()
                                                    } finally {
                                                        dev.pocketpi.Guest.clearOperation()
                                                        busy = false
                                                        operation = null
                                                    }
                                                }
                                            },
                                            enabled = !busy,
                                            colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = D.danger),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, D.surfaceBorder),
                                        ) {
                                            androidx.compose.material3.Icon(Icons.Filled.Storage, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (busy) "Cleaning…" else "Clean up", style = TextStyle(fontSize = 12.sp))
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                drawerScope.launch { usage = withContext(Dispatchers.IO) { Guest.usage() } }
                                            },
                                            colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = D.clay),
                                            border = androidx.compose.foundation.BorderStroke(1.dp, D.surfaceBorder),
                                        ) {
                                            androidx.compose.material3.Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Refresh", style = TextStyle(fontSize = 12.sp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                backupStatus?.let {
                    Text(it, style = TextStyle(fontSize = 12.sp, color = D.muted))
                }

                // ---- 6. Support: permission status -------------------------------------------
                SectionLabel("Support")
                SegItem(0, 1) {
                    ActionRow(
                        headline = "Permission status",
                        supporting = permSummary,
                        supportingColor = if (missingPerms.isEmpty()) D.ok else D.amber,
                        index = 0, count = 1, glyph = 15,
                        trailing = null,
                    ) {
                        permissionsOpen = !permissionsOpen
                    }
                }
                if (permissionsOpen) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(D.surface).padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        permRows.forEachIndexed { i, row ->
                            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(D.surfaceBorder))
                            val statusText = if (row.granted) "Granted" else "Missing"
                            val statusColor = if (row.granted) D.ok else D.danger
                            if (bigFont) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(D.surface)
                                        .clickable(enabled = !row.granted) { performPermAction(row) }
                                        .padding(vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        TonalGlyph(row.glyph)
                                        Column(Modifier.weight(1f)) {
                                            Text(row.label, style = TextStyle(fontSize = 15.sp, color = D.text), maxLines = 3)
                                            Text(row.supporting, style = TextStyle(fontSize = 12.sp, color = D.muted), maxLines = 5)
                                        }
                                    }
                                    Text(
                                        statusText,
                                        style = TextStyle(fontSize = 12.sp, color = statusColor),
                                        modifier = Modifier.align(Alignment.End),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            } else {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(D.surface)
                                        .clickable(enabled = !row.granted) { performPermAction(row) },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    TonalGlyph(row.glyph)
                                    Column(Modifier.weight(1f)) {
                                        Text(row.label, style = TextStyle(fontSize = 15.sp, color = D.text), maxLines = 3)
                                        Text(row.supporting, style = TextStyle(fontSize = 12.sp, color = D.muted), maxLines = 4)
                                    }
                                    Text(
                                        statusText,
                                        style = TextStyle(fontSize = 12.sp, color = statusColor),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
                // ---- 7. Debug ---------------------------------------------------------------
                SectionLabel("Debug")
                SegItem(0, 1) {
                    SwitchRow(
                        "Debug logging",
                        "Record runtime diagnostics to a file",
                        debugLog, 0, 1, 10,
                    ) { v ->
                        debugLog = v
                        Guest.setDebugLogging(context, v)
                    }
                }
                AnimatedVisibility(
                    visible = debugLog,
                    enter = fadeIn(tween(180)) + expandVertically(
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
                    ),
                    exit = fadeOut(tween(120)) + shrinkVertically(
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                    ),
                ) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(D.surface).padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "On — new lines are written to this file.",
                            style = TextStyle(fontSize = 12.sp, color = D.muted),
                        )
                        Text(
                            middleEllipsize(Guest.logPath ?: Guest.LOG_DIR, if (bigFont) 24 else 44),
                            style = TextStyle(fontSize = 12.sp, color = D.muted, fontFamily = FontFamily.Monospace),
                            maxLines = 2,
                            overflow = TextOverflow.Clip,
                        )
                        FilledTonalButton(
                            onClick = { shareLogFile(activity) },
                            colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                                containerColor = D.heroContainer,
                                contentColor = D.clay,
                            ),
                        ) {
                            androidx.compose.material3.Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share file", style = TextStyle(fontSize = 12.sp))
                        }
                    }
                }
                // ---- 8. Device & runtime ---------------------------------------------------
                SectionLabel("Device & runtime")
                SegmentedGroup(4) { index ->
                    if (index == 0) {
                        val serverSummary: @Composable (Modifier) -> Unit = { summaryModifier ->
                            Row(
                                summaryModifier,
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                TonalGlyph(1)
                                Column(Modifier.weight(1f)) {
                                    Text("Pi Pocket server", style = TextStyle(fontSize = 15.sp, color = D.text), maxLines = 2)
                                    Text(
                                        if (updateAvailable != null) "$installedVersion → $updateAvailable" else "$installedVersion · Up to date",
                                        style = TextStyle(fontSize = 12.sp, color = D.muted, fontFeatureSettings = "tnum"),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        serverSummary(Modifier.fillMaxWidth())
                    } else {
                        val (title, value, glyph) = when (index) {
                            1 -> Triple("Runtime", about["distro"] ?: "Alpaquita glibc", 11)
                            2 -> Triple("Node", about["node"] ?: "?", 5)
                            else -> Triple(
                                "Device",
                                "${about["device"] ?: "?"} · Android ${about["android"] ?: "?"}", 3,
                            )
                        }
                        AboutRow(title, value, glyph = glyph)
                    }
                }

            }

            // ---- 9. Toolbar: a real sibling below the scroll viewport, floating inside the sheet ---
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(32.dp))
                        .background(D.surface)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ToolAction("Reload", Icons.Filled.Refresh, D.onTonal, D.tonal, Modifier.weight(1f), enabled = !reloading, busy = reloading) {
                        if (reloading) return@ToolAction
                        activity.webProgress.value = 0f
                        activity.currentWeb()?.reload()
                        reloading = true
                        drawerScope.launch {
                            val deadline = System.currentTimeMillis() + 20_000L
                            while (activity.webProgress.value < 0.99f &&
                                System.currentTimeMillis() < deadline
                            ) kotlinx.coroutines.delay(100)
                            reloading = false
                        }
                    }
                    ToolAction("Restart", Icons.Filled.RestartAlt, D.onTonal, D.tonal, Modifier.weight(1f)) {
                        operation = "Restarting Pi Pocket" to "Stopping and starting the server"
                        Guest.restartInBackground(context) { detail ->
                            Guest.line("drawer: restarted — $detail")
                            operation = null
                            activity.currentWeb()?.post { activity.currentWeb()?.reload() }
                        }
                    }
                    ToolAction("Exit", Icons.Filled.PowerSettingsNew, D.danger, D.dangerBg, Modifier.weight(1f)) {
                        Guest.powerOff(context)
                        onClose()
                    }
                }
            }
            } // status-bar inset wrapper

            androidx.compose.material3.SnackbarHost(
                snackbar,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            )
        }

        // ---- dialogs: Details, Inspect, Restart confirmation, Restore confirmation --------
        if (detailsMetric != null) {
            AlertDialog(
                onDismissRequest = { detailsMetric = null },
                containerColor = D.bg,
                titleContentColor = D.text,
                textContentColor = D.muted,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Details",
                            style = TextStyle(
                                fontSize = 20.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { detailsMetric = null }) {
                            androidx.compose.material3.Icon(
                                Icons.Filled.Close,
                                contentDescription = "Close",
                                tint = D.text,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                },
                text = {
                    TelemetryDetails(
                        cpu = window(cpuSeries, windowIndex),
                        cpuNow = sample?.cpuPct,
                        coreLevels = sample?.corePct?.takeIf { it.isNotEmpty() }
                            ?: List(Runtime.getRuntime().availableProcessors().coerceIn(1, 8)) { 0f },
                        memory = window(ramSeries, windowIndex),
                        memTotalGb = (memTotalBytes / (1024f * 1024f * 1024f)).coerceAtLeast(0.01f),
                        network = window(downSeries, windowIndex),
                        upload = window(upSeries, windowIndex),
                    )
                },
                confirmButton = {},
            )
        }
        if (inspecting) {
            ProcessesDialog(processesState, onDismiss = { inspecting = false })
        }
        val drawerFullScreenOperation = operation?.first in setOf(
            "Restarting Pi Pocket", "Backing up", "Restoring backup", "Updating Pi Pocket", "Cleaning app data",
        )
        if (operation != null && !drawerFullScreenOperation) {
            val (title, detail) = operation!!
            val fraction = guestOperation?.fraction ?: 0f
            val stage = guestOperation?.label ?: detail
            val operationStep = guestOperation?.step ?: 1
            val operationTotal = guestOperation?.total ?: 5
            AlertDialog(
                onDismissRequest = {},
                containerColor = D.surface,
                titleContentColor = D.text,
                textContentColor = D.muted,
                properties = androidx.compose.ui.window.DialogProperties(
                    dismissOnBackPress = false, dismissOnClickOutside = false,
                ),
                text = {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        UnifiedProgress(
                            modifier = Modifier.fillMaxWidth().height(420.dp),
                            stage = stage,
                            fraction = fraction,
                            step = operationStep,
                            total = operationTotal,
                            elapsedMs = guestOperation?.elapsedMs ?: 0L,
                        )
                    }
                },
                confirmButton = {},
            )
        }
    }
}

/** A status chip in the hero: dot + label in the hero container colour. */
@Composable
private fun Chip(label: String, ok: Boolean) {
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(D.heroContainer)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(Modifier.size(7.dp)) { drawCircle(if (ok) D.ok else D.amber) }
        Text(label, style = TextStyle(fontSize = 11.sp, color = D.heroText))
    }
}

/** Renders [count] segmented rows with per-position radii and 2 dp gaps. */
@Composable
private fun SegmentedGroup(count: Int, row: @Composable (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 0 until count) {
            SegItem(i, count) { row(i) }
        }
    }
}

/**
 * The Device rows' leading icon: a 40 dp tonal circle with a stock Compose Material Icon. Hand-
 * drawing the chip, disk, battery, phone, globe, node and layers duplicated the library and made
 * the mark inconsistent with the rest of the interface.
 */
@Composable
internal fun TonalGlyph(which: Int) {
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(50))
            .background(D.tonal),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Icon(
            imageVector = when (which) {
                0 -> Icons.Filled.Memory
                1 -> Icons.Filled.Terminal
                2 -> Icons.Filled.BatteryFull
                3 -> Icons.Filled.PhoneAndroid
                4 -> Icons.Filled.Public
                5 -> Icons.Filled.AccountTree
                6 -> Icons.Filled.DarkMode
                7 -> Icons.Filled.LightMode
                8 -> Icons.Filled.RestartAlt
                9 -> Icons.Filled.BatteryFull
                10 -> Icons.Filled.BugReport
                11 -> Icons.Filled.Layers
                12 -> Icons.Filled.Notifications
                13 -> Icons.Filled.Mic
                14 -> Icons.Filled.CameraAlt
                15 -> Icons.Filled.VerifiedUser
                16 -> Icons.Filled.Android
                17 -> Icons.Filled.CloudUpload
                18 -> Icons.Filled.Restore
                19 -> Icons.Filled.BugReport
                20 -> Icons.Filled.Description
                21 -> Icons.Filled.Storage
                else -> Icons.Filled.Layers
            },
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = D.onTonal,
        )
    }
}

/** A settings row: label, then the switch. No vertical padding of its own — [SegItem] owns the
 * row's height, so a switch row and a plain row are both 56 dp. */
@Composable
private fun SwitchRow(
    label: String,
    supporting: String,
    checked: Boolean,
    index: Int,
    count: Int,
    glyph: Int,
    onChange: (Boolean) -> Unit,
) {
    val stacked = LocalDensity.current.fontScale > 1.25f
    if (glyph >= 0) {
        if (stacked) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TonalGlyph(glyph)
                    Column(Modifier.weight(1f)) {
                        Text(label, style = TextStyle(fontSize = 15.sp, color = D.text, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (supporting.isNotBlank()) Text(supporting, style = TextStyle(fontSize = 12.sp, color = D.muted), maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    SwitchWithCheck(checked, onChange)
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TonalGlyph(glyph)
                Column(Modifier.weight(1f)) {
                    Text(label, style = TextStyle(fontSize = 15.sp, color = D.text, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (supporting.isNotBlank()) Text(supporting, style = TextStyle(fontSize = 12.sp, color = D.muted), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                SwitchWithCheck(checked, onChange)
            }
        }
    } else {
        Column(Modifier.fillMaxWidth()) {
            Text(
                label,
                style = TextStyle(fontSize = 13.sp, color = D.text, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, lineHeight = 16.sp),
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
            if (supporting.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    supporting,
                    style = TextStyle(fontSize = 11.sp, color = D.muted, lineHeight = 14.sp),
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                SwitchWithCheck(checked, onChange)
            }
        }
    }
}

/** A navigation row: label, optional current state, chevron. [warn] turns the value amber: used by
 * Battery optimization, where "Optimized" is the state that gets the runtime killed. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun NavRow(
    label: String,
    value: String?,
    index: Int,
    count: Int,
    warn: Boolean = false,
    glyph: Int = 0,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TonalGlyph(glyph)
        Text(
            label,
            Modifier.weight(1f),
            style = TextStyle(fontSize = 15.sp, color = D.text),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (value != null) {
            Text(
                value,
                style = TextStyle(fontSize = 12.sp, color = if (warn) D.amber else D.muted),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.basicMarquee(),
            )
        }
        Chevron(D.muted)
    }
}

/**
 * An about row. Value first (the fact you came for), label trailing and never wrapping, and the
 * value allowed to shrink and ellipsise rather than squeezing the label to one character per line.
 */
@Composable
private fun AboutRow(label: String, value: String, glyph: Int = 3) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TonalGlyph(glyph)
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = TextStyle(fontSize = 15.sp, color = D.text),
                maxLines = 2,
            )
            Text(
                value,
                style = TextStyle(fontSize = 12.sp, color = D.muted),
                maxLines = 1,
                modifier = Modifier.basicMarquee(),
            )
        }
    }
}

/** A two-line action row: headline plus a supporting line, used by the Backup section. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun ActionRow(
    headline: String,
    supporting: String,
    index: Int,
    count: Int,
    glyph: Int,
    trailing: String? = null,
    supportingColor: Color = D.muted,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TonalGlyph(glyph)
        Column(Modifier.weight(1f)) {
            Text(headline, style = TextStyle(fontSize = 15.sp, color = D.text), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(supporting, style = TextStyle(fontSize = 12.sp, color = supportingColor), maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) {
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(D.heroContainer).padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(trailing, style = TextStyle(fontSize = 12.sp, color = D.clay, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 1, softWrap = false)
            }
        } else {
            Chevron(D.muted)
        }
    }
}

@Composable
@OptIn(
    ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)
private fun ToolAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    background: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
    onClick: () -> Unit,
) {
    val haptics = actionHaptics()
    Box(
        modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(if (enabled) background else background.copy(alpha = 0.4f))
            .clickable(enabled = enabled) { haptics.tap(); onClick() }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (busy) {
                ContainedLoadingIndicator(
                    modifier = Modifier.size(14.dp),
                    containerColor = tint.copy(alpha = 0.15f),
                    indicatorColor = tint,
                )
            } else {
                androidx.compose.material3.Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = tint)
            }
            Text(label, style = TextStyle(fontSize = 12.sp, color = if (enabled) tint else tint.copy(alpha = 0.4f), fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), maxLines = 1, softWrap = false)
        }
    }
}

/**
 * A 40 dp icon button with a tooltip. The glyphs are stock Compose Material Icons:
 * ContentCopy, Refresh and PowerSettingsNew, which stay visually distinct at this size.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolIcon(description: String, icon: Int, onClick: () -> Unit) {
    val tooltipState = rememberTooltipState()
    TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberTooltipPositionProvider(
            androidx.compose.material3.TooltipAnchorPosition.Above,
        ),
        tooltip = {
            PlainTooltip {
                Text(description, style = TextStyle(fontSize = 12.sp))
            }
        },
        state = tooltipState,
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(40.dp),
        ) {
            androidx.compose.material3.Icon(
                imageVector = when (icon) {
                    0 -> Icons.Filled.Refresh
                    1 -> Icons.Filled.PowerSettingsNew
                    else -> Icons.Filled.RestartAlt
                },
                contentDescription = description,
                modifier = Modifier.size(20.dp),
                tint = if (icon == 2) D.danger else D.onTonal,
            )
        }
    }
}

private fun gbBytes(bytes: Long): String {
    val gb = bytes / (1024f * 1024f * 1024f)
    return if (gb >= 10) String.format("%.0f GB", gb) else String.format("%.1f GB", gb)
}

