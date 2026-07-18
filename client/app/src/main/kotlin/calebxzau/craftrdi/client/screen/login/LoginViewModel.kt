package calebxzau.craftrdi.client.screen.login

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.account.AccountAuthCoordinator
import calebxzau.craftrdi.client.account.AccountAuthEvent
import calebxzau.craftrdi.client.database.SavedAccount
import calebxzau.craftrdi.client.database.SavedAccountStore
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
    private val authCoordinator: AccountAuthCoordinator,
    private val savedAccountStore: SavedAccountStore,
) : ViewModel() {
    private val mutableState = MutableStateFlow(LoginState())
    private val eventChannel = Channel<LoginEvent>(Channel.BUFFERED)

    val state: StateFlow<LoginState> = mutableState.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    init {
        observeAuthentication()
        loadSavedAccounts()
    }

    fun onAccountChanged(value: String) {
        authCoordinator.cancelAutoLogin()
        mutableState.update { it.copy(account = value, accountError = null) }
    }

    fun onPasswordChanged(value: String) {
        authCoordinator.cancelAutoLogin()
        mutableState.update { it.copy(password = value, passwordError = null) }
    }

    fun togglePasswordVisibility() {
        mutableState.update { it.copy(showPassword = !it.showPassword) }
    }

    fun selectSavedAccount(account: SavedAccount) {
        val current = mutableState.value
        if (current.isLoading && !current.isAutoLogin) return
        authCoordinator.cancelAutoLogin()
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
        val current = mutableState.value
        if (current.isLoading && !current.isAutoLogin) return
        authCoordinator.cancelAutoLogin()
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
        val current = mutableState.value
        if (current.isLoading) return

        val account = current.account.trim()
        val accountError = if (account.isEmpty()) "请输入账号" else null
        val passwordError = if (current.password.isEmpty()) "请输入密码" else null
        mutableState.value = current.copy(
            account = account,
            accountError = accountError,
            passwordError = passwordError,
        )
        if (accountError == null && passwordError == null) {
            authCoordinator.login(account, current.password)
        }
    }

    fun cancelAutoLogin() {
        authCoordinator.cancelAutoLogin()
    }

    private fun loadSavedAccounts() {
        viewModelScope.launch {
            val accounts = savedAccountStore.list().getOrElse {
                eventChannel.send(LoginEvent.Message("无法读取本地账号记录"))
                return@launch
            }
            mutableState.update { it.copy(savedAccounts = accounts) }
        }
    }

    private fun observeAuthentication() {
        viewModelScope.launch {
            authCoordinator.state.collect { authState ->
                val attempt = authState.activeLogin
                mutableState.update { current ->
                    current.copy(
                        account = if (attempt?.automatic == true) attempt.account else current.account,
                        password = if (attempt?.automatic == true) attempt.password else current.password,
                        isLoading = attempt != null,
                        isAutoLogin = attempt?.automatic == true,
                    )
                }
            }
        }
        viewModelScope.launch {
            authCoordinator.events.collect { event ->
                when (event) {
                    is AccountAuthEvent.LoginSucceeded -> {
                        eventChannel.send(LoginEvent.Success(event.warning))
                    }

                    is AccountAuthEvent.LoginFailed -> {
                        eventChannel.send(LoginEvent.Message(event.message))
                    }
                }
            }
        }
    }
}
