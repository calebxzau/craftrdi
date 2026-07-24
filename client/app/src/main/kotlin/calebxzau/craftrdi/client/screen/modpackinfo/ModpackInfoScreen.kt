package calebxzau.craftrdi.client.screen.modpackinfo

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calebxzau.craftrdi.client.app.AppIcons
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.platform.ClipboardService
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.ContentBody
import calebxzau.craftrdi.client.ui.ScreenContentSize
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.ui.TitleRow
import calebxzau.craftrdi.client.ui.formatPlayDuration
import calebxzau.craftrdi.client.ui.rememberIconImage
import kotlinx.serialization.Serializable
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import java.util.UUID

@Serializable
data class ModpackInfoRoute(val modpackId: String)

@Composable
fun ModpackInfoScreen(
    modpackId: String,
    onBack: () -> Unit,
    viewModel: ModpackInfoViewModel = koinViewModel(
        parameters = { parametersOf(UUID.fromString(modpackId)) }
    ),
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboardService = koinInject<ClipboardService>()
    val scope = rememberCoroutineScope()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                ModpackInfoEvent.NotFound -> onBack()
                is ModpackInfoEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        ScreenContentSurface(ScreenContentSize.MEDIUM) {
            TitleRow("整合包信息", onBack = onBack) {
                state.modpack?.let { modpack ->
                    Text(
                        text = "整合ID ${modpack.id}",
                        modifier = Modifier.clickable {
                            clipboardService.copy(modpack.id.toString()).fold(
                                onSuccess = {
                                    scope.launch { snackbarHostState.showSnackbar("已复制整合ID") }
                                },
                                onFailure = { error ->
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            error.message ?: "复制整合ID失败"
                                        )
                                    }
                                },
                            )
                        },
                        fontSize = 8.sp,
                        lineHeight = 8.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                CircleIconButton(
                    icon = AppIcons.Save,
                    label = "保存",
                    showText = false,
                    enabled = state.canSave,
                    onClick = viewModel::save,
                )
            }
            ContentBody(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                when {
                    state.isLoading -> Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }

                    state.loadError != null -> Box(
                        Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(state.loadError.orEmpty())
                            Button(onClick = viewModel::retry) { Text("重试") }
                        }
                    }

                    else -> state.modpack?.let { modpack ->
                        ModpackInfoContent(
                            modpack = modpack,
                            state = state,
                            onNameChange = viewModel::updateName,
                            onCommentChange = viewModel::updateComment,
                            onIconUrlChange = viewModel::updateIconUrl,
                        )
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
        )
    }
}

@Composable
private fun ModpackInfoContent(
    modpack: Modpack,
    state: ModpackInfoState,
    onNameChange: (String) -> Unit,
    onCommentChange: (String) -> Unit,
    onIconUrlChange: (String) -> Unit,
) {
    val icon = rememberIconImage(modpack.iconUrl, modpack.mcVer.icon)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon == null) {
            Box(
                Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
        } else {
            Image(
                bitmap = icon,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(16.dp)),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = state.name,
                onValueChange = onNameChange,
                label = { Text("名称") },
                singleLine = true,
                isError = state.nameError != null,
                supportingText = state.nameError?.let { error -> { Text(error) } },
                enabled = !state.isSaving,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.comment,
                onValueChange = onCommentChange,
                label = { Text("备注 可选") },
                singleLine = true,
                enabled = !state.isSaving,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.iconUrl,
                onValueChange = onIconUrlChange,
                label = { Text("图标链接 可选") },
                singleLine = true,
                isError = state.iconUrlError != null,
                supportingText = state.iconUrlError?.let { error -> { Text(error) } },
                enabled = !state.isSaving,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        InfoRow("游玩次数与时长", "${state.playCount}次 ${formatPlayDuration(state.playDurationSeconds)}")
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.width(120.dp),
            fontWeight = FontWeight.Medium,
        )
        Text(value)
    }
}
