package calebxzau.craftrdi.client.screen.modpackinstall

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import calebxzau.craftrdi.client.modpack.LocalModpackCandidate
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.ContentBody
import calebxzau.craftrdi.client.ui.RVerticalScrollbar
import calebxzau.craftrdi.client.ui.ScreenContentSize
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.ui.SimpleTooltip
import calebxzau.craftrdi.client.ui.TitleRow
import calebxzau.craftrdi.client.util.FlowRowV
import calebxzau.craftrdi.client.util.loadImageBitmap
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
                ModpackInstallEvent.ImportStarted -> {
                    snackbarHostState.showSnackbar("已开始导入整合包 在任务列表查看进度")
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        ScreenContentSurface(size = ScreenContentSize.LARGE) {
            TitleRow(title = "导入/安装整合包", onBack = onBack){
                CircleIconButton("\uDB86\uDDD8","装新包"){

                }
            }
            ContentBody(contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                when {
                    state.scanning -> CenterMessage { CircularProgressIndicator() }
                    state.scanError != null -> CenterMessage { Text(state.scanError!!) }
                    state.candidates.isEmpty() -> CenterMessage { Text("没有找到支持的本地整合包") }
                    else -> {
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
                                item(key = "import-hint") {
                                    Text("可以导入电脑里之前装过的包")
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
                                                        candidate,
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
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        )
    }

    state.dialog?.let { dialog ->
        InstallDialog(
            state = dialog,
            onNameChange = viewModel::updateName,
            onCommentChange = viewModel::updateComment,
            onIconUrlChange = viewModel::updateIconUrl,
            onDismiss = viewModel::closeDialog,
            onConfirm = viewModel::submitInstall
        )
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
private fun CandidateCard(candidate: LocalModpackCandidate, onInstall: () -> Unit) {
    val versionIcon = remember(candidate.mcVersion) { loadImageBitmap(candidate.mcVersion.icon) }
    SimpleTooltip("${candidate.mcVersion}/${candidate.loader.displayName()} 点击导入") {
        Card(
            onClick = onInstall,
            modifier = Modifier.widthIn(max = 260.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    bitmap = versionIcon,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    candidate.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun InstallDialog(
    state: ModpackInstallDialogState,
    onNameChange: (String) -> Unit,
    onCommentChange: (String) -> Unit,
    onIconUrlChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入整合包") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = onNameChange,
                    label = { Text("名称") },
                    singleLine = true,
                    enabled = !state.submitting,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.comment,
                    onValueChange = onCommentChange,
                    label = { Text("备注 可选") },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !state.submitting,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.iconUrl,
                    onValueChange = onIconUrlChange,
                    label = { Text("图标链接 可选") },
                    singleLine = true,
                    enabled = !state.submitting,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("MC：${state.candidate.mcVersion.mcVer}")
                Text("模载器：${state.candidate.loader.displayName()}")
                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !state.submitting) {
                if (state.submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp).padding(end = 4.dp),
                        strokeWidth = 2.dp
                    )
                }
                Text(if (state.submitting) "验证中" else "安装")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.submitting) { Text("取消") }
        }
    )
}

@Composable
private fun CenterMessage(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

private fun ModLoader.displayName(): String = when (this) {
    ModLoader.forge -> "Forge"
    ModLoader.neoforge -> "NeoForge"
    ModLoader.cleanroom -> "Cleanroom"
}
