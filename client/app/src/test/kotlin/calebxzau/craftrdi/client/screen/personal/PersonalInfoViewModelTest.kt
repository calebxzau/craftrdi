package calebxzau.craftrdi.client.screen.personal

import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.database.SavedAccount
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.serverapi.AccountApi
import calebxzau.craftrdi.client.serverapi.ApiFailureKind
import calebxzau.craftrdi.client.serverapi.ApiResult
import calebxzau.craftrdi.shared.model.account.AccountClothDto
import calebxzau.craftrdi.shared.model.account.AccountDeleteRequest
import calebxzau.craftrdi.shared.model.account.AccountDto
import calebxzau.craftrdi.shared.model.account.AccountLoginRequest
import calebxzau.craftrdi.shared.model.account.AccountLoginResponse
import calebxzau.craftrdi.shared.model.account.AccountProfileUpdateRequest
import calebxzau.craftrdi.shared.model.account.AccountRegisterRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class PersonalInfoViewModelTest {
    @Test
    fun validatesNameBeforeSendingRequest() = runViewModelTest {
        val api = FakeAccountApi(ApiResult.Success(account("unused")))
        val viewModel = PersonalInfoViewModel(api, sessionStore(), FakeSavedAccountStore())

        viewModel.openRenameDialog()
        viewModel.onNameChanged("x")
        viewModel.submitName()

        assertEquals("昵称长度应在3~24，当前为1（一个汉字算两个）", viewModel.state.value.nameError)
        assertTrue(api.requests.isEmpty())
        assertTrue(viewModel.state.value.isRenameDialogOpen)
    }

    @Test
    fun doesNotSendRequestWhenNameIsUnchanged() = runViewModelTest {
        val api = FakeAccountApi(ApiResult.Success(account("unused")))
        val viewModel = PersonalInfoViewModel(api, sessionStore(), FakeSavedAccountStore())

        viewModel.openRenameDialog()
        viewModel.submitName()

        assertEquals("新昵称不能与当前昵称相同", viewModel.state.value.nameError)
        assertTrue(api.requests.isEmpty())
    }

    @Test
    fun updatesSessionAndClosesDialogAfterSuccessfulRename() = runViewModelTest {
        val updatedAccount = account("new_player")
        val api = FakeAccountApi(ApiResult.Success(updatedAccount))
        val sessionStore = sessionStore()
        val viewModel = PersonalInfoViewModel(api, sessionStore, FakeSavedAccountStore())

        viewModel.openRenameDialog()
        viewModel.onNameChanged("  new_player  ")
        viewModel.submitName()
        advanceUntilIdle()

        assertEquals(AccountProfileUpdateRequest(name = "new_player"), api.requests.single().second)
        assertEquals("jwt-token", api.requests.single().first)
        assertEquals(updatedAccount, sessionStore.session.value?.account)
        assertEquals("jwt-token", sessionStore.session.value?.token)
        assertFalse(viewModel.state.value.isRenameDialogOpen)
        assertIs<PersonalInfoEvent.NameUpdated>(viewModel.events.first())
    }

    @Test
    fun keepsDialogOpenAndSessionUnchangedWhenServerRejectsName() = runViewModelTest {
        val originalSession = loginResponse()
        val sessionStore = AccountSessionStore().apply { setLoggedIn(originalSession) }
        val api = FakeAccountApi(
            ApiResult.Failure(
                kind = ApiFailureKind.SERVER,
                message = "昵称被占用"
            )
        )
        val viewModel = PersonalInfoViewModel(api, sessionStore, FakeSavedAccountStore())

        viewModel.openRenameDialog()
        viewModel.onNameChanged("taken_name")
        viewModel.submitName()
        advanceUntilIdle()

        assertEquals(originalSession, sessionStore.session.value)
        assertTrue(viewModel.state.value.isRenameDialogOpen)
        assertEquals("昵称被占用", assertIs<PersonalInfoEvent.Message>(viewModel.events.first()).text)
        assertFalse(viewModel.state.value.isSubmitting)
    }

    @Test
    fun preventsDuplicateSubmissionWhileRequestIsRunning() = runViewModelTest {
        val result = CompletableDeferred<ApiResult<AccountDto>>()
        val api = DeferredAccountApi(result)
        val viewModel = PersonalInfoViewModel(api, sessionStore(), FakeSavedAccountStore())

        viewModel.openRenameDialog()
        viewModel.onNameChanged("new_player")
        viewModel.submitName()
        viewModel.submitName()

        assertTrue(viewModel.state.value.isSubmitting)
        assertEquals(1, api.requestCount)

        result.complete(ApiResult.Success(account("new_player")))
        advanceUntilIdle()

        assertFalse(viewModel.state.value.isSubmitting)
    }

    @Test
    fun doesNotOverwriteAnotherSessionWhenAccountChangesDuringRequest() = runViewModelTest {
        val result = CompletableDeferred<ApiResult<AccountDto>>()
        val api = DeferredAccountApi(result)
        val sessionStore = sessionStore()
        val viewModel = PersonalInfoViewModel(api, sessionStore, FakeSavedAccountStore())

        viewModel.openRenameDialog()
        viewModel.onNameChanged("new_player")
        viewModel.submitName()

        val replacementSession = AccountLoginResponse(
            account = account("other-player"),
            token = "other-token"
        )
        sessionStore.setLoggedIn(replacementSession)
        result.complete(ApiResult.Success(account("new_player")))
        advanceUntilIdle()

        assertEquals(replacementSession, sessionStore.session.value)
    }

    @Test
    fun deletesAccountClearsSessionAndRemovesSavedLogin() = runViewModelTest {
        val api = DeleteAccountApi(ApiResult.Success(Unit))
        val sessionStore = sessionStore()
        val savedAccountStore = FakeSavedAccountStore()
        val viewModel = PersonalInfoViewModel(api, sessionStore, savedAccountStore)

        viewModel.openDeleteDialog()
        viewModel.onDeletePasswordChanged("secret")
        viewModel.submitDeleteAccount()
        advanceUntilIdle()

        assertEquals("jwt-token", api.token)
        assertEquals(AccountDeleteRequest(pwd = "secret"), api.request)
        assertEquals(listOf("123456"), savedAccountStore.deletedAccounts)
        assertEquals(null, sessionStore.session.value)
        assertFalse(viewModel.state.value.isDeleteDialogOpen)
        assertEquals("", viewModel.state.value.deletePassword)
        assertEquals(null, assertIs<PersonalInfoEvent.AccountDeleted>(viewModel.events.first()).warning)
    }

    @Test
    fun requiresPasswordBeforeDeletingAccount() = runViewModelTest {
        val api = DeleteAccountApi(ApiResult.Success(Unit))
        val viewModel = PersonalInfoViewModel(api, sessionStore(), FakeSavedAccountStore())

        viewModel.openDeleteDialog()
        viewModel.submitDeleteAccount()

        assertEquals("请输入密码", viewModel.state.value.deletePasswordError)
        assertEquals(null, api.request)
    }

    @Test
    fun keepsSessionAndDialogWhenAccountDeletionFails() = runViewModelTest {
        val api = DeleteAccountApi(
            ApiResult.Failure(
                kind = ApiFailureKind.SERVER,
                message = "密码错误"
            )
        )
        val sessionStore = sessionStore()
        val savedAccountStore = FakeSavedAccountStore()
        val viewModel = PersonalInfoViewModel(api, sessionStore, savedAccountStore)

        viewModel.openDeleteDialog()
        viewModel.onDeletePasswordChanged("wrong")
        viewModel.submitDeleteAccount()
        advanceUntilIdle()

        assertEquals(loginResponse(), sessionStore.session.value)
        assertTrue(viewModel.state.value.isDeleteDialogOpen)
        assertFalse(viewModel.state.value.isSubmitting)
        assertTrue(savedAccountStore.deletedAccounts.isEmpty())
        assertEquals("密码错误", assertIs<PersonalInfoEvent.Message>(viewModel.events.first()).text)
    }

    @Test
    fun preventsDuplicateAccountDeletionWhileRequestIsRunning() = runViewModelTest {
        val result = CompletableDeferred<ApiResult<Unit>>()
        val api = DeferredDeleteAccountApi(result)
        val viewModel = PersonalInfoViewModel(api, sessionStore(), FakeSavedAccountStore())

        viewModel.openDeleteDialog()
        viewModel.onDeletePasswordChanged("secret")
        viewModel.submitDeleteAccount()
        viewModel.submitDeleteAccount()
        viewModel.closeDeleteDialog()

        assertEquals(1, api.requestCount)
        assertTrue(viewModel.state.value.isDeleteDialogOpen)

        result.complete(ApiResult.Success(Unit))
        advanceUntilIdle()
    }

    @Test
    fun logsOutWhenSavedLoginCleanupFailsAfterAccountDeletion() = runViewModelTest {
        val sessionStore = sessionStore()
        val viewModel = PersonalInfoViewModel(
            DeleteAccountApi(ApiResult.Success(Unit)),
            sessionStore,
            FakeSavedAccountStore(deleteResult = Result.failure(IllegalStateException("disk error")))
        )

        viewModel.openDeleteDialog()
        viewModel.onDeletePasswordChanged("secret")
        viewModel.submitDeleteAccount()
        advanceUntilIdle()

        assertEquals(null, sessionStore.session.value)
        assertEquals(
            "账号已删除，但本地登录记录清理失败",
            assertIs<PersonalInfoEvent.AccountDeleted>(viewModel.events.first()).warning
        )
    }

    private fun runViewModelTest(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            block()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class FakeAccountApi(
        private val result: ApiResult<AccountDto>
    ) : AccountApi {
        val requests = mutableListOf<Pair<String, AccountProfileUpdateRequest>>()

        override suspend fun updateProfile(
            token: String,
            request: AccountProfileUpdateRequest
        ): ApiResult<AccountDto> {
            requests += token to request
            return result
        }

        override suspend fun login(request: AccountLoginRequest): ApiResult<AccountLoginResponse> = error("Not used")
        override suspend fun register(request: AccountRegisterRequest): ApiResult<AccountLoginResponse> = error("Not used")
        override suspend fun deleteAccount(token: String, request: AccountDeleteRequest): ApiResult<Unit> = error("Not used")
    }

    private class DeferredAccountApi(
        private val result: CompletableDeferred<ApiResult<AccountDto>>
    ) : AccountApi {
        var requestCount = 0

        override suspend fun updateProfile(
            token: String,
            request: AccountProfileUpdateRequest
        ): ApiResult<AccountDto> {
            requestCount++
            return result.await()
        }

        override suspend fun login(request: AccountLoginRequest): ApiResult<AccountLoginResponse> = error("Not used")
        override suspend fun register(request: AccountRegisterRequest): ApiResult<AccountLoginResponse> = error("Not used")
        override suspend fun deleteAccount(token: String, request: AccountDeleteRequest): ApiResult<Unit> = error("Not used")
    }

    private class DeleteAccountApi(
        private val result: ApiResult<Unit>
    ) : AccountApi {
        var token: String? = null
        var request: AccountDeleteRequest? = null

        override suspend fun deleteAccount(
            token: String,
            request: AccountDeleteRequest
        ): ApiResult<Unit> {
            this.token = token
            this.request = request
            return result
        }

        override suspend fun login(request: AccountLoginRequest): ApiResult<AccountLoginResponse> = error("Not used")
        override suspend fun register(request: AccountRegisterRequest): ApiResult<AccountLoginResponse> = error("Not used")
        override suspend fun updateProfile(token: String, request: AccountProfileUpdateRequest): ApiResult<AccountDto> = error("Not used")
    }

    private class DeferredDeleteAccountApi(
        private val result: CompletableDeferred<ApiResult<Unit>>
    ) : AccountApi {
        var requestCount = 0

        override suspend fun deleteAccount(
            token: String,
            request: AccountDeleteRequest
        ): ApiResult<Unit> {
            requestCount++
            return result.await()
        }

        override suspend fun login(request: AccountLoginRequest): ApiResult<AccountLoginResponse> = error("Not used")
        override suspend fun register(request: AccountRegisterRequest): ApiResult<AccountLoginResponse> = error("Not used")
        override suspend fun updateProfile(token: String, request: AccountProfileUpdateRequest): ApiResult<AccountDto> = error("Not used")
    }

    private class FakeSavedAccountStore(
        private val deleteResult: Result<Unit> = Result.success(Unit)
    ) : SavedAccountStore {
        val deletedAccounts = mutableListOf<String>()

        override suspend fun list(): Result<List<SavedAccount>> = Result.success(emptyList())
        override suspend fun recordSuccessfulLogin(account: SavedAccount): Result<Unit> = Result.success(Unit)
        override suspend fun clearLastLogged(): Result<Unit> = Result.success(Unit)
        override suspend fun delete(qq: String): Result<Unit> {
            deletedAccounts += qq
            return deleteResult
        }
    }

    companion object {
        private fun sessionStore() = AccountSessionStore().apply { setLoggedIn(loginResponse()) }

        private fun loginResponse() = AccountLoginResponse(
            account = account("player"),
            token = "jwt-token"
        )

        private fun account(name: String) = AccountDto(
            id = "account-id",
            name = name,
            qq = "123456",
            msid = null,
            cloth = AccountClothDto()
        )
    }
}
