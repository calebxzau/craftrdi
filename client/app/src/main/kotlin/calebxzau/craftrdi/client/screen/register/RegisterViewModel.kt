package calebxzau.craftrdi.client.screen.register

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.auth.MicrosoftAuthResult
import calebxzau.craftrdi.client.auth.MicrosoftAuthService
import calebxzau.craftrdi.client.auth.MicrosoftDeviceCode
import calebxzau.craftrdi.client.auth.MicrosoftMinecraftAccount
import calebxzau.craftrdi.client.database.SavedAccount
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.hwspec.HwSpecSource
import calebxzau.craftrdi.client.platform.ClipboardService
import calebxzau.craftrdi.client.platform.ExternalBrowser
import calebxzau.craftrdi.client.serverapi.AccountApi
import calebxzau.craftrdi.client.serverapi.ApiFailureKind
import calebxzau.craftrdi.client.serverapi.ApiResult
import calebxzau.craftrdi.client.serverapi.requiresMicrosoftReauthentication
import calebxzau.craftrdi.shared.model.account.AccountRegisterRequest
import calebxzau.craftrdi.shared.model.account.MsaCredentialsDto
import calebxzau.craftrdi.shared.model.account.passwordValidationError
import calebxzau.craftrdi.shared.model.account.playerNameValidationError
import calebxzau.craftrdi.shared.model.account.qqValidationError
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
enum class RegisterMethod {
    MICROSOFT,
    STANDARD
}

@Serializable
data class RegisterRoute(val method: RegisterMethod)

enum class MicrosoftAuthStage {
    NOT_REQUIRED,
    STARTING,
    WAITING_FOR_USER,
    AUTHENTICATED,
    FAILED
}

data class RegisterState(
    val method: RegisterMethod,
    val name: String = "",
    val qq: String = "",
    val password: String = "",
    val showPassword: Boolean = false,
    val nameError: String? = null,
    val qqError: String? = null,
    val passwordError: String? = null,
    val microsoftStage: MicrosoftAuthStage = if (method == RegisterMethod.MICROSOFT) {
        MicrosoftAuthStage.STARTING
    } else {
        MicrosoftAuthStage.NOT_REQUIRED
    },
    val deviceCode: MicrosoftDeviceCode? = null,
    val remainingSeconds: Int? = null,
    val microsoftAccount: MicrosoftMinecraftAccount? = null,
    val microsoftError: String? = null,
    val isSubmitting: Boolean = false
) {
    val showForm: Boolean
        get() = method == RegisterMethod.STANDARD || microsoftStage == MicrosoftAuthStage.AUTHENTICATED
}

sealed interface RegisterEvent {
    data class Success(val warning: String? = null) : RegisterEvent
    data class Message(val text: String) : RegisterEvent
}

class RegisterViewModel(
    method: RegisterMethod,
    private val microsoftAuthService: MicrosoftAuthService,
    private val accountApi: AccountApi,
    private val accountSessionStore: AccountSessionStore,
    private val savedAccountStore: SavedAccountStore,
    private val hwSpecSource: HwSpecSource,
    private val externalBrowser: ExternalBrowser,
    private val clipboardService: ClipboardService,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis
) : ViewModel() {
    private val mutableState = MutableStateFlow(RegisterState(method = method))
    private val eventChannel = Channel<RegisterEvent>(Channel.BUFFERED)
    private var authenticationJob: Job? = null
    private var countdownJob: Job? = null
    private var nameEditedByUser = false

    val state: StateFlow<RegisterState> = mutableState.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    init {
        if (method == RegisterMethod.MICROSOFT) {
            startMicrosoftAuthentication()
        }
    }

    fun onNameChanged(value: String) {
        nameEditedByUser = true
        mutableState.update { it.copy(name = value, nameError = null) }
    }

    fun onQqChanged(value: String) {
        mutableState.update { it.copy(qq = value, qqError = null) }
    }

    fun onPasswordChanged(value: String) {
        mutableState.update { it.copy(password = value, passwordError = null) }
    }

    fun togglePasswordVisibility() {
        mutableState.update { it.copy(showPassword = !it.showPassword) }
    }

    fun retryMicrosoftAuthentication() {
        if (mutableState.value.method == RegisterMethod.MICROSOFT) {
            startMicrosoftAuthentication()
        }
    }

    fun reopenMicrosoftLogin() {
        val url = mutableState.value.deviceCode?.directVerificationUrl ?: return
        openBrowser(url)
    }

    fun copyMicrosoftCode() {
        val code = mutableState.value.deviceCode?.userCode ?: return
        copy(code, "验证码已复制")
    }

    fun copyMicrosoftLoginUrl() {
        val url = mutableState.value.deviceCode?.verificationUrl ?: return
        copy(url, "登录链接已复制")
    }

    fun register() {
        val current = mutableState.value
        if (current.isSubmitting) return

        val name = current.name.trim()
        val qq = current.qq.trim()
        val nameError = playerNameValidationError(name)
        val qqError = qqValidationError(qq)
        val passwordError = passwordValidationError(current.password)
        mutableState.value = current.copy(
            name = name,
            qq = qq,
            nameError = nameError,
            qqError = qqError,
            passwordError = passwordError
        )
        if (nameError != null || qqError != null || passwordError != null) {
            return
        }

        val microsoftAccount = current.microsoftAccount
        if (current.method == RegisterMethod.MICROSOFT && microsoftAccount == null) {
            eventChannel.trySend(RegisterEvent.Message("请先完成微软账号登录"))
            return
        }

        mutableState.update { it.copy(isSubmitting = true) }
        viewModelScope.launch {
            try {
                val request = AccountRegisterRequest(
                    name = name,
                    qq = qq,
                    pwd = current.password,
                    msa = microsoftAccount?.let {
                        MsaCredentialsDto(uuid = it.uuid, accessToken = it.accessToken)
                    },
                    hwSpec = hwSpecSource.get().getOrNull()
                )
                when (val result = accountApi.register(request)) {
                    is ApiResult.Success -> {
                        val saved = savedAccountStore.recordSuccessfulLogin(
                            SavedAccount(
                                qq = result.data.account.qq,
                                name = result.data.account.name,
                                password = current.password,
                                lastSuccessAt = currentTimeMillis(),
                                isLastLogged = true
                            )
                        )
                        accountSessionStore.setLoggedIn(result.data)
                        eventChannel.trySend(
                            RegisterEvent.Success(
                                warning = saved.exceptionOrNull()?.let {
                                    "注册成功，但本地账号保存失败"
                                }
                            )
                        )
                    }

                    is ApiResult.Failure -> {
                        if (
                            mutableState.value.method == RegisterMethod.MICROSOFT &&
                            result.requiresMicrosoftReauthentication()
                        ) {
                            mutableState.update {
                                it.copy(
                                    microsoftStage = MicrosoftAuthStage.FAILED,
                                    deviceCode = null,
                                    remainingSeconds = null,
                                    microsoftAccount = null,
                                    microsoftError = result.message
                                )
                            }
                        }
                        val message = if (result.kind == ApiFailureKind.TIMEOUT) {
                            "注册请求超时，账号可能已经创建，请返回登录页尝试登录"
                        } else {
                            result.message
                        }
                        eventChannel.send(RegisterEvent.Message(message))
                    }
                }
            } finally {
                mutableState.update { it.copy(isSubmitting = false) }
            }
        }
    }

    private fun startMicrosoftAuthentication() {
        authenticationJob?.cancel()
        countdownJob?.cancel()
        mutableState.update {
            it.copy(
                microsoftStage = MicrosoftAuthStage.STARTING,
                deviceCode = null,
                remainingSeconds = null,
                microsoftAccount = null,
                microsoftError = null
            )
        }
        authenticationJob = viewModelScope.launch {
            when (val result = microsoftAuthService.authenticate(::onDeviceCode)) {
                is MicrosoftAuthResult.Success -> {
                    countdownJob?.cancel()
                    mutableState.update { current ->
                        current.copy(
                            name = if (nameEditedByUser) current.name else result.account.name,
                            microsoftStage = MicrosoftAuthStage.AUTHENTICATED,
                            deviceCode = null,
                            remainingSeconds = null,
                            microsoftAccount = result.account,
                            microsoftError = null
                        )
                    }
                }

                is MicrosoftAuthResult.Failure -> {
                    countdownJob?.cancel()
                    mutableState.update {
                        it.copy(
                            microsoftStage = MicrosoftAuthStage.FAILED,
                            deviceCode = null,
                            remainingSeconds = null,
                            microsoftAccount = null,
                            microsoftError = result.message
                        )
                    }
                }
            }
        }
    }

    private fun onDeviceCode(deviceCode: MicrosoftDeviceCode) {
        val expiresInSeconds = (
            (deviceCode.expiresAt.toEpochMilli() - System.currentTimeMillis() + 999) / 1_000
        ).coerceIn(0, MICROSOFT_LOGIN_TIMEOUT_SECONDS.toLong()).toInt()
        mutableState.update {
            it.copy(
                microsoftStage = MicrosoftAuthStage.WAITING_FOR_USER,
                deviceCode = deviceCode,
                remainingSeconds = expiresInSeconds,
                microsoftError = null
            )
        }
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            repeat(expiresInSeconds) {
                delay(1_000)
                mutableState.update { current ->
                    current.copy(
                        remainingSeconds = current.remainingSeconds?.let { seconds ->
                            (seconds - 1).coerceAtLeast(0)
                        }
                    )
                }
            }
        }
        openBrowser(deviceCode.directVerificationUrl)
    }

    private fun openBrowser(url: String) {
        externalBrowser.open(url).onFailure {
            eventChannel.trySend(RegisterEvent.Message("无法打开浏览器，请手动复制登录链接"))
        }
    }

    private fun copy(text: String, successMessage: String) {
        val message = clipboardService.copy(text).fold(
            onSuccess = { successMessage },
            onFailure = { "无法复制到剪贴板" }
        )
        eventChannel.trySend(RegisterEvent.Message(message))
    }

    companion object {
        private const val MICROSOFT_LOGIN_TIMEOUT_SECONDS = 10 * 60
    }
}
