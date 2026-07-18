package calebxzau.craftrdi.client.account

import calebxzau.craftrdi.client.database.SavedAccount
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.hwspec.HwSpecSource
import calebxzau.craftrdi.client.serverapi.AccountApi
import calebxzau.craftrdi.client.serverapi.ApiResult
import calebxzau.craftrdi.shared.model.account.AccountLoginRequest
import calebxzau.craftrdi.shared.model.account.AccountLoginResponse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class AccountLoginAttempt(
    val account: String,
    val password: String,
    val automatic: Boolean,
)

data class AccountAuthState(
    val activeLogin: AccountLoginAttempt? = null,
)

sealed interface AccountAuthEvent {
    data class LoginSucceeded(val warning: String? = null) : AccountAuthEvent
    data class LoginFailed(val message: String) : AccountAuthEvent
}

class AccountAuthCoordinator(
    private val accountApi: AccountApi,
    private val accountSessionStore: AccountSessionStore,
    private val savedAccountStore: SavedAccountStore,
    private val hwSpecSource: HwSpecSource,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val accountMutation = Mutex()
    private val mutableState = MutableStateFlow(AccountAuthState())
    private val mutableEvents = MutableSharedFlow<AccountAuthEvent>(extraBufferCapacity = 1)
    private var loginJob: Job? = null
    private var loginGeneration = 0L
    private var autoLoginStarted = false
    private var autoLoginCancelled = false

    val state: StateFlow<AccountAuthState> = mutableState.asStateFlow()
    val events: SharedFlow<AccountAuthEvent> = mutableEvents.asSharedFlow()

    @Synchronized
    fun startAutoLogin() {
        if (autoLoginStarted) return
        autoLoginStarted = true
        scope.launch {
            val account = savedAccountStore.list()
                .getOrNull()
                ?.firstOrNull(SavedAccount::isLastLogged)
                ?: return@launch
            synchronized(this@AccountAuthCoordinator) {
                if (!autoLoginCancelled) {
                    startLogin(account.qq, account.password, automatic = true)
                }
            }
        }
    }

    @Synchronized
    fun login(account: String, password: String) {
        if (mutableState.value.activeLogin != null) return
        startLogin(account, password, automatic = false)
    }

    @Synchronized
    fun cancelAutoLogin() {
        autoLoginCancelled = true
        if (mutableState.value.activeLogin?.automatic == true) {
            cancelCurrentLogin()
        }
    }

    suspend fun logout(): String? {
        synchronized(this) {
            autoLoginCancelled = true
            cancelCurrentLogin()
        }
        accountSessionStore.clear()
        return accountMutation.withLock {
            savedAccountStore.clearLastLogged().exceptionOrNull()?.let {
                "已退出登录，但自动登录记录清理失败"
            }
        }
    }

    override fun close() {
        scope.cancel()
    }

    @Synchronized
    private fun startLogin(account: String, password: String, automatic: Boolean) {
        if (mutableState.value.activeLogin != null) return
        val generation = ++loginGeneration
        mutableState.value = AccountAuthState(
            activeLogin = AccountLoginAttempt(account, password, automatic)
        )
        loginJob = scope.launch {
            try {
                val request = AccountLoginRequest(
                    usr = account,
                    pwd = password,
                    hwSpec = hwSpecSource.get().getOrNull(),
                )
                when (val result = accountApi.login(request)) {
                    is ApiResult.Success -> completeLogin(generation, password, automatic, result.data)
                    is ApiResult.Failure -> if (!automatic && isCurrent(generation)) {
                        mutableEvents.emit(AccountAuthEvent.LoginFailed(result.message))
                    }
                }
            } finally {
                synchronized(this@AccountAuthCoordinator) {
                    if (loginGeneration == generation) {
                        loginJob = null
                        mutableState.value = AccountAuthState()
                    }
                }
            }
        }
    }

    private suspend fun completeLogin(
        generation: Long,
        password: String,
        automatic: Boolean,
        response: AccountLoginResponse,
    ) {
        var warning: String? = null
        accountMutation.withLock {
            if (!isCurrent(generation)) return
            warning = savedAccountStore.recordSuccessfulLogin(
                SavedAccount(
                    qq = response.account.qq,
                    name = response.account.name,
                    password = password,
                    lastSuccessAt = currentTimeMillis(),
                    isLastLogged = true,
                )
            ).exceptionOrNull()?.let { "登录成功，但本地账号保存失败" }
            if (!isCurrent(generation)) return
            accountSessionStore.setLoggedIn(response)
        }
        if (!automatic && isCurrent(generation)) {
            mutableEvents.emit(AccountAuthEvent.LoginSucceeded(warning))
        }
    }

    @Synchronized
    private fun isCurrent(generation: Long): Boolean = loginGeneration == generation

    @Synchronized
    private fun cancelCurrentLogin() {
        loginGeneration++
        loginJob?.cancel()
        loginJob = null
        mutableState.value = AccountAuthState()
    }
}
