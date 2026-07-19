package calebxzau.craftrdi.client.screen.mods

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import calebxzau.craftrdi.client.modcatalog.ModFile
import calebxzau.craftrdi.client.modcatalog.ModSearchSort
import calebxzau.craftrdi.client.modcatalog.ReleaseChannel
import calebxzau.craftrdi.client.modcatalog.UnifiedModProject
import calebxzau.craftrdi.client.modpack.ManagedModFile
import calebxzau.craftrdi.client.modpack.ModImportPlan
import calebxzau.craftrdi.client.modpack.ModImportStatus
import calebxzau.craftrdi.client.platform.ExternalBrowser
import calebxzau.craftrdi.client.platform.ModJarDropTarget
import calebxzau.craftrdi.client.platform.selectModJarFiles
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.RVerticalScrollbar
import calebxzau.craftrdi.client.ui.ScreenContentSize
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.ui.SearchField
import calebxzau.craftrdi.client.ui.SimpleTooltip
import calebxzau.craftrdi.client.ui.TitleRow
import calebxzau.craftrdi.client.ui.TitleTabBar
import calebxzau.craftrdi.client.ui.TitleTabItem
import calebxzau.craftrdi.client.ui.formatFileSize
import calebxzau.craftrdi.client.ui.rememberLocalFirstImage
import calebxzau.craftrdi.client.ui.rememberRemoteImage
import calebxzau.craftrdi.client.util.FlowRowV
import calebxzau.craftrdi.client.util.baseRoundCornerShape
import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.collect
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import java.nio.file.Path
import java.util.UUID

@Serializable
data class ModpackModRoute(val modpackId: String)

@Composable
fun ModpackModScreen(
    modpackId: String,
    onBack: () -> Unit,
    viewModel: ModpackModViewModel = koinViewModel(
        parameters = { parametersOf(UUID.fromString(modpackId)) }
    )
) {
    val state by viewModel.state.collectAsState()
    val browser = koinInject<ExternalBrowser>()
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDisable by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var taskAdded by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                ModpackModEvent.TaskAdded -> taskAdded = true
                is ModpackModEvent.Message -> snackbar.showSnackbar(event.text)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        ScreenContentSurface(size = ScreenContentSize.LARGE) {
            TitleRow("模组管理 · ${state.modpack?.name.orEmpty()}", onBack) {
                TitleTabBar(MOD_TABS, state.selectedTab, onSelect = viewModel::selectTab)
            }
            if (state.running) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Text("整合包正在运行，只能查看和搜索Mod。", Modifier.padding(10.dp))
                }
            } else if (state.taskActive) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Text(state.taskProgress ?: "Mod任务进行中", Modifier.padding(10.dp))
                }
            } else if (state.partialOnlineData) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    Text("部分在线数据暂时不可用，结果可能不完整。", Modifier.padding(10.dp))
                }
            }
            when (state.selectedTab) {
                ModPageTab.MANAGE -> ManageMods(
                    state = state,
                    viewModel = viewModel,
                    onDelete = { confirmDelete = true },
                    onDisable = { confirmDisable = true },
                    onImport = { showImport = true }
                )

                ModPageTab.DOWNLOAD -> DownloadMods(state, viewModel)
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp))
        state.detailFileName?.let { name ->
            state.files.firstOrNull { it.local.fileName == name }?.let { file ->
                LocalModDetails(
                    file = file,
                    canModify = state.canModify,
                    onClose = viewModel::closeLocalDetails,
                    onOpenProject = { file.project?.let(viewModel::openProject) },
                    onToggle = {
                        viewModel.selectOnly(file.local.fileName)
                        if (file.local.enabled) confirmDisable = true else viewModel.setSelectedEnabled(true)
                    },
                    onDelete = {
                        viewModel.selectOnly(file.local.fileName)
                        confirmDelete = true
                    },
                    onUpdate = {
                        viewModel.selectOnly(file.local.fileName)
                        viewModel.updateSelected()
                    }
                )
            }
        }
        state.selectedProject?.let { project ->
            ProjectDetailsPanel(
                project = project,
                versions = state.selectedVersions,
                loading = state.detailLoading,
                canModify = state.canModify,
                channels = state.selectedChannels,
                installedRefs = state.files.mapNotNullTo(hashSetOf()) { it.installedFile?.ref },
                installedProjectFile = state.files.firstOrNull { local ->
                    val ref = local.installedFile?.project
                    local.project?.identityKey == project.identityKey ||
                            ref != null && project.projects.any { it.ref == ref }
                }?.installedFile,
                onChannel = viewModel::setChannel,
                onBack = viewModel::closeProject,
                onInstall = viewModel::prepareInstall,
                onOpenPage = { browser.open(project.projectUrl) }
            )
        }
    }

    if (confirmDelete) {
        val selectedCount = state.selectedFileNames.size
        val dependents = viewModel.dependentsOfSelected()
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("永久删除Mod") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("将永久删除${selectedCount}个JAR文件。此操作无法在启动器内恢复，并可能导致整合包损坏。")
                    if (dependents.isNotEmpty()) {
                        Text(
                            "以下已启用Mod依赖所选文件：${dependents.joinToString { it.displayName }}。依赖检查不包含未识别Mod。",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = state.canModify,
                    onClick = {
                        confirmDelete = false
                        viewModel.deleteSelected()
                    }
                ) { Text("仍然删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } }
        )
    }

    if (confirmDisable) {
        val dependents = viewModel.dependentsOfSelected()
        AlertDialog(
            onDismissRequest = { confirmDisable = false },
            title = { Text("停用Mod") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("将停用${state.selectedFileNames.size}个Mod。")
                    if (dependents.isNotEmpty()) {
                        Text(
                            "以下已启用Mod依赖所选文件：${dependents.joinToString { it.displayName }}。仍然停用可能导致游戏无法启动。",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = state.canModify,
                    onClick = {
                        confirmDisable = false
                        viewModel.setSelectedEnabled(false)
                    }
                ) { Text(if (dependents.isEmpty()) "停用" else "仍然停用") }
            },
            dismissButton = { TextButton(onClick = { confirmDisable = false }) { Text("取消") } }
        )
    }

    if (showImport) {
        ImportModsDialog(
            canModify = state.canModify,
            onDismiss = { showImport = false },
            onFiles = { files ->
                showImport = false
                viewModel.prepareImport(files)
            }
        )
    }

    state.importPlan?.let { plan ->
        ImportPlanDialog(
            plan = plan,
            canModify = state.canModify,
            selectedOptional = state.selectedOptional,
            onOptional = viewModel::toggleOptional,
            onDismiss = viewModel::dismissImportPlan,
            onConfirm = viewModel::confirmImport
        )
    }

    state.installPlans.takeIf { it.isNotEmpty() }?.let { plans ->
        InstallPlanDialog(
            plans = plans,
            canModify = state.canModify,
            selectedOptional = state.selectedOptional,
            onOptional = viewModel::toggleOptional,
            onDismiss = viewModel::dismissInstallPlan,
            onConfirm = viewModel::confirmInstall
        )
    }

    if (taskAdded) {
        AlertDialog(
            onDismissRequest = { taskAdded = false },
            title = { Text("任务已添加") },
            text = { Text("可以在窗口顶部的任务列表查看进度或取消任务。") },
            confirmButton = { TextButton(onClick = { taskAdded = false }) { Text("知道了") } }
        )
    }
}

@Composable
private fun ManageMods(
    state: ModpackModState,
    viewModel: ModpackModViewModel,
    onDelete: () -> Unit,
    onDisable: () -> Unit,
    onImport: () -> Unit
) {
    val listState = rememberLazyListState()
    val iconGridState = rememberLazyGridState()
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SearchField(
                value = state.localQuery,
                onValueChange = viewModel::setLocalQuery,
                placeholder = "模组名",
                onSearch = null,
                modifier = Modifier.weight(1f)
            )
            StatusFilterMenu(state.statusFilter, viewModel::setStatusFilter)
            EnumMenu("排序：${state.localSort.label()}", LocalModSort.entries, LocalModSort::label) {
                viewModel.setLocalSort(it)
            }
            LayoutButton("\uF00A", "仅图标", state.layout == ModViewLayout.ICONS) {
                viewModel.setLayout(ModViewLayout.ICONS)
            }
            LayoutButton("\uF03A", "列表", state.layout == ModViewLayout.LIST) {
                viewModel.setLayout(ModViewLayout.LIST)
            }
            CircleIconButton("\uF021", "刷新", showText = false, onClick = viewModel::refresh)
            CircleIconButton(
                "\uF093",
                "导入本地JAR",
                enabled = state.canModify,
                showText = false,
                onClick = onImport
            )
        }


        FlowRowV(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Checkbox(
                checked = state.visibleFiles.isNotEmpty() &&
                        state.visibleFiles.all { it.local.fileName in state.selectedFileNames },
                onCheckedChange = viewModel::selectAllVisible
            )
            Text("${state.visibleFiles.size}个Mod")
            if (state.onlineRefreshing) {
                CircularProgressIndicator(Modifier.padding(start = 10.dp).size(18.dp), strokeWidth = 2.dp)
                Text("获取更新中", Modifier.padding(start = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            Text("已选择${state.selectedFileNames.size}个")
            if (state.selectedFileNames.isNotEmpty()) {
                CircleIconButton(
                    "\uDB81\uDC0A",
                    "启用",
                    bgColor = MaterialTheme.colorScheme.primary,
                    iconColor = MaterialTheme.colorScheme.onPrimary,
                    enabled = state.canModify,
                    showText = false,
                ) { viewModel.setSelectedEnabled(true) }
                CircleIconButton(
                    "\uDB80\uDFE4",
                    "停用",
                    bgColor = MaterialTheme.colorScheme.tertiary,
                    iconColor = MaterialTheme.colorScheme.onTertiary,
                    showText = false,
                    enabled = state.canModify
                ) { onDisable() }
                CircleIconButton(
                    "\uF102",
                    "更新",
                    bgColor = MaterialTheme.colorScheme.secondary,
                    iconColor = MaterialTheme.colorScheme.onSecondary,
                    showText = false,
                    enabled = state.canModify
                ) { viewModel.updateSelected() }
                CircleIconButton(
                    "\uF1F8",
                    "删除",
                    bgColor = MaterialTheme.colorScheme.error,
                    iconColor = MaterialTheme.colorScheme.onError,
                    showText = false,
                    enabled = state.canModify
                ) { onDelete() }
                TextButton(onClick = { viewModel.selectAllVisible(false) }) { Text("取消选择") }
            }


        }

        when {
            state.localLoading -> Centered { CircularProgressIndicator() }
            state.visibleFiles.isEmpty() -> Centered { Text("没有符合条件的Mod") }
            state.layout == ModViewLayout.LIST -> Box(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(state.visibleFiles, key = { it.local.fileName }) { file ->
                        ModListRow(file, file.local.fileName in state.selectedFileNames, viewModel)
                    }
                }
                Box(Modifier.matchParentSize()) {
                    RVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd))
                }
            }

            else -> Box(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    GridCells.Adaptive(64.dp),
                    state = iconGridState,
                    modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                    contentPadding = PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    gridItems(state.visibleFiles, key = { it.local.fileName }) { file ->
                        ModIconItem(file, file.local.fileName in state.selectedFileNames, viewModel)
                    }
                }
                RVerticalScrollbar(iconGridState, Modifier.align(Alignment.CenterEnd))
            }
        }
    }
}

@Composable
private fun ModListRow(file: ManagedModFile, selected: Boolean, viewModel: ModpackModViewModel) {
    SelectableModCard(
        selected = selected,
        onClick = { viewModel.openLocalDetails(file.local.fileName) },
        onSelect = { viewModel.toggleSelected(file.local.fileName, !selected) },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModIcon(file, 42)
            Column(Modifier.weight(1f)) {
                FlowRowV (
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        file.displayName.withoutParenthesizedEnglishName(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(file.version.orEmpty(), fontFamily = CodeFontFamily, style = MaterialTheme.typography.bodySmall)
                    StatusText(file)
                }
                Text(
                    "${file.cachedSummary}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(formatFileSize(file.local.size), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ModIconItem(file: ManagedModFile, selected: Boolean, viewModel: ModpackModViewModel) {
    SimpleTooltip("${file.displayName}\n${file.local.fileName}") {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            SelectableModCard(
                selected = selected,
                onClick = { viewModel.openLocalDetails(file.local.fileName) },
                onSelect = { viewModel.toggleSelected(file.local.fileName, !selected) },
                modifier = Modifier.size(64.dp)
            ) {
                Surface(
                    Modifier.fillMaxSize(),

                    ) {
                    ModIcon(file, 64)
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun SelectableModCard(
    selected: Boolean,
    onClick: () -> Unit,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val glowColor = MaterialTheme.colorScheme.primary
    Card(
        onClick = onClick,
        modifier = modifier
            .then(
                if (selected) {
                    Modifier.shadow(
                        elevation = 10.dp,
                        shape = baseRoundCornerShape,
                        clip = false,
                        ambientColor = glowColor,
                        spotColor = glowColor
                    ).border(
                        BorderStroke(1.dp, glowColor),
                        shape = baseRoundCornerShape
                    )
                } else {
                    Modifier
                }
            )
            .onPointerEvent(PointerEventType.Press) { event ->
                if (event.buttons.isSecondaryPressed) {
                    onSelect()
                    event.changes.forEach { it.consume() }
                }
            },
        shape = baseRoundCornerShape,
        content = content
    )
}

@Composable
private fun ModIcon(file: ManagedModFile, size: Int) {
    val image = rememberLocalFirstImage(
        file.local.metadata.iconBytes,
        file.project?.iconUrl ?: file.cachedIconUrl
    )
    Surface(
        modifier = Modifier.size(size.dp),
        shape = baseRoundCornerShape,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        if (image == null) {
            Box(contentAlignment = Alignment.Center) {
                Text(file.displayName.firstOrNull()?.uppercase() ?: "?", fontWeight = FontWeight.Bold)
            }
        } else {
            Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun StatusText(file: ManagedModFile) {
    val status = file.statusPresentation()
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            status.icon,
            color = status.color,
            fontFamily = IconFontFamily,
            style = MaterialTheme.typography.labelMedium
        )
        Text(status.label, color = status.color, style = MaterialTheme.typography.labelMedium)
        status.targetVersion?.let { version ->
            Text(
                "→ $version",
                color = status.color,
                fontFamily = CodeFontFamily,
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

@Composable
private fun ManagedModFile.statusPresentation(): ModStatusPresentation {
    val primary = MaterialTheme.colorScheme.primary
    val unknown = MaterialTheme.colorScheme.tertiary
    val fmlModType = local.metadata.fmlModType
    return when {
        !valid -> ModStatusPresentation(
            filter = ModStatusFilter.UNKNOWN,
            label = "无法识别JAR",
            color = MaterialTheme.colorScheme.error
        )
        local.duplicateModIds.isNotEmpty() -> ModStatusPresentation(
            filter = ModStatusFilter.UNKNOWN,
            label = "Mod ID冲突",
            icon = "\uDB81\uDF87",
            color = MaterialTheme.colorScheme.error
        )
        updateAvailable -> ModStatusPresentation(
            filter = ModStatusFilter.UPDATE,
            targetVersion = latestVersionLabel,
            color = primary
        )
        downgradeAvailable -> ModStatusPresentation(
            filter = ModStatusFilter.UPDATE,
            label = "高于最新稳定版",
            color = unknown
        )
        !local.enabled -> ModStatusPresentation(
            filter = ModStatusFilter.DISABLED,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        fmlModType != null -> ModStatusPresentation(
            filter = ModStatusFilter.ENABLED,
            label = fmlModType.statusLabel(),
            color = primary
        )
        installedFile == null -> ModStatusPresentation(
            filter = ModStatusFilter.UNKNOWN,
            color = unknown
        )
        else -> ModStatusPresentation(
            filter = ModStatusFilter.ENABLED,
            color = primary
        )
    }
}

private data class ModStatusPresentation(
    val filter: ModStatusFilter,
    val color: Color,
    val label: String = filter.label(),
    val icon: String = filter.icon(),
    val targetVersion: String? = null
)

private fun String.statusLabel(): String = when (this) {
    "LIBRARY" -> "库"
    "GAMELIBRARY" -> "游戏库"
    "LANGPROVIDER" -> "代码库提供"
    "MOD" -> "Mod组件"
    else -> "FML组件"
}

private fun String.withoutParenthesizedEnglishName(): String =
    replace(PARENTHESIZED_ENGLISH_NAME, "").trimEnd()

@Composable
private fun DownloadMods(state: ModpackModState, viewModel: ModpackModViewModel) {
    val gridState = rememberLazyGridState()
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SearchField(
                value = state.downloadQuery,
                onValueChange = viewModel::setDownloadQuery,
                placeholder = "搜索Mod；留空显示热门内容",
                onSearch = { viewModel.search(true) },
                modifier = Modifier.weight(1f),
                loading = state.projectLoading
            )
            EnumMenu("排序：${state.downloadSort.label()}", ModSearchSort.entries, ModSearchSort::label) {
                viewModel.setDownloadSort(it)
            }
        }
        when {
            state.projectLoading && state.projects.isEmpty() -> Centered { CircularProgressIndicator() }
            state.projects.isEmpty() -> Centered { Text(state.errorMessage ?: "没有找到兼容Mod") }
            else -> Box(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    GridCells.Adaptive(280.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                    contentPadding = PaddingValues(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    gridItems(state.projects, key = UnifiedModProject::identityKey) { project ->
                        val installed = state.files.firstOrNull { local ->
                            val ref = local.installedFile?.project
                            local.project?.identityKey == project.identityKey ||
                                    ref != null && project.projects.any { it.ref == ref }
                        }
                        DownloadProjectCard(
                            project = project,
                            installed = installed,
                            canModify = state.canModify,
                            onOpen = { viewModel.openProject(project) },
                            onAction = {
                                when {
                                    installed == null -> viewModel.quickInstall(project)
                                    !installed.local.enabled -> viewModel.setFileEnabled(installed, true)
                                    installed.updateAvailable -> installed.latestFile?.let(viewModel::prepareInstall)
                                    installed.downgradeAvailable -> viewModel.openProject(project)
                                }
                            }
                        )
                    }
                    if (state.hasMoreProjects) {
                        item {
                            OutlinedButton(
                                onClick = viewModel::loadMore,
                                enabled = !state.projectLoading,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (state.projectLoading) "加载中" else "加载更多") }
                        }
                    }
                }
                RVerticalScrollbar(gridState, Modifier.align(Alignment.CenterEnd))
            }
        }
    }
}

@Composable
private fun DownloadProjectCard(
    project: UnifiedModProject,
    installed: ManagedModFile?,
    canModify: Boolean,
    onOpen: () -> Unit,
    onAction: () -> Unit
) {
    val image = rememberRemoteImage(project.iconUrl)
    Card(onClick = onOpen) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                Modifier.size(64.dp),
                shape = baseRoundCornerShape,
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                if (image == null) Box(contentAlignment = Alignment.Center) {
                    Text(project.name.firstOrNull()?.uppercase() ?: "M", fontWeight = FontWeight.Bold)
                } else Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(project.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(project.summary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("下载${formatCount(project.downloadCount)}次", style = MaterialTheme.typography.bodySmall)
                    val action = when {
                        installed == null -> "安装"
                        !installed.local.enabled -> "重新启用"
                        installed.updateAvailable -> "更新"
                        installed.downgradeAvailable -> "选择降级"
                        else -> null
                    }
                    if (action == null) {
                        Text("已安装", color = MaterialTheme.colorScheme.primary)
                    } else {
                        Button(onClick = onAction, enabled = canModify) { Text(action) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalModDetails(
    file: ManagedModFile,
    canModify: Boolean,
    onClose: () -> Unit,
    onOpenProject: () -> Unit,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
    onUpdate: () -> Unit
) {
    DetailsSurface {
        TitleRow(file.displayName, onClose)
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ModIcon(file, 72)
                Column(Modifier.weight(1f)) {
                    file.project?.preferred?.name
                        ?.takeIf { it != file.displayName }
                        ?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(file.local.fileName)
                    Text(file.version ?: "未知版本", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    StatusText(file)
                }
            }
            Text(file.project?.summary ?: file.cachedSummary ?: "暂无简介")
            HorizontalDivider()
            Text("声明的Mod", fontWeight = FontWeight.SemiBold)
            file.local.metadata.mods.forEach { mod -> Text("${mod.name} · ${mod.id} · ${mod.version.orEmpty()}") }
            file.local.metadata.fmlModType?.let { Text("FML类型：$it") }
            file.local.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (file.local.duplicateModIds.isNotEmpty()) {
                Text("重复Mod ID：${file.local.duplicateModIds.joinToString()}", color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (file.project != null) OutlinedButton(onClick = onOpenProject) { Text("项目详情") }
                if (file.updateAvailable) Button(onClick = onUpdate, enabled = canModify) { Text("更新") }
                OutlinedButton(onClick = onToggle, enabled = canModify && (file.valid || file.local.enabled)) {
                    Text(if (file.local.enabled) "停用" else "启用")
                }
                TextButton(onClick = onDelete, enabled = canModify) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun ProjectDetailsPanel(
    project: UnifiedModProject,
    versions: List<ModFile>,
    loading: Boolean,
    canModify: Boolean,
    channels: Set<ReleaseChannel>,
    installedRefs: Set<calebxzau.craftrdi.client.modcatalog.ModFileRef>,
    installedProjectFile: ModFile?,
    onChannel: (ReleaseChannel, Boolean) -> Unit,
    onBack: () -> Unit,
    onInstall: (ModFile) -> Unit,
    onOpenPage: () -> Unit
) {
    val listState = rememberLazyListState()
    DetailsSurface {
        TitleRow(project.name, onBack) {
            OutlinedButton(onClick = onOpenPage) { Text("打开项目网页") }
        }
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            project.preferred.name
                .takeIf { it != project.name }
                ?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(project.summary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReleaseChannel.entries.forEach { channel ->
                    FilterChip(
                        selected = channel in channels,
                        onClick = { onChannel(channel, channel !in channels) },
                        label = { Text(channel.label()) }
                    )
                }
            }
            Text("兼容版本", fontWeight = FontWeight.SemiBold)
            when {
                loading -> Centered { CircularProgressIndicator() }
                versions.isEmpty() -> Text("没有符合当前版本和Loader的文件")
                else -> Box(Modifier.fillMaxWidth().weight(1f)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(versions, key = { it.ref.toString() }) { file ->
                            val installed = file.ref in installedRefs
                            val action = when {
                                installed -> "已安装"
                                installedProjectFile == null -> "安装"
                                file.publishedAt.isAfter(installedProjectFile.publishedAt) -> "更新"
                                else -> "降级"
                            }
                            Card(onClick = { onInstall(file) }, enabled = canModify && !installed) {
                                Row(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(file.displayName, fontWeight = FontWeight.SemiBold)
                                        Text(file.fileName, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(file.releaseChannel.label())
                                    Text(formatFileSize(file.fileSize))
                                    Text(action, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    RVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd))
                }
            }
        }
    }
}

@Composable
private fun InstallPlanDialog(
    plans: List<calebxzau.craftrdi.client.modpack.ModInstallPlan>,
    canModify: Boolean,
    selectedOptional: Set<calebxzau.craftrdi.client.modcatalog.ModFileRef>,
    onOptional: (calebxzau.craftrdi.client.modcatalog.ModFileRef, Boolean) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit
) {
    val required = plans.flatMap { it.required }.distinctBy { it.ref }
    val optional = plans.flatMap { it.optional }.distinctBy { it.ref }
    val tools = plans.flatMap { it.tools }.distinctBy { it.ref }
    val conflicts = plans.flatMap { it.conflicts }.distinctBy { it.local.fileName }
    val reenableDependencies = plans.flatMap { it.reenableDependencies }.distinctBy { it.local.fileName }
    val replacements = plans.flatMap { it.replacements }.distinctBy { it.local.fileName }
    val installable = plans.all { it.installable }
    var disableConflicts by remember(plans) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (plans.size == 1) "确认安装${plans.single().target.displayName}"
                else "确认更新${plans.size}个Mod"
            )
        },
        text = {
            Box(Modifier.fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (required.isNotEmpty()) {
                        item { Text("将自动安装的必需依赖", fontWeight = FontWeight.SemiBold) }
                        items(required) { Text("• ${it.displayName}") }
                    }
                    if (reenableDependencies.isNotEmpty()) {
                        item {
                            Text("将重新启用：${reenableDependencies.joinToString { it.displayName }}")
                        }
                    }
                    if (optional.isNotEmpty()) {
                        item { Text("可选依赖", fontWeight = FontWeight.SemiBold) }
                        items(optional) { file ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(file.ref in selectedOptional, { onOptional(file.ref, it) })
                                Text(file.displayName)
                            }
                        }
                    }
                    if (tools.isNotEmpty()) {
                        item { Text("工具依赖（仅提示，不自动安装）", fontWeight = FontWeight.SemiBold) }
                        items(tools) { Text("• ${it.displayName}") }
                    }
                    if (conflicts.isNotEmpty()) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(disableConflicts, { disableConflicts = it })
                                Text("停用冲突Mod后继续：${conflicts.joinToString { it.displayName }}")
                            }
                        }
                    }
                    if (replacements.isNotEmpty()) {
                        item { Text("将替换：${replacements.joinToString { it.displayName }}") }
                    }
                    if (!installable) {
                        item { Text("存在无法解析的必需依赖，不能安装。", color = MaterialTheme.colorScheme.error) }
                    }
                }
                Box(Modifier.matchParentSize()) {
                    RVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(disableConflicts) },
                enabled = canModify && installable && (conflicts.isEmpty() || disableConflicts)
            ) { Text("开始安装") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ImportModsDialog(canModify: Boolean, onDismiss: () -> Unit, onFiles: (List<Path>) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入本地Mod") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("选择或拖入一个或多个JAR文件。无法确认兼容性的文件仍需由你自行承担风险。")
                if (canModify) ModJarDropTarget(onFiles) else Text("当前有Mod任务正在执行，暂时不能导入。")
                OutlinedButton(
                    enabled = canModify,
                    onClick = { selectModJarFiles().takeIf { it.isNotEmpty() }?.let(onFiles) }
                ) {
                    Text("选择JAR文件")
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ImportPlanDialog(
    plan: ModImportPlan,
    canModify: Boolean,
    selectedOptional: Set<calebxzau.craftrdi.client.modcatalog.ModFileRef>,
    onOptional: (calebxzau.craftrdi.client.modcatalog.ModFileRef, Boolean) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, Boolean) -> Unit
) {
    var acceptUnknown by remember(plan) { mutableStateOf(false) }
    var disableConflicts by remember(plan) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("确认导入Mod") },
        text = {
            Box(Modifier.fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(plan.candidates) { candidate ->
                        val color = when (candidate.status) {
                            ModImportStatus.COMPATIBLE -> MaterialTheme.colorScheme.primary
                            ModImportStatus.UNKNOWN -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.error
                        }
                        Column {
                            Text(candidate.path.fileName.toString(), fontWeight = FontWeight.SemiBold)
                            Text(candidate.message, color = color, style = MaterialTheme.typography.bodySmall)
                            if (candidate.replacements.isNotEmpty()) {
                                Text(
                                    "将替换：${candidate.replacements.joinToString { it.displayName }}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                    if (plan.hasUnknown) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(acceptUnknown, { acceptUnknown = it })
                                Text("我了解风险，并导入兼容性未知的JAR")
                            }
                        }
                    }
                    if (plan.required.isNotEmpty()) {
                        item { Text("将自动安装的必需依赖", fontWeight = FontWeight.SemiBold) }
                        items(plan.required) { Text("• ${it.displayName}") }
                    }
                    if (plan.reenableDependencies.isNotEmpty()) {
                        item { Text("将重新启用：${plan.reenableDependencies.joinToString { it.displayName }}") }
                    }
                    if (plan.optional.isNotEmpty()) {
                        item { Text("可选依赖", fontWeight = FontWeight.SemiBold) }
                        items(plan.optional) { file ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(file.ref in selectedOptional, { onOptional(file.ref, it) })
                                Text(file.displayName)
                            }
                        }
                    }
                    if (plan.tools.isNotEmpty()) {
                        item { Text("工具依赖（仅提示，不自动安装）", fontWeight = FontWeight.SemiBold) }
                        items(plan.tools) { Text("• ${it.displayName}") }
                    }
                    if (plan.conflicts.isNotEmpty()) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(disableConflicts, { disableConflicts = it })
                                Text("停用冲突Mod后继续：${plan.conflicts.joinToString { it.displayName }}")
                            }
                        }
                    }
                    if (!plan.installable) {
                        item { Text("存在无法解析的必需依赖，不能导入。", color = MaterialTheme.colorScheme.error) }
                    }
                }
                Box(Modifier.matchParentSize()) {
                    RVerticalScrollbar(listState, Modifier.align(Alignment.CenterEnd))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(acceptUnknown, disableConflicts) },
                enabled = canModify && plan.installable &&
                        (plan.conflicts.isEmpty() || disableConflicts) &&
                        (plan.candidates.any { it.status == ModImportStatus.COMPATIBLE } ||
                                acceptUnknown && plan.hasUnknown)
            ) { Text("开始导入") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun DetailsSurface(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        Surface(
            modifier = Modifier.fillMaxHeight().widthIn(min = 420.dp, max = 520.dp),
            tonalElevation = 8.dp,
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.fillMaxSize(), content = content)
        }
    }
}

@Composable
private fun <T> EnumMenu(label: String, values: List<T>, itemLabel: (T) -> String, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text(label) }
        DropdownMenu(expanded, { expanded = false }) {
            values.forEach { value ->
                DropdownMenuItem(
                    text = { Text(itemLabel(value)) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@Composable
private fun StatusFilterMenu(selected: ModStatusFilter, onSelect: (ModStatusFilter) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text(selected.icon(), fontFamily = IconFontFamily)
            Text("筛选 · ${selected.label()}", Modifier.padding(start = 6.dp))
        }
        DropdownMenu(expanded, { expanded = false }) {
            ModStatusFilter.entries.forEach { filter ->
                DropdownMenuItem(
                    text = {
                        SimpleTooltip(filter.label()) {
                            Text(filter.icon() + " " + filter.label())
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(filter)
                    }
                )
            }
        }
    }
}

@Composable
private fun LayoutButton(icon: String, label: String, selected: Boolean, onClick: () -> Unit) {
    SimpleTooltip(label) {
        OutlinedButton(onClick = onClick, contentPadding = PaddingValues(10.dp)) {
            Text(
                icon,
                fontFamily = IconFontFamily,
                color = if (selected) MaterialTheme.colorScheme.primary else Color.Unspecified
            )
        }
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

private fun ModStatusFilter.label() = when (this) {
    ModStatusFilter.ALL -> "全部"
    ModStatusFilter.ENABLED -> "已启用"
    ModStatusFilter.DISABLED -> "已停用"
    ModStatusFilter.UPDATE -> "可更新"
    ModStatusFilter.UNKNOWN -> "未识别"
}

private fun ModStatusFilter.icon() = when (this) {
    ModStatusFilter.ALL -> "\uDB81\uDC86"
    ModStatusFilter.ENABLED -> "\uF00C"
    ModStatusFilter.DISABLED -> "\uF467"
    ModStatusFilter.UPDATE -> "\uDB81\uDF37"
    ModStatusFilter.UNKNOWN -> "\uF128"
}

private fun LocalModSort.label() = when (this) {
    LocalModSort.NAME -> "名称"
    LocalModSort.MODIFIED -> "最近修改"
    LocalModSort.SIZE -> "文件大小"
    LocalModSort.UPDATE -> "可更新优先"
}

private fun ModSearchSort.label() = when (this) {
    ModSearchSort.RELEVANCE -> "相关度"
    ModSearchSort.DOWNLOADS -> "下载量"
    ModSearchSort.UPDATED -> "更新时间"
}

private fun ReleaseChannel.label() = when (this) {
    ReleaseChannel.RELEASE -> "稳定版"
    ReleaseChannel.BETA -> "Beta"
    ReleaseChannel.ALPHA -> "Alpha"
}

private fun formatCount(value: Long): String = value.toString().reversed().chunked(3).joinToString(",").reversed()

private val MOD_TABS = listOf(
    TitleTabItem(ModPageTab.MANAGE, "\uF07C", "管理"),
    TitleTabItem(ModPageTab.DOWNLOAD, "\uF019", "下载")
)

private val PARENTHESIZED_ENGLISH_NAME = Regex("""\s*[（(][^()（）]*[A-Za-z][^()（）]*[)）]\s*$""")
