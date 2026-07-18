package calebxzau.craftrdi.client.account

import calebxzau.craftrdi.client.database.SavedAccount
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.hwspec.HwSpecSource
import calebxzau.craftrdi.client.serverapi.AccountApi
import calebxzau.craftrdi.client.serverapi.ApiResult
import calebxzau.craftrdi.shared.model.account.AccountClothDto
import calebxzau.craftrdi.shared.model.account.AccountDeleteRequest
import calebxzau.craftrdi.shared.model.account.AccountDto
import calebxzau.craftrdi.shared.model.account.AccountLoginRequest
import calebxzau.craftrdi.shared.model.account.AccountLoginResponse
import calebxzau.craftrdi.shared.model.account.AccountProfileUpdateRequest
import calebxzau.craftrdi.shared.model.account.AccountRegisterRequest
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AccountAuthCoordinatorTest {
    @Test
    fun automaticallyLogsInTheLastLoggedAccount() = runTest {
        val store = FakeSavedAccountStore(
            accounts = listOf(savedAccount(isLastLogged = true))
        )
        val sessionStore = AccountSessionStore()
        val api = FakeAccountApi { ApiResult.Success(loginResponse()) }
        val coordinator = coordinator(api, sessionStore, store)

        coordinator.startAutoLogin()
        coordinator.startAutoLogin()
        advanceUntilIdle()

        assertEquals("123456", api.requests.single().usr)
        assertEquals(loginResponse(), sessionStore.session.value)
        assertEquals("123456", store.recorded.single().qq)
        assertNull(coordinator.state.value.activeLogin)
        coordinator.close()
    }

    @Test
    fun automaticLoginFailureIsSilentAndKeepsTheMarker() = runTest {
        val store = FakeSavedAccountStore(
            accounts = listOf(savedAccount(isLastLogged = true))
        )
        val sessionStore = AccountSessionStore()
        val coordinator = coordinator(
            api = FakeAccountApi {
                ApiResult.Failure(
                    kind = calebxzau.craftrdi.client.serverapi.ApiFailureKind.NETWORK,
                    message = "offline",
                )
            },
            sessionStore = sessionStore,
            store = store,
        )

        coordinator.startAutoLogin()
        advanceUntilIdle()

        assertNull(sessionStore.session.value)
        assertEquals(0, store.clearCount)
        assertNull(withTimeoutOrNull(1) { coordinator.events.first() })
        coordinator.close()
    }

    @Test
    fun cancellingAutomaticLoginAllowsManualLogin() = runTest {
        var requestCount = 0
        val api = FakeAccountApi {
            requestCount++
            if (requestCount == 1) awaitCancellation()
            ApiResult.Success(loginResponse(name = "Manual"))
        }
        val sessionStore = AccountSessionStore()
        val coordinator = coordinator(
            api = api,
            sessionStore = sessionStore,
            store = FakeSavedAccountStore(listOf(savedAccount(isLastLogged = true)))
        )

        coordinator.startAutoLogin()
        runCurrent()
        assertTrue(coordinator.state.value.activeLogin?.automatic == true)

        coordinator.cancelAutoLogin()
        coordinator.login("654321", "manual-password")
        advanceUntilIdle()

        assertEquals(listOf("123456", "654321"), api.requests.map(AccountLoginRequest::usr))
        assertEquals("Manual", sessionStore.session.value?.account?.name)
        assertFalse(coordinator.state.value.activeLogin?.automatic == true)
        coordinator.close()
    }

    @Test
    fun logoutAlwaysClearsSessionAndReportsMarkerFailure() = runTest {
        val sessionStore = AccountSessionStore().apply { setLoggedIn(loginResponse()) }
        val store = FakeSavedAccountStore(
            accounts = listOf(savedAccount(isLastLogged = true)),
            clearResult = Result.failure(IllegalStateException("disk failed"))
        )
        val coordinator = coordinator(FakeAccountApi(), sessionStore, store)

        val warning = coordinator.logout()

        assertNull(sessionStore.session.value)
        assertEquals("已退出登录，但自动登录记录清理失败", warning)
        assertEquals(1, store.clearCount)
        coordinator.close()
    }

    private fun TestScope.coordinator(
        api: AccountApi,
        sessionStore: AccountSessionStore,
        store: SavedAccountStore
    ) = AccountAuthCoordinator(
        accountApi = api,
        accountSessionStore = sessionStore,
        savedAccountStore = store,
        hwSpecSource = HwSpecSource { Result.failure(IllegalStateException("unavailable")) },
        dispatcher = StandardTestDispatcher(testScheduler),
        currentTimeMillis = { 500 }
    )

    private class FakeAccountApi(
        private val loginHandler: suspend (AccountLoginRequest) -> ApiResult<AccountLoginResponse> = {
            error("Not used")
        }
    ) : AccountApi {
        val requests = mutableListOf<AccountLoginRequest>()

        override suspend fun login(request: AccountLoginRequest): ApiResult<AccountLoginResponse> {
            requests += request
            return loginHandler(request)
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

    private class FakeSavedAccountStore(
        private val accounts: List<SavedAccount> = emptyList(),
        private val clearResult: Result<Unit> = Result.success(Unit)
    ) : SavedAccountStore {
        val recorded = mutableListOf<SavedAccount>()
        var clearCount = 0

        override suspend fun list(): Result<List<SavedAccount>> = Result.success(accounts)

        override suspend fun recordSuccessfulLogin(account: SavedAccount): Result<Unit> {
            recorded += account
            return Result.success(Unit)
        }

        override suspend fun clearLastLogged(): Result<Unit> {
            clearCount++
            return clearResult
        }

        override suspend fun delete(qq: String): Result<Unit> = Result.success(Unit)
    }

    private companion object {
        fun savedAccount(isLastLogged: Boolean) = SavedAccount(
            qq = "123456",
            name = "Player",
            password = "secret",
            lastSuccessAt = 100,
            isLastLogged = isLastLogged
        )

        fun loginResponse(name: String = "Player") = AccountLoginResponse(
            account = AccountDto(
                id = "account-id",
                name = name,
                qq = "123456",
                msid = null,
                cloth = AccountClothDto()
            ),
            token = "jwt-token"
        )
    }
}
