package calebxzau.craftrdi.client.screen.modpackinstall

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.modpack.ModpackInstallSource
import calebxzau.craftrdi.client.modpack.ModpackArchiveFormat
import calebxzau.craftrdi.client.modpack.ModpackArchiveFile
import calebxzau.craftrdi.client.modpack.ModpackArchiveEmbeddedMod
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.ContentBody
import calebxzau.craftrdi.client.ui.RVerticalScrollbar
import calebxzau.craftrdi.client.ui.ScreenContentSize
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.ui.SimpleTooltip
import calebxzau.craftrdi.client.ui.TitleRow
import calebxzau.craftrdi.client.ui.formatFileSize
import calebxzau.craftrdi.client.ui.modcontent.ModContent
import calebxzau.craftrdi.client.ui.modcontent.ModContentItem
import calebxzau.craftrdi.client.ui.modcontent.ModContentSelection
import calebxzau.craftrdi.client.ui.modcontent.ModContentStatus
import calebxzau.craftrdi.client.ui.modcontent.ModContentStatusTone
import calebxzau.craftrdi.client.ui.modcontent.ModViewLayout
import calebxzau.craftrdi.client.ui.modcontent.withoutParenthesizedEnglishName
import calebxzau.craftrdi.client.platform.selectModpackArchive
import calebxzau.craftrdi.client.util.FlowRowV
import calebxzau.craftrdi.client.util.loadImageBitmap
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel

@Serializable
data object ModpackInstallRoute

@Composable
fun ModpackInstallScreen(
    onBack: () -> Unit,
    viewModel: ModpackInstallViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsState()
    val expandedGameDirectories = remember { mutableStateMapOf<String, Boolean>() }
    val snackbarHostState = remember { SnackbarHostState() }
    val candidateListState = rememberLazyListState()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                ModpackInstallEvent.CreateStarted -> {
                    snackbarHostState.showSnackbar("已开始创建整合包 在任务列表查看进度")
                }
                ModpackInstallEvent.ImportStarted -> {
                    snackbarHostState.showSnackbar("已开始导入整合包 在任务列表查看进度")
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        val editor = state.editor
        if (editor == null) {
            ScreenContentSurface(size = ScreenContentSize.LARGE) {
                TitleRow(title = "导入/安装整合包", onBack = onBack)
                ContentBody(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    val groups = state.candidates
                        .groupBy { it.mcInstallationPath.toString() }
                        .entries
                        .sortedBy { it.key.lowercase() }
                    Box(Modifier.fillMaxSize().padding(24.dp)) {
                        LazyColumn(
                            state = candidateListState,
                            modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            item(key = "s1"){
                                Text("选择一种安装方式")
                            }
                            item(key = "choose-pack"){
                                FlowRowV(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text("\uDB81\uDF34 整合包的安装包")
                                    CircleIconButton("\uEAEF","选取..."){
                                        selectModpackArchive()?.let(viewModel::openArchive)
                                    }
                                    if (state.archiveLoading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                }
                            }
                            item(key = "create-versions") {
                                FlowRowV(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text("\uDB81\uDF34 创建原版MC整合包")
                                    McVersion.entries.filter(McVersion::enabled).sortedBy(McVersion::mcVer).forEach { mcVersion ->
                                        mcVersion.loaderVersions.keys.forEach { loader ->
                                            CandidateCard(
                                                name = mcVersion.name,
                                                mcVersion = mcVersion,
                                                tooltip = mcVersion.mcVer,
                                                onInstall = { viewModel.openCreate(mcVersion, loader) }
                                            )
                                        }
                                    }
                                }
                            }
                            item(key = "import-hint") {
                                Text("\uDB81\uDF34 导入电脑里之前装过的包")
                            }
                            when {
                                state.scanning -> item(key = "scanning") {
                                    CenterMessage { CircularProgressIndicator() }
                                }
                                state.scanError == null && state.candidates.isEmpty() -> item(key = "no-candidates") {
                                    CenterMessage { Text("之前没有装过包") }
                                }
                            }
                            groups.forEach { (gameDirectory, candidates) ->
                                val expanded = expandedGameDirectories[gameDirectory] ?: true
                                item(key = "game-directory:$gameDirectory") {
                                    GameDirectoryHeader(
                                        path = gameDirectory,
                                        candidateCount = candidates.size,
                                        expanded = expanded,
                                        onToggle = {
                                            expandedGameDirectories[gameDirectory] = !expanded
                                        }
                                    )
                                }
                                if (expanded) {
                                    item(key = "versions:$gameDirectory") {
                                        FlowRowV(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            candidates.forEach { candidate ->
                                                CandidateCard(
                                                    name = candidate.name,
                                                    mcVersion = candidate.mcVersion,
                                                    tooltip = "${candidate.mcVersion.mcVer}/${candidate.loader} 点击导入",
                                                    onInstall = { viewModel.openInstall(candidate) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        RVerticalScrollbar(
                            listState = candidateListState,
                            modifier = Modifier.align(Alignment.CenterEnd)
                        )
                    }
                }
            }
        } else {
            ModpackInstallEditorScreen(
                state = editor,
                onNameChange = viewModel::updateName,
                onCommentChange = viewModel::updateComment,
                onIconUrlChange = viewModel::updateIconUrl,
                onToggleOptionalFile = viewModel::toggleOptionalFile,
                onSelectAllOptionalFiles = viewModel::selectAllOptionalFiles,
                onBack = viewModel::closeEditor,
                onConfirm = viewModel::submitInstall
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        )
    }

    (state.editor?.error ?: state.archiveError ?: state.scanError)?.let { error ->
        ErrorDialog(error = error, onDismiss = viewModel::dismissError)
    }
}

@Composable
private fun GameDirectoryHeader(
    path: String,
    candidateCount: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Card(onClick = onToggle, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (expanded) "\uF103" else "\uEB70", style = MaterialTheme.typography.titleMedium)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "$candidateCount 个包 · $path",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CandidateCard(
    name: String,
    mcVersion: McVersion,
    tooltip: String,
    onInstall: () -> Unit
) {
    val versionIcon = remember(mcVersion) { loadImageBitmap(mcVersion.icon) }
    SimpleTooltip(tooltip) {
        Card(
            onClick = onInstall,
            modifier = Modifier.widthIn(max = 260.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    bitmap = versionIcon,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BoxScope.ModpackInstallEditorScreen(
    state: ModpackInstallEditorState,
    onNameChange: (String) -> Unit,
    onCommentChange: (String) -> Unit,
    onIconUrlChange: (String) -> Unit,
    onToggleOptionalFile: (String) -> Unit,
    onSelectAllOptionalFiles: (Boolean) -> Unit,
    onBack: () -> Unit,
    onConfirm: () -> Unit
) {
    val creating = state.source == ModpackInstallSource.Empty
    val archive = state.source as? ModpackInstallSource.Archive
    ScreenContentSurface(size = ScreenContentSize.LARGE) {
        TitleRow(if (creating) "创建整合包" else "导入整合包", onBack){
            Text("${state.mcVersion} ${state.loader} ")
            Button(onClick = onConfirm, enabled = !state.submitting) {
                if (state.submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp).padding(end = 4.dp),
                        strokeWidth = 2.dp
                    )
                }
                Text(if (state.submitting) "验证中" else if (creating) "创建" else "导入")
            }
        }
        ContentBody(
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FlowRowV {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = onNameChange,
                    label = { Text("名称") },
                    singleLine = true,
                    enabled = !state.submitting,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = state.comment,
                    onValueChange = onCommentChange,
                    label = { Text("备注 可选") },
                    singleLine = true,
                    enabled = !state.submitting,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = state.iconUrl,
                    onValueChange = onIconUrlChange,
                    label = { Text("图标链接 可选") },
                    singleLine = true,
                    enabled = !state.submitting,
                    modifier = Modifier.weight(1f)
                )
            }

            archive?.let { source ->
                val preview = source.preview
                val optionalKeys = preview.optionalFiles.mapTo(linkedSetOf(), ModpackArchiveFile::key)
                val modItems = preview.files.map(ModpackArchiveFile::toContentItem) +
                    preview.embeddedMods.map(ModpackArchiveEmbeddedMod::toContentItem)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "模组${modItems.size}个 · ${formatFileSize(preview.files.sumOf { it.size } + preview.embeddedMods.sumOf { it.size })}",
                        modifier = Modifier.weight(1f)
                    )
                    if (preview.optionalFiles.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                onSelectAllOptionalFiles(
                                    source.selectedOptionalFiles.size != preview.optionalFiles.size
                                )
                            }
                        ) {
                            Text(if (source.selectedOptionalFiles.size == preview.optionalFiles.size) "全不选" else "全选")
                        }
                    }
                }
                ModContent(
                    items = modItems,
                    layout = ModViewLayout.LIST,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    selection = ModContentSelection.Checkboxes(
                        selectedKeys = source.selectedOptionalFiles,
                        enabled = !state.submitting,
                        selectableKeys = optionalKeys,
                        onToggle = { onToggleOptionalFile(it.key) }
                    )
                )
            }
        }
    }
}

private fun ModpackArchiveFile.toContentItem() = ModContentItem(
    key = key,
    name = displayName.withoutParenthesizedEnglishName(),
    summary = summary,
    size = size,
    remoteIconUrls = iconUrls,
    tooltip = targetPath,
    status = ModContentStatus(
        icon = if (required) "\uF00C" else "\uF0C8",
        label = if (required) "必需" else "可选",
        tone = if (required) ModContentStatusTone.PRIMARY else ModContentStatusTone.TERTIARY
    )
)

private fun ModpackArchiveEmbeddedMod.toContentItem() = ModContentItem(
    key = key,
    name = displayName.withoutParenthesizedEnglishName(),
    summary = summary,
    size = size,
    remoteIconUrls = iconUrls,
    tooltip = targetPath,
    status = ModContentStatus(
        icon = "\uF00C",
        label = "内置 · 必需",
        tone = ModContentStatusTone.PRIMARY
    )
)

@Composable
private fun ErrorDialog(error: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发生错误") },
        text = { Text(error) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } }
    )
}

@Composable
private fun CenterMessage(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { content() }
}
