package calebxzau.craftrdi.client.screen.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.database.SavedAccount
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.serverapi.AccountApi
import calebxzau.craftrdi.client.serverapi.ApiResult
import calebxzau.craftrdi.shared.model.account.AccountLoginRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginState(
    val account: String = "",
    val password: String = "",
    val showPassword: Boolean = false,
    val accountError: String? = null,
    val passwordError: String? = null,
    val savedAccounts: List<SavedAccount> = emptyList(),
    val isLoading: Boolean = false,
    val isAutoLogin: Boolean = false
)

sealed interface LoginEvent {
    data class Success(val warning: String? = null) : LoginEvent
    data class Message(val text: String) : LoginEvent
}

class LoginViewModel(
    autoLogin: Boolean,
    private val accountApi: AccountApi,
    private val accountSessionStore: AccountSessionStore,
    private val savedAccountStore: SavedAccountStore,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis
) : ViewModel() {
    private val mutableState = MutableStateFlow(LoginState())
    private val eventChannel = Channel<LoginEvent>(Channel.BUFFERED)
    private var loginJob: Job? = null
    private var allowPendingAutoLogin = autoLogin

    val state: StateFlow<LoginState> = mutableState.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    init {
        loadSavedAccounts()
    }

    fun onAccountChanged(value: String) {
        allowPendingAutoLogin = false
        mutableState.update { it.copy(account = value, accountError = null) }
    }

    fun onPasswordChanged(value: String) {
        allowPendingAutoLogin = false
        mutableState.update { it.copy(password = value, passwordError = null) }
    }

    fun togglePasswordVisibility() {
        mutableState.update { it.copy(showPassword = !it.showPassword) }
    }

    fun selectSavedAccount(account: SavedAccount) {
        if (mutableState.value.isLoading) return
        allowPendingAutoLogin = false
        mutableState.update {
            it.copy(
                account = account.qq,
                password = account.password,
                accountError = null,
                passwordError = null
            )
        }
    }

    fun deleteSavedAccount(qq: String) {
        if (mutableState.value.isLoading) return
        allowPendingAutoLogin = false
        viewModelScope.launch {
            savedAccountStore.delete(qq).fold(
                onSuccess = {
                    mutableState.update { current ->
                        current.copy(
                            account = if (current.account == qq) "" else current.account,
                            password = if (current.account == qq) "" else current.password,
                            savedAccounts = current.savedAccounts.filterNot { it.qq == qq }
                        )
                    }
                    eventChannel.send(LoginEvent.Message("已删除"))
                },
                onFailure = {
                    eventChannel.send(LoginEvent.Message("删除本地账号失败"))
                }
            )
        }
    }

    fun login() {
        allowPendingAutoLogin = false
        startLogin(automatic = false)
    }

    fun cancelAutoLogin() {
        if (!mutableState.value.isAutoLogin) return
        allowPendingAutoLogin = false
        loginJob?.cancel()
    }

    private fun loadSavedAccounts() {
        viewModelScope.launch {
            val accounts = savedAccountStore.list().getOrElse {
                eventChannel.send(LoginEvent.Message("无法读取本地账号记录"))
                return@launch
            }
            mutableState.update { it.copy(savedAccounts = accounts) }
            if (!allowPendingAutoLogin) return@launch

            val lastAccount = accounts.firstOrNull(SavedAccount::isLastLogged) ?: return@launch

            mutableState.update {
                it.copy(account = lastAccount.qq, password = lastAccount.password)
            }
            startLogin(automatic = true)
        }
    }

    private fun startLogin(automatic: Boolean) {
        val current = mutableState.value
        if (current.isLoading) return

        val account = current.account.trim()
        val accountError = if (account.isEmpty()) "请输入账号" else null
        val passwordError = if (current.password.isEmpty()) "请输入密码" else null
        mutableState.value = current.copy(
            account = account,
            accountError = accountError,
            passwordError = passwordError
        )
        if (accountError != null || passwordError != null) return

        val password = current.password
        mutableState.update { it.copy(isLoading = true, isAutoLogin = automatic) }
        loginJob = viewModelScope.launch {
            try {
                when (val result = accountApi.login(AccountLoginRequest(account, password))) {
                    is ApiResult.Success -> {
                        val saved = savedAccountStore.recordSuccessfulLogin(
                            SavedAccount(
                                qq = result.data.account.qq,
                                name = result.data.account.name,
                                password = password,
                                lastSuccessAt = currentTimeMillis(),
                                isLastLogged = true
                            )
                        )
                        mutableState.update { it.copy(isAutoLogin = false) }
                        accountSessionStore.setLoggedIn(result.data)
                        eventChannel.trySend(
                            LoginEvent.Success(
                                warning = saved.exceptionOrNull()?.let {
                                    "登录成功，但本地账号保存失败"
                                }
                            )
                        )
                    }

                    is ApiResult.Failure -> eventChannel.send(LoginEvent.Message(result.message))
                }
            } finally {
                mutableState.update { it.copy(isLoading = false, isAutoLogin = false) }
            }
        }
    }
}
