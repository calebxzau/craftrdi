package calebxzau.craftrdi.client.screen.register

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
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
import calebxzau.craftrdi.client.ui.CircleIconButton
import calebxzau.craftrdi.client.ui.ScreenContentSize
import calebxzau.craftrdi.client.ui.ScreenContentSurface
import calebxzau.craftrdi.client.util.baseRoundCornerShape
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun RegisterScreen(
    method: RegisterMethod,
    onBack: () -> Unit,
    onRegisterSuccess: (String?) -> Unit,
    viewModel: RegisterViewModel = koinViewModel(parameters = { parametersOf(method) })
) {
    val state by viewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is RegisterEvent.Success -> onRegisterSuccess(event.warning)
                is RegisterEvent.Message -> snackbarHostState.showSnackbar(event.text)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ScreenContentSurface(
            size = ScreenContentSize.SMALL
        ) {
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
                RegisterHeader(
                    method = state.method,
                    enabled = !state.isSubmitting,
                    onBack = onBack
                )
                HorizontalDivider()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (state.method == RegisterMethod.MICROSOFT) {
                        MicrosoftRegistrationStatus(
                            state = state,
                            viewModel = viewModel
                        )
                    }
                    if (state.showForm) {
                        RegistrationForm(
                            state = state,
                            viewModel = viewModel
                        )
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
}

@Composable
private fun RegisterHeader(
    method: RegisterMethod,
    enabled: Boolean,
    onBack: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(modifier = Modifier.align(Alignment.CenterStart)) {
            CircleIconButton(
                icon = "\uF060",
                tooltip = "返回",
                showText = false,
                size = 36.dp,
                enabled = enabled,
                onClick = onBack
            )
        }
        Text(
            text = if (method == RegisterMethod.MICROSOFT) {
                "微软正版账号注册"
            } else {
                "普通账号注册"
            },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun MicrosoftRegistrationStatus(
    state: RegisterState,
    viewModel: RegisterViewModel
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        when (state.microsoftStage) {
            MicrosoftAuthStage.NOT_REQUIRED -> Unit
            MicrosoftAuthStage.STARTING -> {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                Text("正在请求微软登录...")
            }

            MicrosoftAuthStage.WAITING_FOR_USER -> {
                val deviceCode = state.deviceCode ?: return@Column
                Text(
                    text = "请在浏览器完成微软账号登录",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "剩余 ${formatRemainingTime(state.remainingSeconds ?: 0)}",
                    color = MaterialTheme.colorScheme.primary
                )
                Text("验证码", style = MaterialTheme.typography.labelLarge)
                SelectionContainer {
                    Text(
                        text = deviceCode.userCode,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                }
                SelectionContainer {
                    Text(
                        text = deviceCode.verificationUrl,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                }
                CircleIconButton(
                    icon = "\uF0C5",
                    label = "复制验证码",
                    size = 40.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    onClick = viewModel::copyMicrosoftCode
                )
                CircleIconButton(
                    icon = "\uF0C1",
                    label = "复制登录链接",
                    size = 40.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    bgColor = MaterialTheme.colorScheme.secondaryContainer,
                    iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = viewModel::copyMicrosoftLoginUrl
                )
                CircleIconButton(
                    icon = "\uF35D",
                    label = "重新打开浏览器",
                    size = 40.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    bgColor = MaterialTheme.colorScheme.tertiaryContainer,
                    iconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    onClick = viewModel::reopenMicrosoftLogin
                )
            }

            MicrosoftAuthStage.AUTHENTICATED -> {
                val account = state.microsoftAccount ?: return@Column
                Text(
                    text = "微软账号登录成功",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(account.name, style = MaterialTheme.typography.bodyLarge)
                SelectionContainer {
                    Text(account.uuid, style = MaterialTheme.typography.bodySmall)
                }
            }

            MicrosoftAuthStage.FAILED -> {
                Text(
                    text = state.microsoftError ?: "微软账号登录失败，请重试",
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center
                )
                CircleIconButton(
                    icon = "\uF2F1",
                    label = "重新登录微软账号",
                    size = 40.dp,
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    onClick = viewModel::retryMicrosoftAuthentication
                )
            }
        }
    }
}

@Composable
private fun RegistrationForm(
    state: RegisterState,
    viewModel: RegisterViewModel
) {
    val qqFocusRequester = remember { FocusRequester() }
    val passwordFocusRequester = remember { FocusRequester() }
    val enabled = !state.isSubmitting

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OutlinedTextField(
            value = state.name,
            onValueChange = viewModel::onNameChanged,
            label = { Text("昵称") },
            singleLine = true,
            enabled = enabled,
            isError = state.nameError != null,
            supportingText = state.nameError.asSupportingText(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { qqFocusRequester.requestFocus() }),
            shape = baseRoundCornerShape,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = state.qq,
            onValueChange = viewModel::onQqChanged,
            label = { Text("QQ号") },
            singleLine = true,
            enabled = enabled,
            isError = state.qqError != null,
            supportingText = state.qqError.asSupportingText(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next
            ),
            keyboardActions = KeyboardActions(onNext = { passwordFocusRequester.requestFocus() }),
            shape = baseRoundCornerShape,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(qqFocusRequester)
        )
        OutlinedTextField(
            value = state.password,
            onValueChange = viewModel::onPasswordChanged,
            label = { Text("密码") },
            singleLine = true,
            enabled = enabled,
            isError = state.passwordError != null,
            supportingText = state.passwordError.asSupportingText(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { viewModel.register() }),
            visualTransformation = if (state.showPassword) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            trailingIcon = {
                PasswordVisibilityIcon(
                    visible = state.showPassword,
                    enabled = enabled,
                    onClick = viewModel::togglePasswordVisibility
                )
            },
            shape = baseRoundCornerShape,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(passwordFocusRequester)
        )
        RegisterSubmitButton(
            isLoading = state.isSubmitting,
            onClick = viewModel::register
        )
    }
}

@Composable
private fun PasswordVisibilityIcon(
    visible: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = if (visible) "\uF06E" else "\uF070",
        fontFamily = IconFontFamily,
        fontSize = 16.sp,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(end = 8.dp)
            .clickable(enabled = enabled, onClick = onClick)
    )
}

@Composable
private fun RegisterSubmitButton(
    isLoading: Boolean,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .width(112.dp)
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
            Text("\uF234", fontFamily = IconFontFamily, fontSize = 18.sp)
            Spacer(modifier = Modifier.width(8.dp))
            Text("注册", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun formatRemainingTime(totalSeconds: Int): String =
    "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)

private fun String?.asSupportingText(): (@Composable () -> Unit)? =
    this?.let { message -> { Text(message) } }
