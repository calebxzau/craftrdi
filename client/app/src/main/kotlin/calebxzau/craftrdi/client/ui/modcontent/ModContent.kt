package calebxzau.craftrdi.client.ui.modcontent

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.app.CodeFontFamily
import calebxzau.craftrdi.client.app.IconFontFamily
import calebxzau.craftrdi.client.ui.RVerticalScrollbar
import calebxzau.craftrdi.client.ui.SimpleTooltip
import calebxzau.craftrdi.client.ui.formatFileSize
import calebxzau.craftrdi.client.ui.rememberLocalFirstImage
import calebxzau.craftrdi.client.util.FlowRowV
import calebxzau.craftrdi.client.util.baseRoundCornerShape

enum class ModViewLayout { ICONS, LIST }

data class ModContentItem(
    val key: String,
    val name: String,
    val version: String? = null,
    val summary: String? = null,
    val size: Long? = null,
    val localIcon: ByteArray? = null,
    val remoteIconUrls: List<String> = emptyList(),
    val tooltip: String = name,
    val status: ModContentStatus? = null
)

data class ModContentStatus(
    val icon: String,
    val label: String,
    val tone: ModContentStatusTone,
    val targetVersion: String? = null
)

enum class ModContentStatusTone { PRIMARY, TERTIARY, ERROR, MUTED }

sealed interface ModContentSelection {
    data object None : ModContentSelection

    data class Highlight(
        val selectedKeys: Set<String>,
        val onToggle: (ModContentItem) -> Unit
    ) : ModContentSelection

    data class Checkboxes(
        val selectedKeys: Set<String>,
        val enabled: Boolean = true,
        val selectableKeys: Set<String>? = null,
        val onToggle: (ModContentItem) -> Unit
    ) : ModContentSelection
}

@Composable
fun ModContent(
    items: List<ModContentItem>,
    layout: ModViewLayout,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    emptyText: String = "没有内容",
    selection: ModContentSelection = ModContentSelection.None,
    onItemClick: ((ModContentItem) -> Unit)? = null
) {
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    when {
        loading -> Centered(modifier) { CircularProgressIndicator() }
        items.isEmpty() -> Centered(modifier) { Text(emptyText) }
        layout == ModViewLayout.LIST -> Box(modifier) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(items, key = ModContentItem::key) { item ->
                    ModListCard(item, selection, onItemClick)
                }
            }
            Box(Modifier.matchParentSize()) {
                RVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd))
            }
        }

        else -> Box(modifier) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(64.dp),
                state = gridState,
                modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                contentPadding = PaddingValues(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                gridItems(items, key = ModContentItem::key) { item ->
                    ModIconCard(item, selection, onItemClick)
                }
            }
            RVerticalScrollbar(gridState, Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun ModListCard(
    item: ModContentItem,
    selection: ModContentSelection,
    onItemClick: ((ModContentItem) -> Unit)?
) {
    SelectableModCard(
        selected = selection.isHighlighted(item.key),
        onClick = onItemClick?.let { click -> { click(item) } },
        onSelect = selection.highlightToggle(item),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (
                selection is ModContentSelection.Checkboxes &&
                (selection.selectableKeys == null || item.key in selection.selectableKeys)
            ) {
                Checkbox(
                    checked = item.key in selection.selectedKeys,
                    onCheckedChange = { selection.onToggle(item) },
                    enabled = selection.enabled
                )
            }
            ModIcon(item, 42)
            Column(Modifier.weight(1f)) {
                FlowRowV(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    item.version?.takeIf(String::isNotBlank)?.let {
                        Text(it, fontFamily = CodeFontFamily, style = MaterialTheme.typography.bodySmall)
                    }
                    item.status?.let { ModStatusText(it) }
                }
                item.summary?.takeIf(String::isNotBlank)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            item.size?.let { Text(formatFileSize(it), style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun ModIconCard(
    item: ModContentItem,
    selection: ModContentSelection,
    onItemClick: ((ModContentItem) -> Unit)?
) {
    SimpleTooltip(item.tooltip) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SelectableModCard(
                selected = selection.isHighlighted(item.key),
                onClick = onItemClick?.let { click -> { click(item) } },
                onSelect = selection.highlightToggle(item),
                modifier = Modifier.size(64.dp)
            ) {
                Surface(Modifier.fillMaxSize()) { ModIcon(item, 64) }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SelectableModCard(
    selected: Boolean,
    onClick: (() -> Unit)?,
    onSelect: (() -> Unit)?,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val glowColor = MaterialTheme.colorScheme.primary
    val cardModifier = modifier
        .then(
            if (selected) {
                Modifier.shadow(
                    elevation = 10.dp,
                    shape = baseRoundCornerShape,
                    clip = false,
                    ambientColor = glowColor,
                    spotColor = glowColor
                ).border(BorderStroke(1.dp, glowColor), baseRoundCornerShape)
            } else {
                Modifier
            }
        )
        .then(
            if (onSelect == null) {
                Modifier
            } else {
                Modifier.onPointerEvent(PointerEventType.Press) { event ->
                    if (event.buttons.isSecondaryPressed) {
                        onSelect()
                        event.changes.forEach { it.consume() }
                    }
                }
            }
        )
    if (onClick == null) {
        Card(modifier = cardModifier, shape = baseRoundCornerShape, content = content)
    } else {
        Card(onClick = onClick, modifier = cardModifier, shape = baseRoundCornerShape, content = content)
    }
}

@Composable
fun ModIcon(item: ModContentItem, size: Int) {
    val image = rememberLocalFirstImage(
        item.localIcon,
        item.remoteIconUrls
    )
    Surface(
        modifier = Modifier.size(size.dp),
        shape = baseRoundCornerShape,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        if (image == null) {
            Box(contentAlignment = Alignment.Center) {
                Text(item.name.firstOrNull()?.uppercase() ?: "?", fontWeight = FontWeight.Bold)
            }
        } else {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
fun ModStatusText(status: ModContentStatus) {
    val color = status.tone.color()
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(status.icon, color = color, fontFamily = IconFontFamily, style = MaterialTheme.typography.labelMedium)
        Text(status.label, color = color, style = MaterialTheme.typography.labelMedium)
        status.targetVersion?.let {
            Text("→ $it", color = color, fontFamily = CodeFontFamily, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun ModContentStatusTone.color(): Color = when (this) {
    ModContentStatusTone.PRIMARY -> MaterialTheme.colorScheme.primary
    ModContentStatusTone.TERTIARY -> MaterialTheme.colorScheme.tertiary
    ModContentStatusTone.ERROR -> MaterialTheme.colorScheme.error
    ModContentStatusTone.MUTED -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun ModContentSelection.isHighlighted(key: String): Boolean =
    this is ModContentSelection.Highlight && key in selectedKeys

private fun ModContentSelection.highlightToggle(item: ModContentItem): (() -> Unit)? =
    (this as? ModContentSelection.Highlight)?.let { selection -> { selection.onToggle(item) } }

fun String.withoutParenthesizedEnglishName(): String =
    replace(PARENTHESIZED_ENGLISH_NAME, "").trimEnd()

@Composable
private fun Centered(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier, contentAlignment = Alignment.Center) { content() }
}

private val PARENTHESIZED_ENGLISH_NAME = Regex("""\s*[（(][^()（）]*[A-Za-z][^()（）]*[)）]\s*$""")
