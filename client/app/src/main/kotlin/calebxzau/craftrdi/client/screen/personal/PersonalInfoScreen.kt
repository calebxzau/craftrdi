package calebxzau.craftrdi.client.screen.personal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.GpuPlayerModel
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.ui.TitleRow
import calebxzau.craftrdi.client.ui.rememberSkinImage
import calebxzau.craftrdi.client.util.FlowRowV
import calebxzau.craftrdi.client.util.baseRoundCornerShape
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Serializable
data object PersonalInfoRoute

@Composable
fun PersonalInfoScreen(
    onBack: () -> Unit,
    onAccountDeleted: (String?) -> Unit,
    viewModel: PersonalInfoViewModel = koinViewModel()
) {
    val accountSessionStore = koinInject<AccountSessionStore>()
    val session by accountSessionStore.session.collectAsState()
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                PersonalInfoEvent.NameUpdated -> snackbarHostState.showSnackbar("昵称修改成功")
                is PersonalInfoEvent.AccountDeleted -> onAccountDeleted(event.warning)
                is PersonalInfoEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ScreenContentSurface {
            TitleRow(
                title = "个人信息",
                onBack = onBack,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            HorizontalDivider()

            val account = session?.account
            if (account == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text("请先登录")
                }
            } else {
                val skinImage = rememberSkinImage(account.cloth.skin)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(40.dp),
                        horizontalArrangement = Arrangement.spacedBy(48.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.width(220.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            GpuPlayerModel(
                                skin = skinImage,
                                slim = account.cloth.isSlim,
                                modifier = Modifier.size(width = 220.dp, height = 330.dp),
                                backgroundColor = MaterialTheme.colorScheme.surface
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            PersonalInfoRow(
                                label = "昵称",
                                value = account.name,
                                action = {
                                    CircleIconButton(
                                        icon = "\uF040",
                                        tooltip = "修改昵称",
                                        size = 24.dp,
                                        iconFontScale = 0.45f,
                                        bgColor = MaterialTheme.colorScheme.secondaryContainer,
                                        iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        showText = false,
                                        onClick = viewModel::openRenameDialog
                                    )
                                }
                            )
                            PersonalInfoRow("QQ", account.qq)
                            PersonalInfoRow("RDID", account.id, selectable = true)
                            PersonalInfoRow(
                                "微软账号",
                                if (account.msid == null) "未绑定" else "已绑定"
                            )
                        }
                    }

                    TextButton(
                        onClick = viewModel::openDeleteDialog,
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(20.dp)
                    ) {
                        Text("永久删除账号")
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

    if (state.isRenameDialogOpen) {
        val currentName = session?.account?.name.orEmpty()
        val submittedName = state.newName.trim()
        val canSubmit = !state.isSubmitting &&
            submittedName != currentName &&
            state.nameError == null

        AlertDialog(
            onDismissRequest = viewModel::closeRenameDialog,
            title = { Text("修改昵称") },
            text = {
                OutlinedTextField(
                    value = state.newName,
                    shape = baseRoundCornerShape,
                    onValueChange = viewModel::onNameChanged,
                    label = { Text("新昵称") },
                    supportingText = state.nameError?.let { message ->
                        { Text(message) }
                    },
                    isError = state.nameError != null,
                    enabled = !state.isSubmitting,
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::submitName,
                    enabled = canSubmit
                ) {
                    if (state.isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("提交")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::closeRenameDialog,
                    enabled = !state.isSubmitting
                ) {
                    Text("取消")
                }
            }
        )
    }

    if (state.isDeleteDialogOpen) {
        AlertDialog(
            onDismissRequest = viewModel::closeDeleteDialog,
            title = { Text("永久删除账号") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("你的账号会被永久删除，所有的数据，包括云端存档都会消失")
                    Text("账号删除后无法恢复，请输入密码确认")
                    OutlinedTextField(
                        value = state.deletePassword,
                        onValueChange = viewModel::onDeletePasswordChanged,
                        shape = baseRoundCornerShape,
                        label = { Text("密码") },
                        supportingText = state.deletePasswordError?.let { message ->
                            { Text(message) }
                        },
                        isError = state.deletePasswordError != null,
                        enabled = !state.isSubmitting,
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = viewModel::submitDeleteAccount,
                    enabled = !state.isSubmitting && state.deletePassword.isNotEmpty(),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    if (state.isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("确认删除")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = viewModel::closeDeleteDialog,
                    enabled = !state.isSubmitting
                ) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun PersonalInfoRow(
    label: String,
    value: String,
    selectable: Boolean = false,
    action: (@Composable () -> Unit)? = null
) {
    FlowRowV(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(
            text = label,
            modifier = Modifier.width(88.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectable) {
                SelectionContainer {
                    PersonalInfoValue(value)
                }
            } else {
                PersonalInfoValue(value)
            }
            action?.invoke()
        }
    }
}

@Composable
private fun PersonalInfoValue(value: String) {
    Text(
        text = value,
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.Medium
    )
}
