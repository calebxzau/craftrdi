package calebxzau.craftrdi.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calebxzau.craftrdi.client.app.AppIcons
import calebxzau.craftrdi.client.app.CodeFontFamily
import calebxzau.craftrdi.client.platform.ConsoleLogExporter
import calebxzau.craftrdi.client.play.ConsoleState
import calebxzau.craftrdi.client.play.ConsoleUiSnapshot
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@Composable
fun Console(
    state: ConsoleState,
    modifier: Modifier = Modifier,
) {
    val exporter = koinInject<ConsoleLogExporter>()
    val listState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var consoleSnapshot by remember(state) { mutableStateOf(state.uiSnapshot()) }
    var updateId by remember(state) { mutableStateOf(0L) }
    var previousRemovedLineCount by remember(state) {
        mutableStateOf(consoleSnapshot.removedLineCount)
    }
    var followTail by remember(state) { mutableStateOf(true) }
    var automaticScroll by remember(state) { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }

    LaunchedEffect(state) {
        state.revision.collect {
            withFrameNanos { }
            consoleSnapshot = state.uiSnapshot()
            updateId++
        }
    }

    val lines = consoleSnapshot.lines
    val currentLineCount by rememberUpdatedState(lines.size)
    LaunchedEffect(updateId, followTail) {
        if (followTail && lines.isNotEmpty()) {
            automaticScroll = true
            try {
                listState.scrollToItem(lines.lastIndex)
            } finally {
                automaticScroll = false
            }
        } else if (lines.isNotEmpty()) {
            val removedSinceLastUpdate = consoleSnapshot.removedLineCount - previousRemovedLineCount
            if (removedSinceLastUpdate > 0) {
                val adjustedIndex = listState.firstVisibleItemIndex - removedSinceLastUpdate.toInt()
                listState.scrollToItem(
                    index = adjustedIndex.coerceAtLeast(0),
                    scrollOffset = listState.firstVisibleItemScrollOffset,
                )
            }
        }
        previousRemovedLineCount = consoleSnapshot.removedLineCount
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling && !automaticScroll) {
                followTail = false
            } else if (!scrolling && listState.isAtBottom(currentLineCount)) {
                followTail = true
            }
        }
    }

    val colors = consoleColors()
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        SelectionContainer {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
            ) {
                items(lines) { line ->
                    Text(
                        text = if (line.isEmpty()) AnnotatedString(" ") else formatLine(line, colors),
                        color = colors.normal,
                        fontFamily = CodeFontFamily,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                    )
                }
            }
        }

        RVerticalScrollbar(
            listState = listState,
            modifier = Modifier.align(Alignment.CenterEnd),
        )

        Column(
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            CircleIconButton(
                icon = AppIcons.Download,
                label = "导出日志",
                size = 32.dp,
                showText = false,
                enabled = lines.isNotEmpty() && !exporting,
            ) {
                val exportedLines = state.snapshot()
                if (exportedLines.isEmpty()) return@CircleIconButton
                exporting = true
                scope.launch {
                    val result = exporter.export(exportedLines)
                    exporting = false
                    snackbarHostState.showSnackbar(
                        result.fold(
                            onSuccess = { "日志已导出到 $it" },
                            onFailure = { "日志导出失败：${it.message ?: "未知错误"}" },
                        )
                    )
                }
            }
            CircleIconButton(
                icon = AppIcons.AnglesDown,
                label = "回到底部",
                size = 32.dp,
                showText = false,
                enabled = lines.isNotEmpty(),
            ) {
                followTail = true
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
        )
    }
}

private fun LazyListState.isAtBottom(itemCount: Int): Boolean {
    if (itemCount == 0) return true
    val lastVisibleItem = layoutInfo.visibleItemsInfo.lastOrNull() ?: return false
    return lastVisibleItem.index == itemCount - 1 &&
        lastVisibleItem.offset + lastVisibleItem.size <= layoutInfo.viewportEndOffset
}

private data class ConsoleColors(
    val time: Color,
    val info: Color,
    val warning: Color,
    val error: Color,
    val normal: Color,
)

@Composable
private fun consoleColors(): ConsoleColors = ConsoleColors(
    time = MaterialTheme.colorScheme.primary,
    info = Color(0xFF2E7D32),
    warning = Color(0xFF9A6700),
    error = MaterialTheme.colorScheme.error,
    normal = MaterialTheme.colorScheme.onSurface,
)

private fun formatLine(line: String, colors: ConsoleColors): AnnotatedString = buildAnnotatedString {
    val leadingLevel = LEVEL_SECTION.find(line)
    if (leadingLevel != null) {
        appendLevelSection(line, leadingLevel, colors)
        return@buildAnnotatedString
    }

    val time = TIME_PREFIX.find(line)
    if (time == null) {
        withStyle(SpanStyle(color = messageColor(line, colors))) { append(line) }
        return@buildAnnotatedString
    }

    withStyle(SpanStyle(color = colors.time)) { append(time.value) }
    val remainder = line.substring(time.range.last + 1)
    val level = LEVEL_SECTION.find(remainder)
    if (level == null) {
        withStyle(SpanStyle(color = messageColor(remainder, colors))) { append(remainder) }
    } else {
        appendLevelSection(remainder, level, colors)
    }
}

private fun AnnotatedString.Builder.appendLevelSection(
    text: String,
    match: MatchResult,
    colors: ConsoleColors,
) {
    withStyle(SpanStyle(color = levelColor(match.groupValues[1], colors))) {
        append(match.value)
    }
    val remainder = text.substring(match.range.last + 1)
    withStyle(SpanStyle(color = messageColor(remainder, colors))) { append(remainder) }
}

private fun levelColor(level: String, colors: ConsoleColors): Color = when {
    level.equals("INFO", ignoreCase = true) -> colors.info
    level.equals("WARN", ignoreCase = true) ||
        level.equals("WARNING", ignoreCase = true) -> colors.warning
    level.equals("ERROR", ignoreCase = true) ||
        level.equals("SEVERE", ignoreCase = true) ||
        level.equals("FATAL", ignoreCase = true) -> colors.error
    else -> colors.normal
}

private fun messageColor(text: String, colors: ConsoleColors): Color = when {
    text.contains("ERROR", ignoreCase = true) ||
        text.contains("SEVERE", ignoreCase = true) ||
        text.contains("FATAL", ignoreCase = true) ||
        text.contains("Exception", ignoreCase = true) -> colors.error
    text.contains("WARN", ignoreCase = true) || text.contains("WARNING", ignoreCase = true) -> colors.warning
    else -> colors.normal
}

private val TIME_PREFIX = Regex("""^\[[^]]*]""")
private val LEVEL_SECTION = Regex(
    """^\s*\[[^]]*/(TRACE|DEBUG|INFO|WARN|WARNING|ERROR|SEVERE|FATAL)]""",
    RegexOption.IGNORE_CASE,
)
