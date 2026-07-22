package calebxzau.craftrdi.client.screen.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.app.AppIcons
import calebxzau.craftrdi.client.app.IconFontFamily
import calebxzau.craftrdi.client.config.ProxyMode
import calebxzau.craftrdi.client.play.AUTO_GAME_MEMORY_MAX_MB
import calebxzau.craftrdi.client.play.AUTO_GAME_MEMORY_MIN_MB
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.RScrollableColumn
import calebxzau.craftrdi.client.ui.ScreenContentSize
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.ui.TitleRow
import calebxzau.craftrdi.client.util.baseRoundCornerShape
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel

@Serializable
data object SettingsRoute

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onDirtyChanged: (Boolean) -> Unit,
    viewModel: SettingsViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.isDirty) {
        onDirtyChanged(state.isDirty)
    }
    DisposableEffect(Unit) {
        onDispose { onDirtyChanged(false) }
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                SettingsEvent.Saved -> snackbarHostState.showSnackbar("已保存")
                is SettingsEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ScreenContentSurface(size = ScreenContentSize.MEDIUM) {
            TitleRow(
                title = "设置",
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                if (state.isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                    )
                }
                CircleIconButton(
                    icon = AppIcons.Save,
                    tooltip = "保存",
                    size = 36.dp,
                    showText = false,
                    enabled = state.isDirty && !state.isSaving,
                    onClick = viewModel::save,
                )
            }

            RScrollableColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                GameSettingsCard(state, viewModel)
                MirrorSettingsCard(state, viewModel)
                ProxySettingsCard(state, viewModel)
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
        )
    }
}

@Composable
private fun GameSettingsCard(
    state: SettingsState,
    viewModel: SettingsViewModel,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("MC", style = MaterialTheme.typography.titleMedium)
            }
            OutlinedTextField(
                value = state.maxMemoryMb,
                onValueChange = viewModel::onMaxMemoryChanged,
                modifier = Modifier.width(240.dp),
                label = { Text("限制内存（MB）") },
                placeholder = { Text("自动") },
                supportingText = state.maxMemoryError?.let { error ->
                    { Text(error) }
                },
                isError = state.maxMemoryError != null,
                enabled = !state.isSaving,
                singleLine = true,
                shape = baseRoundCornerShape,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        }
    }
}

@Composable
private fun MirrorSettingsCard(
    state: SettingsState,
    viewModel: SettingsViewModel,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        SettingsCardHeader(
            title = "BMCL API国内资源加速",
        )
        SettingsSwitchRow(
            title = "优先用于MC资源及运行库",
            checked = state.preferMcMirror,
            enabled = !state.isSaving,
            onCheckedChange = viewModel::onPreferMcMirrorChanged,
        )
        SettingsSwitchRow(
            title = "优先用于模组",
            checked = state.preferModMirror,
            enabled = !state.isSaving,
            onCheckedChange = viewModel::onPreferModMirrorChanged,
        )
    }
}

@Composable
private fun ProxySettingsCard(
    state: SettingsState,
    viewModel: SettingsViewModel,
) {
    var passwordVisible by remember { mutableStateOf(false) }
    val modes = remember {
        listOf(
            ProxyMode.NONE to "无代理",
            ProxyMode.SYSTEM to "系统代理",
            ProxyMode.CUSTOM to "自定义代理",
        )
    }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("代理", style = MaterialTheme.typography.titleMedium)
                Text(
                    "用于模组/资源下载的网络请求，不影响MC",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = state.proxyMode == mode,
                        onClick = { viewModel.onProxyModeChanged(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                        enabled = !state.isSaving,
                        label = { Text(label) },
                    )
                }
            }

            AnimatedVisibility(
                visible = state.proxyMode == ProxyMode.CUSTOM,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        OutlinedTextField(
                            value = state.proxyHost,
                            onValueChange = viewModel::onProxyHostChanged,
                            modifier = Modifier.width(200.dp),
                            label = { Text("主机") },
                            supportingText = state.proxyHostError?.let { error ->
                                { Text(error) }
                            },
                            isError = state.proxyHostError != null,
                            enabled = !state.isSaving,
                            singleLine = true,
                            shape = baseRoundCornerShape,
                        )
                        OutlinedTextField(
                            value = state.proxyPort,
                            onValueChange = viewModel::onProxyPortChanged,
                            modifier = Modifier.width(140.dp),
                            label = { Text("端口") },
                            supportingText = state.proxyPortError?.let { error ->
                                { Text(error) }
                            },
                            isError = state.proxyPortError != null,
                            enabled = !state.isSaving,
                            singleLine = true,
                            shape = baseRoundCornerShape,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        OutlinedTextField(
                            value = state.proxyUsername,
                            onValueChange = viewModel::onProxyUsernameChanged,
                            modifier = Modifier.width(200.dp),
                            label = { Text("用户名（可选）") },
                            enabled = !state.isSaving,
                            singleLine = true,
                            shape = baseRoundCornerShape,
                        )
                        OutlinedTextField(
                            value = state.proxyPassword,
                            onValueChange = viewModel::onProxyPasswordChanged,
                            modifier = Modifier.width(200.dp),
                            label = { Text("密码（可选）") },
                            enabled = !state.isSaving,
                            singleLine = true,
                            shape = baseRoundCornerShape,
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    enabled = !state.isSaving,
                                ) {
                                    Text(
                                        text = if (passwordVisible) AppIcons.EyeSlash else AppIcons.Eye,
                                        fontFamily = IconFontFamily,
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCardHeader(
    title: String,
) {
    Column(
        modifier = Modifier.padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)

    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}
