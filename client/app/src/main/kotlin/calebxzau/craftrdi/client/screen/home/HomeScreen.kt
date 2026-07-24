package calebxzau.craftrdi.client.screen.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.filesystem.AppDirectories
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.platform.DirectoryOpener
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.ModpackCard
import calebxzau.craftrdi.client.ui.RDropdownMenuItem
import calebxzau.craftrdi.client.ui.RDropdownMenuItemHeight
import calebxzau.craftrdi.client.ui.RScrollableColumn
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.ui.TitleRow
import calebxzau.craftrdi.client.util.FlowRowV
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.roundToInt

@Serializable
data class HomeRoute(
    val warning: String? = null,
    val warningId: Long = 0
)

@Composable
fun HomeScreen(
    warning: String? = null,
    warningId: Long = 0,
    onInstallModpack: () -> Unit,
    onOpenPlay: (String) -> Unit,
    onOpenInfo: (String) -> Unit,
    onOpenResourcePacks: (String) -> Unit,
    onOpenShaderPacks: (String) -> Unit,
    onOpenMods: (String) -> Unit,
    viewModel: HomeViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsState()
    val directoryOpener = koinInject<DirectoryOpener>()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingWarning by rememberSaveable(warningId) { mutableStateOf(warning) }
    var pendingDelete by remember { mutableStateOf<Modpack?>(null) }

    LaunchedEffect(warningId) {
        val message = pendingWarning ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        pendingWarning = null
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is HomeEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        ScreenContentSurface {
            TitleRow("我的整合包")

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    state.isLoading -> HomeStatusContent {
                        CircularProgressIndicator()
                    }

                    state.loadFailed -> HomeStatusContent {
                        Text("整合包加载失败")
                    }

                    state.modpacks.isEmpty() -> HomeStatusContent {
                        Text("没有整合包，请先安装")
                    }

                    else -> RScrollableColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(20.dp)
                    ) {
                        FlowRowV(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            state.modpacks.forEach { item ->
                                HomeModpackCard(
                                    item = item,
                                    onPlay = {
                                        viewModel.launchModpack(item.modpack)?.let(onOpenPlay)
                                    },
                                    onOpenInfo = { onOpenInfo(item.modpack.id.toString()) },
                                    onDelete = {
                                        if (viewModel.canDelete(item.modpack)) pendingDelete = item.modpack
                                    },
                                    onOpenResourcePacks = { onOpenResourcePacks(item.modpack.id.toString()) },
                                    onOpenShaderPacks = { onOpenShaderPacks(item.modpack.id.toString()) },
                                    onOpenMods = { onOpenMods(item.modpack.id.toString()) },
                                    onOpenDirectory = {
                                        directoryOpener.open(
                                            AppDirectories.versionsDir.resolve(item.modpack.id.toString())
                                        ).onFailure { error ->
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    error.message ?: "无法打开整合包安装目录"
                                                )
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(20.dp)
                ) {
                    CircleIconButton(
                        icon = "\uDB86\uDDD5",
                        label = "添加",
                        tooltipAnchorPosition = TooltipAnchorPosition.Above,
                        onClick = onInstallModpack
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        )
    }

    pendingDelete?.let { modpack ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除整合包") },
            text = {
                Text(
                    "确定要删除“${modpack.name}”吗？MC文件、存档和配置都会被永久删除，且无法恢复。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (viewModel.deleteModpack(modpack)) pendingDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("确认删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun HomeModpackCard(
    item: HomeModpackItem,
    onPlay: () -> Unit,
    onOpenInfo: () -> Unit,
    onDelete: () -> Unit,
    onOpenResourcePacks: () -> Unit,
    onOpenShaderPacks: () -> Unit,
    onOpenMods: () -> Unit,
    onOpenDirectory: () -> Unit
) {
    val modpack = item.modpack
    val cursorMenuOffset = DpOffset(
        x = (-16).dp,
        y = -(8.dp + RDropdownMenuItemHeight / 2f)
    )
    var menuExpanded by remember(modpack.id) { mutableStateOf(false) }
    var menuPosition by remember(modpack.id) { mutableStateOf(Offset.Zero) }

    Box {
        ModpackCard(
            modpack = modpack,
            playCount = item.playCount,
            playDurationSeconds = item.playDurationSeconds,
            onClick = { menuExpanded = true },
            modifier = Modifier.onPointerEvent(PointerEventType.Press) { event ->
                if (event.buttons.isPrimaryPressed || event.buttons.isSecondaryPressed) {
                    menuPosition = event.changes.first().position
                }
                if (event.buttons.isSecondaryPressed) {
                    menuExpanded = true
                    event.changes.forEach { it.consume() }
                }
            }
        )

        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        menuPosition.x.roundToInt(),
                        menuPosition.y.roundToInt()
                    )
                }
                .size(1.dp)
        ) {
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                offset = cursorMenuOffset
            ) {
                RDropdownMenuItem(
                    text = if (item.modTaskActive) item.modTaskProgress ?: "Mod任务进行中" else "启动",
                    icon = "\uF04B",
                    enabled = !item.modTaskActive,
                    onClick = {
                        menuExpanded = false
                        onPlay()
                    }
                )
                RDropdownMenuItem(
                    text = "信息",
                    icon = "\uF05A",
                    onClick = {
                        menuExpanded = false
                        onOpenInfo()
                    }
                )
                RDropdownMenuItem(
                    text = "模组",
                    icon = "\uF1B2",
                    onClick = {
                        menuExpanded = false
                        onOpenMods()
                    }
                )
                RDropdownMenuItem(
                    text = "材质",
                    icon = "\uDB80\uDEA2",
                    onClick = {
                        menuExpanded = false
                        onOpenResourcePacks()
                    }
                )
                RDropdownMenuItem(
                    text = "光影",
                    icon = "\uDB83\uDC4A",
                    onClick = {
                        menuExpanded = false
                        onOpenShaderPacks()
                    }
                )
                RDropdownMenuItem(
                    text = "目录",
                    icon = "\uEAED",
                    onClick = {
                        menuExpanded = false
                        onOpenDirectory()
                    }
                )
                RDropdownMenuItem(
                    text = "删除",
                    icon = "\uF1F8",
                    danger = true,
                    enabled = !item.modTaskActive,
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun HomeStatusContent(
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
