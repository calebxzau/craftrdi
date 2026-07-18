package calebxzau.craftrdi.client.screen.login

import calebxzau.craftrdi.client.account.AccountAuthCoordinator
import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.database.SavedAccount
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.hwspec.HwSpecSource
import calebxzau.craftrdi.client.serverapi.AccountApi
import calebxzau.craftrdi.client.serverapi.ApiFailureKind
import calebxzau.craftrdi.client.serverapi.ApiResult
import calebxzau.craftrdi.shared.model.account.AccountClothDto
import calebxzau.craftrdi.shared.model.account.AccountDto
import calebxzau.craftrdi.shared.model.account.AccountLoginRequest
import calebxzau.craftrdi.shared.model.account.AccountLoginResponse
import calebxzau.craftrdi.shared.model.account.AccountProfileUpdateRequest
import calebxzau.craftrdi.shared.model.account.AccountRegisterRequest
import calebxzau.craftrdi.shared.model.account.AccountDeleteRequest
import calebxzau.craftrdi.shared.model.system.HwSpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {
    @Test
    fun sendsHardwareSpecWithLoginRequest() = runViewModelTest {
        val api = FakeAccountApi(ApiResult.Success(loginResponse()))
        val hardwareSpec = hwSpec()
        val viewModel = createViewModel(
            api = api,
            hwSpecSource = HwSpecSource { Result.success(hardwareSpec) }
        )

        viewModel.onAccountChanged("player")
        viewModel.onPasswordChanged("secret")
        viewModel.login()
        advanceUntilIdle()

        assertEquals(hardwareSpec, api.requests.single().hwSpec)
    }

    @Test
    fun observesBackgroundAutomaticLoginWithoutEmittingPageSuccess() = runViewModelTest {
        val savedAccount = savedAccount()
        val savedAccountStore = FakeSavedAccountStore(listOf(savedAccount))
        val api = FakeAccountApi(ApiResult.Success(loginResponse(name = "Canonical")))
        val viewModel = createViewModel(
            autoLogin = true,
            api = api,
            savedAccountStore = savedAccountStore
        )
        advanceUntilIdle()

        assertEquals(AccountLoginRequest(savedAccount.qq, savedAccount.password), api.requests.single())
        assertEquals(savedAccount.qq, viewModel.state.value.account)
        assertEquals(savedAccount.password, viewModel.state.value.password)
        assertEquals(
            SavedAccount(
                qq = "123456",
                name = "Canonical",
                password = savedAccount.password,
                lastSuccessAt = 500,
                isLastLogged = true
            ),
            savedAccountStore.recorded.single()
        )
        assertNull(withTimeoutOrNull(1) { viewModel.events.first() })
    }

    @Test
    fun loginScreenLoadsHistoryWithoutStartingLogin() = runViewModelTest {
        val savedAccount = savedAccount()
        val api = FakeAccountApi(ApiResult.Success(loginResponse()))
        val viewModel = createViewModel(
            autoLogin = false,
            api = api,
            savedAccountStore = FakeSavedAccountStore(listOf(savedAccount))
        )
        advanceUntilIdle()

        assertEquals(listOf(savedAccount), viewModel.state.value.savedAccounts)
        assertTrue(api.requests.isEmpty())
        assertEquals("", viewModel.state.value.account)
    }

    @Test
    fun manualInputPreventsLateDatabaseReadFromStartingAutoLogin() = runViewModelTest {
        val listResult = CompletableDeferred<Result<List<SavedAccount>>>()
        val api = FakeAccountApi(ApiResult.Success(loginResponse()))
        val viewModel = createViewModel(
            autoLogin = true,
            api = api,
            savedAccountStore = FakeSavedAccountStore(deferredListResult = listResult)
        )

        viewModel.onAccountChanged("manual-user")
        viewModel.onPasswordChanged("manual-password")
        viewModel.login()
        listResult.complete(Result.success(listOf(savedAccount())))
        advanceUntilIdle()

        assertEquals(
            listOf(AccountLoginRequest("manual-user", "manual-password")),
            api.requests
        )
        assertEquals("manual-user", viewModel.state.value.account)
    }

    @Test
    fun databaseReadFailureSkipsAutoLoginAndAllowsManualLogin() = runViewModelTest {
        val api = FakeAccountApi(ApiResult.Success(loginResponse()))
        val viewModel = createViewModel(
            autoLogin = true,
            api = api,
            savedAccountStore = FakeSavedAccountStore(
                listResult = Result.failure(IllegalStateException("broken database"))
            )
        )
        advanceUntilIdle()

        assertTrue(api.requests.isEmpty())
        assertFalse(viewModel.state.value.isLoading)
        assertEquals(
            "无法读取本地账号记录",
            assertIs<LoginEvent.Message>(viewModel.events.first()).text
        )
    }

    @Test
    fun localSaveFailureStillReturnsLoginSuccessWithWarning() = runViewModelTest {
        val savedAccountStore = FakeSavedAccountStore(
            recordResult = Result.failure(IllegalStateException("disk failed"))
        )
        val viewModel = createViewModel(
            api = FakeAccountApi(ApiResult.Success(loginResponse())),
            savedAccountStore = savedAccountStore
        )
        viewModel.onAccountChanged("player")
        viewModel.onPasswordChanged("secret")

        viewModel.login()
        advanceUntilIdle()

        val event = assertIs<LoginEvent.Success>(viewModel.events.first())
        assertEquals("登录成功，但本地账号保存失败", event.warning)
    }

    @Test
    fun cancelStopsAutomaticLoginAndKeepsCredentials() = runViewModelTest {
        val result = CompletableDeferred<ApiResult<AccountLoginResponse>>()
        val api = DeferredAccountApi(result)
        val savedAccount = savedAccount()
        val viewModel = createViewModel(
            autoLogin = true,
            api = api,
            savedAccountStore = FakeSavedAccountStore(listOf(savedAccount))
        )

        assertTrue(viewModel.state.value.isAutoLogin)
        viewModel.cancelAutoLogin()
        advanceUntilIdle()

        assertFalse(viewModel.state.value.isLoading)
        assertFalse(viewModel.state.value.isAutoLogin)
        assertEquals(savedAccount.qq, viewModel.state.value.account)
        assertEquals(savedAccount.password, viewModel.state.value.password)
        assertEquals(1, api.requestCount)
    }

    @Test
    fun cancelDuringLocalSaveDoesNotLeaveAnAuthenticatedSession() = runViewModelTest {
        val recordResult = CompletableDeferred<Result<Unit>>()
        val savedAccountStore = FakeSavedAccountStore(
            accounts = listOf(savedAccount()),
            deferredRecordResult = recordResult
        )
        val sessionStore = AccountSessionStore()
        val viewModel = createViewModel(
            autoLogin = true,
            api = FakeAccountApi(ApiResult.Success(loginResponse())),
            sessionStore = sessionStore,
            savedAccountStore = savedAccountStore
        )

        assertTrue(viewModel.state.value.isAutoLogin)
        assertNull(sessionStore.session.value)

        viewModel.cancelAutoLogin()
        advanceUntilIdle()

        assertNull(sessionStore.session.value)
        assertFalse(viewModel.state.value.isLoading)
    }

    @Test
    fun selectsAndDeletesSavedAccountWithoutTouchingServer() = runViewModelTest {
        val first = savedAccount(qq = "10001", name = "First", password = "first")
        val second = savedAccount(qq = "10002", name = "Second", password = "second")
        val savedAccountStore = FakeSavedAccountStore(listOf(first, second))
        val api = FakeAccountApi(ApiResult.Success(loginResponse()))
        val viewModel = createViewModel(false, api, savedAccountStore = savedAccountStore)
        advanceUntilIdle()

        viewModel.selectSavedAccount(first)
        assertEquals(first.qq, viewModel.state.value.account)
        assertEquals(first.password, viewModel.state.value.password)

        viewModel.deleteSavedAccount(first.qq)
        advanceUntilIdle()

        assertEquals(listOf(first.qq), savedAccountStore.deleted)
        assertEquals("", viewModel.state.value.account)
        assertEquals("", viewModel.state.value.password)
        assertEquals(listOf(second), viewModel.state.value.savedAccounts)
        assertTrue(api.requests.isEmpty())
        assertEquals("已删除", assertIs<LoginEvent.Message>(viewModel.events.first()).text)
    }

    @Test
    fun validatesRequiredFieldsWithoutCallingApi() = runViewModelTest {
        val api = FakeAccountApi(ApiResult.Success(loginResponse()))
        val viewModel = createViewModel(api = api)

        viewModel.onAccountChanged("   ")
        viewModel.login()

        assertEquals("请输入账号", viewModel.state.value.accountError)
        assertEquals("请输入密码", viewModel.state.value.passwordError)
        assertEquals(0, api.requests.size)
    }

    @Test
    fun trimsAccountPreservesPasswordAndStoresSuccessfulSession() = runViewModelTest {
        val response = loginResponse(name = "new-player")
        val api = FakeAccountApi(ApiResult.Success(response))
        val sessionStore = AccountSessionStore()
        val savedAccountStore = FakeSavedAccountStore()
        val viewModel = createViewModel(
            api = api,
            sessionStore = sessionStore,
            savedAccountStore = savedAccountStore
        )

        viewModel.onAccountChanged("  new-player  ")
        viewModel.onPasswordChanged(" secret ")
        viewModel.login()
        advanceUntilIdle()

        assertEquals(AccountLoginRequest("new-player", " secret "), api.requests.single())
        assertEquals(response, sessionStore.session.value)
        assertEquals(" secret ", savedAccountStore.recorded.single().password)
        assertIs<LoginEvent.Success>(viewModel.events.first())
        assertFalse(viewModel.state.value.isLoading)
    }

    @Test
    fun emitsServerErrorWithoutReplacingExistingSession() = runViewModelTest {
        val oldSession = loginResponse(name = "old-player")
        val sessionStore = AccountSessionStore().apply { setLoggedIn(oldSession) }
        val api = FakeAccountApi(
            ApiResult.Failure(
                kind = ApiFailureKind.SERVER,
                message = "账号或密码错误",
                code = -401
            )
        )
        val viewModel = createViewModel(api = api, sessionStore = sessionStore)

        assertEquals("", viewModel.state.value.account)
        assertEquals("", viewModel.state.value.password)
        viewModel.onAccountChanged("old-player")
        viewModel.onPasswordChanged("wrong")
        viewModel.login()
        advanceUntilIdle()

        val event = assertIs<LoginEvent.Message>(viewModel.events.first())
        assertEquals("账号或密码错误", event.text)
        assertEquals(oldSession, sessionStore.session.value)
    }

    @Test
    fun preventsDuplicateLoginWhileRequestIsRunning() = runViewModelTest {
        val result = CompletableDeferred<ApiResult<AccountLoginResponse>>()
        val api = DeferredAccountApi(result)
        val viewModel = createViewModel(api = api)
        viewModel.onAccountChanged("player")
        viewModel.onPasswordChanged("secret")

        viewModel.login()
        viewModel.login()

        assertTrue(viewModel.state.value.isLoading)
        assertEquals(1, api.requestCount)

        result.complete(ApiResult.Success(loginResponse()))
        advanceUntilIdle()

        assertFalse(viewModel.state.value.isLoading)
        assertNull(viewModel.state.value.accountError)
        assertNull(viewModel.state.value.passwordError)
    }

    private fun runViewModelTest(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            block()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun TestScope.createViewModel(
        autoLogin: Boolean = false,
        api: AccountApi,
        sessionStore: AccountSessionStore = AccountSessionStore(),
        savedAccountStore: SavedAccountStore = FakeSavedAccountStore(),
        hwSpecSource: HwSpecSource = HwSpecSource { Result.failure(IllegalStateException("unavailable")) }
    ): LoginViewModel {
        val coordinator = AccountAuthCoordinator(
            accountApi = api,
            accountSessionStore = sessionStore,
            savedAccountStore = savedAccountStore,
            hwSpecSource = hwSpecSource,
            dispatcher = UnconfinedTestDispatcher(testScheduler),
            currentTimeMillis = { 500 },
        )
        val viewModel = LoginViewModel(coordinator, savedAccountStore)
        if (autoLogin) coordinator.startAutoLogin()
        return viewModel
    }

    private class FakeSavedAccountStore(
        accounts: List<SavedAccount> = emptyList(),
        var listResult: Result<List<SavedAccount>> = Result.success(accounts),
        var recordResult: Result<Unit> = Result.success(Unit),
        var deleteResult: Result<Unit> = Result.success(Unit),
        private val deferredListResult: CompletableDeferred<Result<List<SavedAccount>>>? = null,
        private val deferredRecordResult: CompletableDeferred<Result<Unit>>? = null
    ) : SavedAccountStore {
        private var accounts = accounts
        val recorded = mutableListOf<SavedAccount>()
        val deleted = mutableListOf<String>()

        override suspend fun list(): Result<List<SavedAccount>> =
            deferredListResult?.await() ?: listResult.map { accounts }

        override suspend fun recordSuccessfulLogin(account: SavedAccount): Result<Unit> {
            recorded += account
            return deferredRecordResult?.await() ?: recordResult
        }

        override suspend fun clearLastLogged(): Result<Unit> = Result.success(Unit)

        override suspend fun delete(qq: String): Result<Unit> {
            if (deleteResult.isSuccess) {
                deleted += qq
                accounts = accounts.filterNot { it.qq == qq }
                listResult = Result.success(accounts)
            }
            return deleteResult
        }
    }

    private class FakeAccountApi(
        private val result: ApiResult<AccountLoginResponse>
    ) : AccountApi {
        val requests = mutableListOf<AccountLoginRequest>()

        override suspend fun login(request: AccountLoginRequest): ApiResult<AccountLoginResponse> {
            requests += request
            return result
        }

        override suspend fun register(
            request: AccountRegisterRequest
        ): ApiResult<AccountLoginResponse> = error("Not used")

        override suspend fun updateProfile(
            token: String,
            request: AccountProfileUpdateRequest
        ): ApiResult<AccountDto> = error("Not used")

        override suspend fun deleteAccount(
            token: String,
            request: AccountDeleteRequest
        ): ApiResult<Unit> = error("Not used")
    }

    private class DeferredAccountApi(
        private val result: CompletableDeferred<ApiResult<AccountLoginResponse>>
    ) : AccountApi {
        var requestCount = 0

        override suspend fun login(request: AccountLoginRequest): ApiResult<AccountLoginResponse> {
            requestCount++
            return result.await()
        }

        override suspend fun register(
            request: AccountRegisterRequest
        ): ApiResult<AccountLoginResponse> = error("Not used")

        override suspend fun updateProfile(
            token: String,
            request: AccountProfileUpdateRequest
        ): ApiResult<AccountDto> = error("Not used")

        override suspend fun deleteAccount(
            token: String,
            request: AccountDeleteRequest
        ): ApiResult<Unit> = error("Not used")
    }

    companion object {
        private fun savedAccount(
            qq: String = "123456",
            name: String = "Saved",
            password: String = "secret"
        ) = SavedAccount(
            qq = qq,
            name = name,
            password = password,
            lastSuccessAt = 100,
            isLastLogged = true
        )

        private fun loginResponse(name: String = "player") = AccountLoginResponse(
            account = AccountDto(
                id = "account-id",
                name = name,
                qq = "123456",
                msid = null,
                cloth = AccountClothDto()
            ),
            token = "jwt-token"
        )

        private fun hwSpec() = HwSpec(
            model = "Manufacturer Model",
            os = "Windows 11",
            cpu = HwSpec.Cpu("CPU", 8, 16, 4_000_000_000),
            gpus = emptyList(),
            mems = emptyList(),
            disk = emptyList(),
            display = emptyList(),
            videoMode = listOf("1920x1080@60")
        )
    }
}
