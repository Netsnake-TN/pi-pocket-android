package dev.pocketpi.ui

import android.os.SystemClock
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal enum class ProcRole(val label: String) {
    Runtime("Runtime"), Node("Node"), Keepalive("Keepalive"),
}

internal enum class RoleHealth { Running, HighLoad, NotRunning, Idle, Unavailable, Loading }

data class ThreadRow(val name: String, val tid: Int, val cpu: Float)

internal data class RoleRow(
    val role: ProcRole,
    val health: RoleHealth,
    val pid: Int?,
    val memMb: Int?,
    val cpu: Float?,
    val threads: List<ThreadRow> = emptyList(),
    val idleThreads: Int = 0,
)

internal data class ProcessesUiState(
    val totalCpu: Float?,
    val totalCpuHigh: Boolean,
    val totalMemMb: Int?,
    val roles: List<RoleRow>,
) {
    val runningCount: Int get() = roles.count {
        it.health == RoleHealth.Running || it.health == RoleHealth.HighLoad || it.health == RoleHealth.Idle
    }
}

private object PiStatus {
    val Ok get() = D.ok
    val Warn get() = D.amber
    val Error get() = D.danger
    val Idle get() = D.muted
}

private val OuterCorner = 18.dp
private val InnerCorner = 4.dp

private fun segmentShape(index: Int, count: Int) = RoundedCornerShape(
    topStart = if (index == 0) OuterCorner else InnerCorner,
    topEnd = if (index == 0) OuterCorner else InnerCorner,
    bottomStart = if (index == count - 1) OuterCorner else InnerCorner,
    bottomEnd = if (index == count - 1) OuterCorner else InnerCorner,
)

private fun ProcRole.icon() = when (this) {
    ProcRole.Runtime -> Icons.Filled.Layers
    ProcRole.Node -> Icons.Filled.Terminal
    ProcRole.Keepalive -> Icons.Filled.BatteryFull
}

private fun roleOf(name: String, cmdline: String = ""): ProcRole? {
    val all = "$name $cmdline"
    return when {
        all.contains("/home/node/bin/node", ignoreCase = true) ||
            all.contains("node", ignoreCase = true) -> ProcRole.Node
        all.contains("pocketpi", ignoreCase = true) -> ProcRole.Runtime
        else -> null
    }
}

private fun formatCpu(v: Float?): String = v?.let {
    if (it >= 10f) "%.0f%%".format(it) else "%.1f%%".format(it)
} ?: "—"

private fun formatMem(mb: Int?): String = when {
    mb == null -> "—"
    mb >= 1024 -> "%.1f GB".format(mb / 1024f)
    else -> "$mb MB"
}

private fun RoleRow.subLine(): String = when (health) {
    RoleHealth.Running -> if (role == ProcRole.Keepalive) "Foreground service" else "PID $pid · ${formatMem(memMb)}"
    RoleHealth.HighLoad -> "High load · ${formatMem(memMb)}"
    RoleHealth.NotRunning -> "Not running"
    RoleHealth.Idle -> "Foreground service"
    RoleHealth.Unavailable -> "Not available"
    RoleHealth.Loading -> "Reading…"
}

private fun RoleRow.valueText(): String = when (health) {
    RoleHealth.Idle -> "Idle"
    RoleHealth.Running, RoleHealth.HighLoad -> formatCpu(cpu)
    else -> "—"
}

private fun badgeColor(health: RoleHealth) = when (health) {
    RoleHealth.Running, RoleHealth.Idle -> PiStatus.Ok
    RoleHealth.HighLoad -> PiStatus.Warn
    RoleHealth.NotRunning -> PiStatus.Error
    RoleHealth.Unavailable, RoleHealth.Loading -> PiStatus.Idle
}

private fun healthFor(
    role: ProcRole,
    found: Boolean,
    cpu: Float?,
    high: Map<ProcRole, Boolean>,
): RoleHealth = when {
    role == ProcRole.Keepalive -> RoleHealth.Idle
    !found -> RoleHealth.Unavailable
    cpu == null -> RoleHealth.Loading
    high[role] == true && cpu >= 45f -> RoleHealth.HighLoad
    cpu >= 60f && high[role] != false -> RoleHealth.HighLoad
    else -> RoleHealth.Running
}

/** Hysteresis: enter HighLoad above 60% for 5 s, leave below 45% for 5 s. */
@Composable
internal fun rememberHighLoad(sample: Sample?): Map<ProcRole, Boolean> {
    val high = remember { mutableStateMapOf<ProcRole, Boolean>() }
    val since = remember { mutableStateMapOf<ProcRole, Long>() }
    LaunchedEffect(sample) {
        val now = SystemClock.elapsedRealtime()
        ProcRole.entries.forEach { role ->
            val cpu = roleCpu(sample, role)
            val wasHigh = high[role] == true
            val started = since[role] ?: now
            when {
                wasHigh && cpu != null && cpu < 45f -> {
                    if (now - started >= 5_000L) high[role] = false
                    if (high[role] == false) since[role] = now
                }
                !wasHigh && cpu != null && cpu > 60f -> {
                    if (now - started >= 5_000L) high[role] = true
                    if (high[role] != true) since[role] = now
                }
                else -> since[role] = now
            }
        }
    }
    return high.toMap()
}

private fun roleCpu(sample: Sample?, role: ProcRole): Float? {
    val values = sample?.procs.orEmpty()
        .filter { roleOf(it.name, it.cmdline) == role }.map { it.cpuPct }
    return if (values.isEmpty()) null else values.sum()
}

internal fun buildProcessesUi(sample: Sample?, high: Map<ProcRole, Boolean>): ProcessesUiState {
    val procs = sample?.procs.orEmpty()
    val roles = ProcRole.entries.map { role ->
        val matching = if (role == ProcRole.Keepalive) emptyList()
            else procs.filter { roleOf(it.name, it.cmdline) == role }
        val cpu = if (matching.isEmpty()) null else matching.sumOf { it.cpuPct.toDouble() }.toFloat()
        val mem = matching.mapNotNull { it.memMb }.takeIf { it.isNotEmpty() }?.sum()
        val threads = matching.flatMap { it.threads }.sortedByDescending { it.cpu }.take(5)
        val idleThreads = (matching.sumOf { it.threads.size } - threads.size).coerceAtLeast(0)
        RoleRow(
            role = role,
            health = healthFor(role, matching.isNotEmpty() || role == ProcRole.Keepalive, cpu, high),
            pid = matching.firstOrNull()?.pid,
            memMb = mem,
            cpu = cpu,
            threads = threads,
            idleThreads = idleThreads,
        )
    }
    val totalCpu = sample?.cpuPct
    val totalHigh = totalCpu != null && (high.values.any { it } || totalCpu > 60f)
    return ProcessesUiState(totalCpu, totalHigh, sample?.appPssMb?.toInt(), roles)
}

private sealed interface ListItem {
    val key: String

    data class Role(val row: RoleRow, val expanded: Boolean) : ListItem {
        override val key = "role-${row.role}"
    }
    data class Thread(val role: ProcRole, val thread: ThreadRow) : ListItem {
        override val key = "thread-${role}-${thread.tid}"
    }
    data class More(val role: ProcRole, val count: Int) : ListItem {
        override val key = "more-${role}"
    }
}

private fun buildItems(state: ProcessesUiState, expanded: ProcRole?): List<ListItem> = buildList {
    state.roles.forEach { row ->
        val open = row.role == expanded && row.threads.isNotEmpty()
        add(ListItem.Role(row, open))
        if (open) {
            row.threads.forEach { add(ListItem.Thread(row.role, it)) }
            if (row.idleThreads > 0) add(ListItem.More(row.role, row.idleThreads))
        }
    }
}

@Composable
internal fun ProcessesDialog(state: ProcessesUiState, onDismiss: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf<ProcRole?>(null) }
    val items = remember(state, expanded) { buildItems(state, expanded) }
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.8f).dp
    // Respect the system "remove animations" setting: at scale 0 the spec asks for a snap, not a
    // spring, so an expand does not animate for someone who turned animations off.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val animationsOff = remember(ctx) {
        android.provider.Settings.Global.getFloat(
            ctx.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) == 0f
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .heightIn(max = maxHeight),
            shape = RoundedCornerShape(28.dp),
            color = D.surface,
        ) {
            Column(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 16.dp),
            ) {
                Header(onDismiss)
                SummaryPills(state)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 600.dp)
                        .animateContentSize(
                            if (animationsOff) androidx.compose.animation.core.snap()
                            else spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessHigh),
                        ),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items.forEachIndexed { index, item ->
                        val shape = segmentShape(index, items.size)
                        when (item) {
                            is ListItem.Role -> RoleRowItem(item, shape) {
                                if (item.row.threads.isNotEmpty()) {
                                    expanded = if (expanded == item.row.role) null else item.row.role
                                }
                            }
                            is ListItem.Thread -> ThreadRowItem(item, shape)
                            is ListItem.More -> MoreThreadsItem(item, shape)
                        }
                    }
                }
                LiveFooter()
            }
        }
    }
}

@Composable
private fun Header(onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Processes",
            style = TextStyle(fontSize = 24.sp, color = D.text, fontWeight = FontWeight.Medium),
        )
        FilledTonalIconButton(
            onClick = onClose,
            modifier = Modifier.size(48.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = D.tonal,
                contentColor = D.text,
            ),
        ) {
            Icon(Icons.Filled.Close, contentDescription = "Close", modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun SummaryPills(state: ProcessesUiState) {
    Row(
        Modifier.padding(start = 6.dp, end = 6.dp, top = 14.dp, bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val warn = D.amber
        val cpuTint = if (state.totalCpuHigh) warn else D.clay
        Pill(Icons.Filled.Memory, "${formatCpu(state.totalCpu)} CPU", cpuTint, cpuTint)
        Pill(Icons.Filled.Storage, formatMem(state.totalMemMb), D.clay, D.text)
    }
}

@Composable
private fun Pill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, iconTint: Color, textColor: Color) {
    Row(
        Modifier.height(34.dp).clip(CircleShape).background(D.tonal).padding(start = 11.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = iconTint)
        Text(
            label,
            style = TextStyle(fontSize = 14.sp, color = textColor, fontFeatureSettings = "tnum"),
        )
    }
}

@Composable
private fun RoleRowItem(item: ListItem.Role, shape: androidx.compose.ui.graphics.Shape, onClick: () -> Unit) {
    val row = item.row
    val container = if (item.expanded) lerp(D.tonal, D.clay, 0.16f) else D.tonal
    val canExpand = row.threads.isNotEmpty()
    val rotation by animateFloatAsState(if (item.expanded) 180f else 0f, label = "chevron")

    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(shape)
            .background(container)
            .then(if (canExpand) Modifier.clickable { onClick() } else Modifier)
            .semantics(mergeDescendants = true) {
                contentDescription = "${row.role.label}, ${row.health.name.lowercase()}, " +
                    "${row.valueText()}, ${row.subLine()}" +
                    if (item.expanded) ", expanded" else ""
            }
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RoleTile(row.role, row.health, container)
        Column(Modifier.weight(1f)) {
            Text(
                row.role.label,
                style = TextStyle(fontSize = 16.sp, color = D.text),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                row.subLine(),
                style = TextStyle(fontSize = 12.5.sp, color = D.muted),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            row.valueText(),
            modifier = Modifier.widthIn(min = 54.dp),
            textAlign = TextAlign.End,
            softWrap = false,
            style = TextStyle(
                fontSize = 16.sp, color = valueColor(row), fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            ),
        )
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (canExpand) {
                Icon(
                    Icons.Filled.ExpandMore,
                    contentDescription = null,
                    tint = D.muted,
                    modifier = Modifier.size(20.dp).rotate(rotation),
                )
            }
        }
    }
}

@Composable
private fun valueColor(row: RoleRow): Color = when (row.health) {
    RoleHealth.HighLoad -> D.amber
    RoleHealth.Running -> D.clay
    else -> D.muted
}

@Composable
private fun RoleTile(role: ProcRole, health: RoleHealth, ringColor: Color) {
    val tile = D.clay.copy(alpha = 0.20f).compositeOver(D.tonal)
    Box(Modifier.size(40.dp)) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(tile),
            contentAlignment = Alignment.Center,
        ) {
            Icon(role.icon(), contentDescription = null, modifier = Modifier.size(22.dp), tint = D.clay)
        }
        Box(
            Modifier.align(Alignment.BottomEnd).offset(4.dp, 4.dp).size(14.dp)
                .border(2.5.dp, ringColor, CircleShape)
                .padding(2.5.dp).clip(CircleShape).background(badgeColor(health)),
        )
    }
}

@Composable
private fun ThreadRowItem(item: ListItem.Thread, shape: androidx.compose.ui.graphics.Shape) {
    val t = item.thread
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(D.threadContainer)
            .semantics(mergeDescendants = true) {
                contentDescription = "${t.name}, thread ${t.tid}, ${formatCpu(t.cpu)} cpu"
            }
            .padding(start = 30.dp, end = 44.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // The 30..48dp band is the empty gutter left of a thread label: a sub-thread marker
        // there keeps the label at 64dp, aligned with the parent role row's text.
        Icon(
            Icons.Filled.AccountTree,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = D.muted.copy(alpha = 0.7f),
        )
        Column(Modifier.weight(1f)) {
            Text(
                t.name,
                style = TextStyle(fontSize = 14.sp, color = D.text),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("TID ${t.tid}", style = TextStyle(fontSize = 12.sp, color = D.muted))
        }
        Text(
            formatCpu(t.cpu),
            style = TextStyle(
                fontSize = 14.sp, color = D.clay, fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
        )
    }
}

@Composable
private fun MoreThreadsItem(item: ListItem.More, shape: androidx.compose.ui.graphics.Shape) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(D.threadContainer)
            .semantics(mergeDescendants = true) {
                contentDescription = "${item.count} more idle threads"
            }
            .padding(start = 30.dp, end = 44.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            Icons.Filled.MoreHoriz,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = D.muted.copy(alpha = 0.7f),
        )
        Text(
            "+${item.count} idle threads",
            style = TextStyle(fontSize = 12.sp, color = D.muted),
        )
    }
}

@Composable
private fun LiveFooter() {
    Row(
        Modifier.padding(top = 12.dp, start = 6.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(PiStatus.Ok))
        Text("Live · updates every 1 s", style = TextStyle(fontSize = 12.sp, color = D.muted))
    }
}
