package calebxzau.craftrdi.client.screen.content

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.app.IconFontFamily
import calebxzau.craftrdi.client.modcatalog.ContentProjectDetails
import calebxzau.craftrdi.client.modcatalog.ContentProjectSummary
import calebxzau.craftrdi.client.modcatalog.ContentVersion
import calebxzau.craftrdi.client.modpack.LocalModpackContent
import calebxzau.craftrdi.client.modpack.ModpackContentType
import calebxzau.craftrdi.client.platform.ExternalBrowser
import calebxzau.craftrdi.client.ui.*
import calebxzau.craftrdi.client.util.FlowRowV
import calebxzau.craftrdi.client.util.baseRoundCornerShape
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import java.util.*
import androidx.compose.foundation.lazy.grid.items as gridItems
import org.jetbrains.skia.Image as SkiaImage

@Serializable
data class ResourcePackRoute(val modpackId: String)

@Serializable
data class ShaderPackRoute(val modpackId: String)

private data class ProjectDetailsPresentation(
    val project: ContentProjectDetails,
    val versions: List<ContentVersion>,
    val loading: Boolean
)

@Composable
fun ModpackContentScreen(
    modpackId: String,
    contentType: ModpackContentType,
    onBack: () -> Unit,
    viewModel: ModpackContentViewModel = koinViewModel(
        parameters = { parametersOf(UUID.fromString(modpackId), contentType) }
    )
) {
    val state by viewModel.state.collectAsState()
    val externalBrowser = koinInject<ExternalBrowser>()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingDelete by remember { mutableStateOf<LocalModpackContent?>(null) }
    var downloadTaskAdded by remember { mutableStateOf(false) }
    val projectDetailsPresentation = state.selectedProject?.let { project ->
        ProjectDetailsPresentation(project, state.selectedVersions, state.detailLoading)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                ModpackContentEvent.DownloadTaskAdded -> downloadTaskAdded = true
                is ModpackContentEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        ScreenContentSurface(size = ScreenContentSize.LARGE) {
            TitleRow(
                title = "${contentType.displayName} · ${state.modpack?.name.orEmpty()}",
                onBack = onBack
            ) {
                TitleTabBar(CONTENT_TABS, state.selectedTab, onSelect = viewModel::selectTab)
            }
            AnimatedContent(
                targetState = state.selectedTab,
                modifier = Modifier.fillMaxWidth().weight(1f),
                transitionSpec = {
                    val direction = if (targetState == ContentTab.DOWNLOAD) 1 else -1
                    (slideInHorizontally(tween(220)) { width -> direction * width / 8 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(220)) { width -> -direction * width / 8 } + fadeOut(tween(140)))
                },
                label = "modpack-content-tab"
            ) { tab ->
                when (tab) {
                    ContentTab.MANAGE -> ManageContent(
                        state.localEntries,
                        state.localLoading,
                        contentType
                    ) { pendingDelete = it }

                    ContentTab.DOWNLOAD -> DownloadContent(
                        state,
                        viewModel::onQueryChanged,
                        viewModel::search,
                        viewModel::openProject,
                        viewModel::loadMore
                    )
                }
            }
        }
        SnackbarHost(
            snackbarHostState,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp)
        )
        AnimatedContent(
            targetState = projectDetailsPresentation,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                fadeIn(tween(500)) togetherWith fadeOut(tween(250))
            },
            contentKey = { presentation -> presentation?.project?.id },
            label = "project-details"
        ) { presentation ->
            presentation?.let { details ->
                ProjectDetails(
                    details.project,
                    details.versions,
                    details.loading,
                    viewModel::closeProject,
                    viewModel::install,
                    onOpenOriginal = {
                        externalBrowser.open(
                            "https://modrinth.com/${contentType.modrinthProjectType()}/${details.project.slug.ifBlank { details.project.id }}"
                        )
                    }
                )
            }
        }
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除${contentType.displayName}") },
            text = { Text("确定要删除“${entry.name}”吗？此操作无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    viewModel.delete(entry)
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }

    if (downloadTaskAdded) {
        DownloadTaskAddedDialog(onDismiss = { downloadTaskAdded = false })
    }
}

@Composable
private fun ManageContent(
    entries: List<LocalModpackContent>,
    loading: Boolean,
    contentType: ModpackContentType,
    onDelete: (LocalModpackContent) -> Unit
) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        when {
            loading -> Centered { CircularProgressIndicator() }
            entries.isEmpty() -> Centered { Text("本地没有内容，请前往下载标签") }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 280.dp),
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                gridItems(entries, key = LocalModpackContent::name) { entry ->
                    Card(Modifier.width(280.dp), shape = baseRoundCornerShape) {
                        Row(
                            Modifier.fillMaxWidth().padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (contentType == ModpackContentType.RESOURCE_PACK) {
                                ResourcePackIcon(entry.iconBytes)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(entry.name.replace(".zip","") , maxLines = 1, overflow = TextOverflow.Ellipsis)
                                entry.description?.let { description ->
                                    Text(
                                        description,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        style = MaterialTheme.typography.bodyMedium,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            CircleIconButton("\uF1F8","删除",bgColor = MaterialTheme.colorScheme.error, showText = false){ onDelete(entry) }

                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResourcePackIcon(bytes: ByteArray?) {
    val bitmap = remember(bytes) {
        bytes?.let { runCatching { SkiaImage.makeFromEncoded(it).toComposeImageBitmap() }.getOrNull() }
    }
    val modifier = Modifier
        .padding(end = 12.dp)
        .size(64.dp)
        .clip(baseRoundCornerShape)
    if (bitmap == null) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("\uDB80\uDEA2", fontFamily = IconFontFamily)
                }
            }
        }
    } else {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    }
}

@Composable
private fun DownloadContent(
    state: ModpackContentState,
    onQueryChanged: (String) -> Unit,
    onSearch: () -> Unit,
    onOpenProject: (ContentProjectSummary) -> Unit,
    onLoadMore: () -> Unit
) {
    val gridState = rememberLazyGridState()
    var showSearchBox by remember { mutableStateOf(state.query.isNotBlank()) }
    val searchFocusRequester = remember { FocusRequester() }

    LaunchedEffect(showSearchBox) {
        if (showSearchBox) searchFocusRequester.requestFocus()
    }

    LaunchedEffect(gridState) {
        snapshotFlow {
            val layoutInfo = gridState.layoutInfo
            val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            layoutInfo.totalItemsCount > 0 && lastVisibleIndex >= layoutInfo.totalItemsCount - 1
        }.collect { reachedBottom ->
            if (reachedBottom) onLoadMore()
        }
    }

    Box(Modifier.fillMaxSize().padding(20.dp, end = 20.dp)) {
        when {
            state.projectLoading && state.projects.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }

            state.projects.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(state.errorMessage ?: "没有找到内容")
            }

            else -> Box(Modifier.fillMaxSize()) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 280.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                    contentPadding = PaddingValues(
                        top = 4.dp,
                        start = 4.dp,
                        end = 4.dp,
                        bottom = 4.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    gridItems(state.projects, key = ContentProjectSummary::id) { project ->
                        ProjectCard(project, state.modpack?.mcVer?.icon.orEmpty()) {
                            onOpenProject(project)
                        }
                    }
                }
                RScrollbar(
                    gridState = gridState,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }

        Column(
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 18.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box {
                CircleIconButton(
                    icon = if (showSearchBox) "\uF00D" else "\uF002",
                    tooltip = if (showSearchBox) "隐藏搜索" else "显示搜索",
                    size = 32.dp,
                    showText = false
                ) {
                    if (showSearchBox) {
                        showSearchBox = false
                        if (state.query.isNotBlank()) {
                            onQueryChanged("")
                            onSearch()
                        }
                    } else {
                        showSearchBox = true
                    }
                }
                if (!showSearchBox && state.projectLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.matchParentSize().padding(3.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                }
            }
            if (showSearchBox) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChanged,
                    modifier = Modifier
                        .width(220.dp)
                        .focusRequester(searchFocusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.key == Key.Enter && event.type == KeyEventType.KeyUp) {
                                onSearch()
                                true
                            } else {
                                false
                            }
                        },
                    label = {  },
                    trailingIcon = {
                        if (state.projectLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        disabledContainerColor = MaterialTheme.colorScheme.surface
                    ),
                    singleLine = true
                )
            }
        }
    }
}

@Composable
private fun ProjectCard(project: ContentProjectSummary, fallbackIcon: String, onClick: () -> Unit) {
    val icon = rememberIconImage(project.iconUrl, fallbackIcon)
    val banner = rememberRemoteImage(project.bannerUrl)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = baseRoundCornerShape
    ) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(2.25f)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.surfaceVariant,
                                MaterialTheme.colorScheme.secondaryContainer,
                                MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    )
            ) {
                banner?.let {
                    Image(
                        it,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.Top
            ) {
                Surface(
                    modifier = Modifier.size(64.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    if (icon == null) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                project.name.firstOrNull()?.uppercaseChar()?.toString() ?: "M",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Image(
                            icon,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        project.name,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProjectStat("\uF019", project.downloads.toSeparatedCountText())
                        ProjectStat("\uF004", project.follows.toSeparatedCountText())
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectStat(icon: String, count: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, fontFamily = IconFontFamily)
        Text(count, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun Long.toSeparatedCountText(): String {
    val digits = kotlin.math.abs(this).toString()
    val separated = digits.reversed().chunked(3).joinToString(",").reversed()
    return if (this < 0) "-$separated" else separated
}

@Composable
private fun ProjectDetails(
    project: ContentProjectDetails,
    versions: List<ContentVersion>,
    loading: Boolean,
    onBack: () -> Unit,
    onInstall: (ContentVersion) -> Unit,
    onOpenOriginal: () -> Unit
) {
    val detailsScrollState = rememberScrollState()
    val versionsScrollState = rememberScrollState()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            TitleRow(project.name, onBack) {
                OutlinedButton(onClick = onOpenOriginal) { Text("打开原帖") }
            }
            if (loading) {
                Centered { CircularProgressIndicator() }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(detailsScrollState).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {


                    if (versions.isEmpty()) Text("没有兼容版本")
                    else Box(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                        FlowRowV(
                            modifier = Modifier.fillMaxWidth().verticalScroll(versionsScrollState),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("点击要安装的版本", style = MaterialTheme.typography.titleMedium)
                            versions.forEach { version ->
                                Card(
                                    onClick = { onInstall(version) },
                                    shape = baseRoundCornerShape
                                ) {
                                    Text(
                                        version.name,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    if (project.gallery.isNotEmpty()) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val columns = (maxWidth / 240.dp).toInt().coerceAtLeast(1)
                            val rows = (project.gallery.size + columns - 1) / columns
                            val galleryHeight = 160.dp * rows + 12.dp * (rows - 1).coerceAtLeast(0)
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                modifier = Modifier.fillMaxWidth().height(galleryHeight),
                                userScrollEnabled = false,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                gridItems(project.gallery) { imageUrl ->
                                    ProjectGalleryImage(imageUrl)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProjectGalleryImage(imageUrl: String) {
    val image = rememberRemoteImage(imageUrl)
    Surface(
        modifier = Modifier.width(240.dp).aspectRatio(1.5f),
        shape = baseRoundCornerShape,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        if (image == null) {
            Box(contentAlignment = Alignment.Center) {
                Text("\uF03E", fontFamily = IconFontFamily)
            }
        } else {
            Image(
                image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun ModpackContentType.modrinthProjectType(): String = when (this) {
    ModpackContentType.RESOURCE_PACK -> "resourcepack"
    ModpackContentType.SHADER_PACK -> "shader"
}

@Composable
private fun ColumnScope.Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { content() }
}

private fun formatSize(bytes: Long): String {
    if (bytes < 1024) return "${bytes}B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "${"%.1f".format(kb)}KB"
    return "${"%.1f".format(kb / 1024)}MB"
}

private val CONTENT_TABS = listOf(
    TitleTabItem(ContentTab.MANAGE, "\uF07C", "管理"),
    TitleTabItem(ContentTab.DOWNLOAD, "\uF019", "下载")
)
