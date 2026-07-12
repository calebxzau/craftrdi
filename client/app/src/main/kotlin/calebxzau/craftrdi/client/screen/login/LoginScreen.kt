package calebxzau.craftrdi.client.screen.login

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import calebxzau.craftrdi.client.app.IconFontFamily
import calebxzau.craftrdi.client.screen.register.RegisterMethod
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.ScreenContentSize
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Serializable
data class LoginRoute(val autoLogin: Boolean = true)

@Composable
fun LoginScreen(
    autoLogin: Boolean,
    onLogin: (String?) -> Unit,
    onOpenRegister: (RegisterMethod) -> Unit,
    viewModel: LoginViewModel = koinViewModel(parameters = { parametersOf(autoLogin) })
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val passwordFocusRequester = remember { FocusRequester() }
    var showRegisterMethodDialog by remember { mutableStateOf(false) }
    var accountMenuExpanded by remember { mutableStateOf(false) }
    val showTodo: () -> Unit = {
        scope.launch {
            snackbarHostState.showSnackbar("暂未实现")
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is LoginEvent.Success -> onLogin(event.warning)
                is LoginEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ScreenContentSurface(
            size = ScreenContentSize.SMALL
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "登录",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(28.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(0.86f),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = state.account,
                            onValueChange = viewModel::onAccountChanged,
                            label = { Text("账号") },
                            singleLine = true,
                            enabled = !state.isLoading,
                            isError = state.accountError != null,
                            supportingText = state.accountError?.let { message ->
                                { Text(message) }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            keyboardActions = KeyboardActions(
                                onNext = { passwordFocusRequester.requestFocus() }
                            ),
                            trailingIcon = {
                                Text(
                                    text = "\uF078",
                                    fontFamily = IconFontFamily,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable(
                                        enabled = !state.isLoading && state.savedAccounts.isNotEmpty()
                                    ) {
                                        accountMenuExpanded = !accountMenuExpanded
                                    }
                                )
                            },
                            textStyle = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth()
                        )
                        DropdownMenu(
                            expanded = accountMenuExpanded && state.savedAccounts.isNotEmpty(),
                            onDismissRequest = { accountMenuExpanded = false }
                        ) {
                            state.savedAccounts.forEach { account ->
                                DropdownMenuItem(
                                    text = { Text("${account.name} (${account.qq})") },
                                    onClick = {
                                        accountMenuExpanded = false
                                        viewModel.selectSavedAccount(account)
                                    },
                                    trailingIcon = {
                                        Text(
                                            text = "\uF1F8",
                                            fontFamily = IconFontFamily,
                                            color = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.clickable(enabled = !state.isLoading) {
                                                viewModel.deleteSavedAccount(account.qq)
                                            }
                                        )
                                    },
                                    enabled = !state.isLoading
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = state.password,
                        onValueChange = viewModel::onPasswordChanged,
                        label = { Text("密码") },
                        singleLine = true,
                        enabled = !state.isLoading,
                        isError = state.passwordError != null,
                        supportingText = state.passwordError?.let { message ->
                            { Text(message) }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { viewModel.login() }),

                        textStyle = MaterialTheme.typography.bodyMedium,
                        visualTransformation = if (state.showPassword) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            Text(
                                text = if (state.showPassword) "\uF06E" else "\uF070",
                                fontFamily = IconFontFamily,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .clickable(
                                        enabled = !state.isLoading,
                                        onClick = viewModel::togglePasswordVisibility
                                    )
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(passwordFocusRequester)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LoginSubmitButton(
                            isLoading = state.isLoading,
                            onClick = viewModel::login
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        CircleIconButton(
                            icon = "\uF234",
                            label = "注册",
                            size = 42.dp,
                            contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
                            bgColor = MaterialTheme.colorScheme.secondaryContainer,
                            iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            enabled = !state.isLoading,
                            onClick = { showRegisterMethodDialog = true }
                        )
                    }

                    if (state.isAutoLogin) {
                        TextButton(onClick = viewModel::cancelAutoLogin) {
                            Text("取消自动登录")
                        }
                    }

                    CircleIconButton(
                        icon = "\uF084",
                        label = "忘记密码",
                        size = 40.dp,
                        contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
                        bgColor = MaterialTheme.colorScheme.tertiaryContainer,
                        iconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        enabled = !state.isLoading,
                        onClick = showTodo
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

    if (showRegisterMethodDialog) {
        AlertDialog(
            onDismissRequest = { showRegisterMethodDialog = false },
            title = { Text("选择注册方式") },
            confirmButton = {
                Button(
                    onClick = {
                        showRegisterMethodDialog = false
                        onOpenRegister(RegisterMethod.MICROSOFT)
                    }
                ) {
                    Text("微软正版账号注册")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        showRegisterMethodDialog = false
                        onOpenRegister(RegisterMethod.STANDARD)
                    }
                ) {
                    Text("普通账号注册")
                }
            }
        )
    }
}

@Composable
private fun LoginSubmitButton(
    isLoading: Boolean,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .width(96.dp)
            .height(42.dp),
        enabled = !isLoading,
        shape = RoundedCornerShape(percent = 50),
        colors = ButtonDefaults.textButtonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.primary,
            disabledContentColor = MaterialTheme.colorScheme.onPrimary
        )
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = MaterialTheme.colorScheme.onPrimary,
                strokeWidth = 2.dp
            )
        } else {
            Text(
                text = "\uF2F6",
                fontFamily = IconFontFamily,
                fontSize = 18.sp
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("登录", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
