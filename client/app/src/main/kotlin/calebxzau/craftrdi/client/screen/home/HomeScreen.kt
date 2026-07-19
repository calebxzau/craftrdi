package calebxzau.craftrdi.client.screen.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.app.IconFontFamily
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.play.PlayCheckMode
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.ModpackCard
import calebxzau.craftrdi.client.ui.RScrollableColumn
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.ui.TitleRow
import calebxzau.craftrdi.client.util.FlowRowV
import kotlinx.serialization.Serializable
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
    onOpenResourcePacks: (String) -> Unit,
    onOpenShaderPacks: (String) -> Unit,
    onOpenMods: (String) -> Unit,
    viewModel: HomeViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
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
            TitleRow("我的整合包") {
                CircleIconButton("\uDB86\uDDD5", "安装新包", onClick = onInstallModpack)
            }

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
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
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
                                onPlay = { mode ->
                                    viewModel.launchModpack(item.modpack, mode)?.let(onOpenPlay)
                                },
                                onDelete = {
                                    if (viewModel.canDelete(item.modpack)) pendingDelete = item.modpack
                                },
                                onOpenResourcePacks = { onOpenResourcePacks(item.modpack.id.toString()) },
                                onOpenShaderPacks = { onOpenShaderPacks(item.modpack.id.toString()) },
                                onOpenMods = { onOpenMods(item.modpack.id.toString()) }
                            )
                        }
                    }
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
                    "确定要删除“${modpack.name}”吗？游戏文件、存档和配置都会被永久删除，且无法恢复。"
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
    onPlay: (PlayCheckMode) -> Unit,
    onDelete: () -> Unit,
    onOpenResourcePacks: () -> Unit,
    onOpenShaderPacks: () -> Unit,
    onOpenMods: () -> Unit
) {
    val modpack = item.modpack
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
                onDismissRequest = { menuExpanded = false }
            ) {
                val uniHeight = Modifier.height(30.dp)
                DropdownMenuItem(
                    modifier = uniHeight,
                    text = { Text(if (item.modTaskActive) item.modTaskProgress ?: "Mod任务进行中" else "启动") },
                    leadingIcon = { Text("\uF04B", fontFamily = IconFontFamily) },
                    enabled = !item.modTaskActive,
                    onClick = {
                        menuExpanded = false
                        onPlay(PlayCheckMode.NORMAL)
                    }
                )
                DropdownMenuItem(
                    modifier = uniHeight,
                    text = { Text("模组") },
                    leadingIcon = { Text("\uF1B2", fontFamily = IconFontFamily) },
                    onClick = {
                        menuExpanded = false
                        onOpenMods()
                    }
                )
                DropdownMenuItem(
                    modifier = uniHeight,
                    text = { Text("资源包") },
                    leadingIcon = { Text("\uDB80\uDEA2", fontFamily = IconFontFamily) },
                    onClick = {
                        menuExpanded = false
                        onOpenResourcePacks()
                    }
                )
                DropdownMenuItem(
                    modifier = uniHeight,
                    text = { Text("光影包") },
                    leadingIcon = { Text("\uDB83\uDC4A", fontFamily = IconFontFamily) },
                    onClick = {
                        menuExpanded = false
                        onOpenShaderPacks()
                    }
                )
                DropdownMenuItem(
                    modifier = uniHeight,
                    text = { Text("深度检查并启动") },
                    leadingIcon = {
                        Text(
                            text = "\uF002",
                            fontFamily = IconFontFamily
                        )
                    },
                    enabled = !item.modTaskActive,
                    onClick = {
                        menuExpanded = false
                        onPlay(PlayCheckMode.DEEP)
                    }
                )
                DropdownMenuItem(
                    modifier = uniHeight,
                    text = {
                        Text(
                            text = "删除",
                            color = MaterialTheme.colorScheme.error
                        )
                    },
                    leadingIcon = {
                        Text(
                            text = "\uF1F8",
                            fontFamily = IconFontFamily,
                            color = MaterialTheme.colorScheme.error
                        )
                    },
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
private fun ColumnScope.HomeStatusContent(
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
