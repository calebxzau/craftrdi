package calebxzau.craftrdi.client.window

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calebxzau.craftrdi.client.task.ClientTaskManager
import calebxzau.craftrdi.client.task.TaskEntry
import calebxzau.craftrdi.client.task.TaskProgress
import calebxzau.craftrdi.client.task.TaskStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
internal fun TaskMenuButton() {
    val entries by ClientTaskManager.entries.collectAsState()
    val sortedEntries = remember(entries) { entries.sortedWith(taskEntryComparator) }
    val activeCount = entries.count { it.status.isActive }
    var expanded by remember { mutableStateOf(false) }
    var selectedRunId by remember { mutableStateOf<String?>(null) }
    var knownTerminalIds by remember {
        mutableStateOf(entries.filter { it.status.isTerminal }.mapTo(mutableSetOf()) { it.runId })
    }
    var hasNewFinishedTask by remember { mutableStateOf(false) }

    LaunchedEffect(entries) {
        val terminalIds = entries.filter { it.status.isTerminal }.mapTo(mutableSetOf()) { it.runId }
        if ((terminalIds - knownTerminalIds).isNotEmpty()) hasNewFinishedTask = true
        knownTerminalIds = terminalIds
        if (selectedRunId != null && entries.none { it.runId == selectedRunId }) selectedRunId = null
    }

    Box {
        ChromeIconButton(
            icon = "\uF019",
            description = "任务",
            onClick = {
                expanded = !expanded
                if (expanded) hasNewFinishedTask = false
            }
        )
        if (activeCount > 0) {
            TaskCountBadge(activeCount, Modifier.align(Alignment.TopEnd))
        }
        if (hasNewFinishedTask) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(7.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(420.dp)
        ) {
            if (sortedEntries.isEmpty()) {
                Text(
                    "暂无任务",
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                sortedEntries.forEach { entry ->
                    TaskMenuRow(
                        entry = entry,
                        onOpen = {
                            selectedRunId = entry.runId
                            expanded = false
                        },
                        onCancel = { ClientTaskManager.cancel(entry.runId) }
                    )
                }
                HorizontalDivider()
                TextButton(
                    onClick = ClientTaskManager::clearFinished,
                    enabled = entries.any { it.status.isTerminal },
                    modifier = Modifier.align(Alignment.End).padding(horizontal = 8.dp)
                ) {
                    Text("清除已结束任务")
                }
            }
        }
    }

    selectedRunId?.let { runId ->
        entries.firstOrNull { it.runId == runId }?.let { entry ->
            TaskDetailDialog(entry = entry, onDismiss = { selectedRunId = null })
        }
    }
}

@Composable
private fun TaskMenuRow(
    entry: TaskEntry,
    onOpen: () -> Unit,
    onCancel: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val progress = entry.snapshot.progress

    Surface(
        onClick = onOpen,
        modifier = Modifier
            .fillMaxWidth()
            .hoverable(interactionSource),
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.task.title,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        progress.progressText(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val fraction = if (entry.status == TaskStatus.DONE) {
                    1f
                } else {
                    progress.fraction
                }

                if (fraction == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    entry.status.displayName(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (
                entry.task.cancellable &&
                hovered &&
                entry.status != TaskStatus.CANCELLING &&
                entry.status.isActive
            ) {
                Surface(
                    onClick = onCancel,
                    modifier = Modifier.size(26.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                ) {
                    Box(contentAlignment = Alignment.Center) { Text("×", fontSize = 18.sp) }
                }
            }
        }
    }
}

@Composable
private fun TaskDetailDialog(entry: TaskEntry, onDismiss: () -> Unit) {
    val progress = entry.snapshot.progress
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(entry.task.title) },
        text = {
            Column(
                modifier = Modifier.widthIn(min = 420.dp, max = 620.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                DetailRow("状态", entry.status.displayName())
                progress.stage?.let { DetailRow("阶段", it) }
                DetailRow("进度", progress.progressText())
                progress.currentItem?.let { DetailRow("当前文件", it) }
                DetailRow("创建时间", formatTime(entry.createdAt))
                entry.startedAt?.let { DetailRow("开始时间", formatTime(it)) }
                entry.finishedAt?.let { DetailRow("结束时间", formatTime(it)) }
                entry.snapshot.errorMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                }
                if (entry.snapshot.progressByPath.size > 1) {
                    HorizontalDivider()
                    entry.snapshot.progressByPath.values.forEach { childProgress ->
                        Text(
                            childProgress.progressText(),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
        dismissButton = {
            when {
                entry.task.cancellable &&
                    entry.status.isActive &&
                    entry.status != TaskStatus.CANCELLING -> {
                    TextButton(onClick = { ClientTaskManager.cancel(entry.runId) }) { Text("取消任务") }
                }

                entry.status.isTerminal -> {
                    TextButton(
                        onClick = {
                            ClientTaskManager.remove(entry.runId)
                            onDismiss()
                        }
                    ) { Text("移除") }
                }
            }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, modifier = Modifier.width(72.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun TaskCountBadge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(16.dp)
            .background(MaterialTheme.colorScheme.primary, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > 9) "9+" else count.toString(),
            color = MaterialTheme.colorScheme.onPrimary,
            fontSize = 9.sp,
            lineHeight = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

private fun TaskProgress.progressText(): String {
    val completed = completedUnits
    val total = totalUnits
    if (completed == null || total == null || total <= 0) return message
    val percent = ((completed.toDouble() / total) * 1000).roundToInt() / 10.0
    return "$completed/$total（$percent%）"
}

private fun TaskStatus.displayName(): String = when (this) {
    TaskStatus.QUEUED -> "排队中"
    TaskStatus.RUNNING -> "运行中"
    TaskStatus.CANCELLING -> "正在取消"
    TaskStatus.DONE -> "已完成"
    TaskStatus.FAILED -> "失败"
    TaskStatus.CANCELLED -> "已取消"
}

private fun formatTime(timestamp: Long): String = timeFormatter.format(Instant.ofEpochMilli(timestamp))

private val timeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    .withZone(ZoneId.systemDefault())

private val taskEntryComparator = compareBy<TaskEntry> {
    when (it.status) {
        TaskStatus.RUNNING, TaskStatus.CANCELLING -> 0
        TaskStatus.QUEUED -> 1
        else -> 2
    }
}.thenByDescending { it.createdAt }
