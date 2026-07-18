package calebxzau.craftrdi.client.screen.register

import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.auth.MicrosoftAuthFailureKind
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
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RegisterViewModelTest {
    @Test
    fun sendsHardwareSpecWithRegistrationRequest() = runViewModelTest {
        val hardwareSpec = hwSpec()
        val accountApi = FakeAccountApi { ApiResult.Success(loginResponse()) }
        val viewModel = createViewModel(
            method = RegisterMethod.STANDARD,
            accountApi = accountApi,
            hwSpecSource = HwSpecSource { Result.success(hardwareSpec) }
        )

        fillValidForm(viewModel)
        viewModel.register()
        advanceUntilIdle()

        assertEquals(hardwareSpec, accountApi.requests.single().hwSpec)
    }

    @Test
    fun standardRegistrationSkipsMicrosoftAndStoresSession() = runViewModelTest {
        val microsoftAuth = FakeMicrosoftAuthService()
        val response = loginResponse("standard_player")
        val accountApi = FakeAccountApi { ApiResult.Success(response) }
        val sessionStore = AccountSessionStore()
        val savedAccountStore = FakeSavedAccountStore()
        val viewModel = createViewModel(
            method = RegisterMethod.STANDARD,
            microsoftAuth = microsoftAuth,
            accountApi = accountApi,
            sessionStore = sessionStore,
            savedAccountStore = savedAccountStore
        )

        fillValidForm(viewModel, name = " standard_player ")
        viewModel.register()
        advanceUntilIdle()

        assertEquals(0, microsoftAuth.requestCount)
        assertNull(accountApi.requests.single().msa)
        assertEquals("standard_player", accountApi.requests.single().name)
        assertEquals(response, sessionStore.session.value)
        assertEquals(
            SavedAccount(
                qq = response.account.qq,
                name = response.account.name,
                password = "secret",
                lastSuccessAt = 500,
                isLastLogged = true
            ),
            savedAccountStore.recorded.single()
        )
        assertIs<RegisterEvent.Success>(viewModel.events.first())
    }

    @Test
    fun localSaveFailureStillReturnsRegistrationSuccessWithWarning() = runViewModelTest {
        val response = loginResponse("standard_player")
        val savedAccountStore = FakeSavedAccountStore(
            recordResult = Result.failure(IllegalStateException("disk failed"))
        )
        val viewModel = createViewModel(
            method = RegisterMethod.STANDARD,
            accountApi = FakeAccountApi { ApiResult.Success(response) },
            savedAccountStore = savedAccountStore
        )
        fillValidForm(viewModel)

        viewModel.register()
        advanceUntilIdle()

        val event = assertIs<RegisterEvent.Success>(viewModel.events.first())
        assertEquals("注册成功，但本地账号保存失败", event.warning)
    }

    @Test
    fun validatesRegistrationFieldsBeforeCallingServer() = runViewModelTest {
        val accountApi = FakeAccountApi { ApiResult.Success(loginResponse()) }
        val viewModel = createViewModel(RegisterMethod.STANDARD, accountApi = accountApi)

        viewModel.onNameChanged("x!")
        viewModel.onQqChanged("12")
        viewModel.onPasswordChanged("short")
        viewModel.register()

        assertEquals("昵称只能包含字母数字汉字_", viewModel.state.value.nameError)
        assertEquals("QQ号格式不正确", viewModel.state.value.qqError)
        assertEquals("密码长度须在6~16个字符", viewModel.state.value.passwordError)
        assertTrue(accountApi.requests.isEmpty())
    }

    @Test
    fun microsoftRegistrationStartsAutomaticallyAndOpensBrowser() = runViewModelTest {
        val authResult = CompletableDeferred<MicrosoftAuthResult>()
        val microsoftAuth = FakeMicrosoftAuthService(deviceCode, authResult)
        val browser = FakeExternalBrowser()
        val clipboard = FakeClipboardService()
        val viewModel = createViewModel(
            method = RegisterMethod.MICROSOFT,
            microsoftAuth = microsoftAuth,
            browser = browser,
            clipboard = clipboard
        )
        runCurrent()

        assertEquals(1, microsoftAuth.requestCount)
        assertEquals(MicrosoftAuthStage.WAITING_FOR_USER, viewModel.state.value.microsoftStage)
        assertEquals(600, viewModel.state.value.remainingSeconds)
        assertEquals(listOf(deviceCode.directVerificationUrl), browser.openedUrls)

        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(599, viewModel.state.value.remainingSeconds)

        viewModel.copyMicrosoftCode()
        assertEquals(listOf(deviceCode.userCode), clipboard.copiedText)
        assertEquals("验证码已复制", assertIs<RegisterEvent.Message>(viewModel.events.first()).text)

        authResult.complete(MicrosoftAuthResult.Success(microsoftAccount))
        advanceUntilIdle()

        assertEquals(MicrosoftAuthStage.AUTHENTICATED, viewModel.state.value.microsoftStage)
        assertEquals("MinecraftName", viewModel.state.value.name)
        assertEquals(microsoftAccount, viewModel.state.value.microsoftAccount)
    }

    @Test
    fun microsoftRegistrationSendsCredentialsAndAutoLogsIn() = runViewModelTest {
        val response = loginResponse("custom_name")
        val accountApi = FakeAccountApi { ApiResult.Success(response) }
        val sessionStore = AccountSessionStore()
        val viewModel = createViewModel(
            method = RegisterMethod.MICROSOFT,
            microsoftAuth = FakeMicrosoftAuthService(
                deviceCode = deviceCode,
                result = CompletableDeferred<MicrosoftAuthResult>(
                    MicrosoftAuthResult.Success(microsoftAccount)
                )
            ),
            accountApi = accountApi,
            sessionStore = sessionStore
        )
        advanceUntilIdle()
        fillValidForm(viewModel, name = "custom_name")

        viewModel.register()
        advanceUntilIdle()

        val request = accountApi.requests.single()
        assertEquals(microsoftAccount.uuid, request.msa?.uuid)
        assertEquals(microsoftAccount.accessToken, request.msa?.accessToken)
        assertEquals(response, sessionStore.session.value)
        assertIs<RegisterEvent.Success>(viewModel.events.first())
    }

    @Test
    fun invalidMicrosoftSessionKeepsFormAndRequiresReauthentication() = runViewModelTest {
        val accountApi = FakeAccountApi {
            ApiResult.Failure(
                kind = ApiFailureKind.SERVER,
                message = "无效的MC会话，请重新登录",
                code = -1
            )
        }
        val viewModel = authenticatedMicrosoftViewModel(accountApi)
        advanceUntilIdle()
        fillValidForm(viewModel, name = "custom_name")

        viewModel.register()
        advanceUntilIdle()

        assertEquals(MicrosoftAuthStage.FAILED, viewModel.state.value.microsoftStage)
        assertNull(viewModel.state.value.microsoftAccount)
        assertEquals("custom_name", viewModel.state.value.name)
        assertEquals("123456", viewModel.state.value.qq)
        assertEquals("secret", viewModel.state.value.password)
    }

    @Test
    fun temporaryMinecraftServiceFailurePreservesMicrosoftSession() = runViewModelTest {
        val accountApi = FakeAccountApi {
            ApiResult.Failure(
                kind = ApiFailureKind.SERVER,
                message = "微软账号认证服务暂时不可用，请稍后重试",
                code = -1
            )
        }
        val viewModel = authenticatedMicrosoftViewModel(accountApi)
        advanceUntilIdle()
        fillValidForm(viewModel)

        viewModel.register()
        advanceUntilIdle()

        assertEquals(MicrosoftAuthStage.AUTHENTICATED, viewModel.state.value.microsoftStage)
        assertEquals(microsoftAccount, viewModel.state.value.microsoftAccount)
    }

    @Test
    fun preventsDuplicateRegistrationWhileRequestIsRunning() = runViewModelTest {
        val result = CompletableDeferred<ApiResult<AccountLoginResponse>>()
        val accountApi = FakeAccountApi { result.await() }
        val viewModel = createViewModel(RegisterMethod.STANDARD, accountApi = accountApi)
        fillValidForm(viewModel)

        viewModel.register()
        viewModel.register()

        assertTrue(viewModel.state.value.isSubmitting)
        assertEquals(1, accountApi.requests.size)

        result.complete(ApiResult.Success(loginResponse()))
        advanceUntilIdle()
        assertFalse(viewModel.state.value.isSubmitting)
    }

    @Test
    fun registrationTimeoutExplainsThatAccountMayAlreadyExist() = runViewModelTest {
        val accountApi = FakeAccountApi {
            ApiResult.Failure(
                kind = ApiFailureKind.TIMEOUT,
                message = "无法连接服务器，请稍后重试"
            )
        }
        val viewModel = createViewModel(RegisterMethod.STANDARD, accountApi = accountApi)
        fillValidForm(viewModel)

        viewModel.register()
        advanceUntilIdle()

        val event = assertIs<RegisterEvent.Message>(viewModel.events.first())
        assertEquals("注册请求超时，账号可能已经创建，请返回登录页尝试登录", event.text)
    }

    @Test
    fun failedMicrosoftAuthenticationCanBeRetried() = runViewModelTest {
        val microsoftAuth = SequencedMicrosoftAuthService(
            ArrayDeque(
                listOf(
                    MicrosoftAuthResult.Failure(
                        MicrosoftAuthFailureKind.TIMEOUT,
                        "微软登录已超时"
                    ),
                    MicrosoftAuthResult.Success(microsoftAccount)
                )
            )
        )
        val viewModel = createViewModel(
            method = RegisterMethod.MICROSOFT,
            microsoftAuth = microsoftAuth
        )
        advanceUntilIdle()
        assertEquals(MicrosoftAuthStage.FAILED, viewModel.state.value.microsoftStage)

        viewModel.retryMicrosoftAuthentication()
        advanceUntilIdle()

        assertEquals(2, microsoftAuth.requestCount)
        assertEquals(MicrosoftAuthStage.AUTHENTICATED, viewModel.state.value.microsoftStage)
    }

    private fun authenticatedMicrosoftViewModel(accountApi: AccountApi): RegisterViewModel =
        createViewModel(
            method = RegisterMethod.MICROSOFT,
            microsoftAuth = FakeMicrosoftAuthService(
                deviceCode = deviceCode,
                result = CompletableDeferred<MicrosoftAuthResult>(
                    MicrosoftAuthResult.Success(microsoftAccount)
                )
            ),
            accountApi = accountApi
        )

    private fun createViewModel(
        method: RegisterMethod,
        microsoftAuth: MicrosoftAuthService = FakeMicrosoftAuthService(),
        accountApi: AccountApi = FakeAccountApi { ApiResult.Success(loginResponse()) },
        sessionStore: AccountSessionStore = AccountSessionStore(),
        savedAccountStore: SavedAccountStore = FakeSavedAccountStore(),
        hwSpecSource: HwSpecSource = HwSpecSource { Result.failure(IllegalStateException("unavailable")) },
        browser: ExternalBrowser = FakeExternalBrowser(),
        clipboard: ClipboardService = FakeClipboardService()
    ) = RegisterViewModel(
        method = method,
        microsoftAuthService = microsoftAuth,
        accountApi = accountApi,
        accountSessionStore = sessionStore,
        savedAccountStore = savedAccountStore,
        hwSpecSource = hwSpecSource,
        externalBrowser = browser,
        clipboardService = clipboard,
        currentTimeMillis = { 500 }
    )

    private fun fillValidForm(viewModel: RegisterViewModel, name: String = "player") {
        viewModel.onNameChanged(name)
        viewModel.onQqChanged("123456")
        viewModel.onPasswordChanged("secret")
    }

    private fun runViewModelTest(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            block()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private class FakeMicrosoftAuthService(
        private val deviceCode: MicrosoftDeviceCode? = null,
        private val result: CompletableDeferred<MicrosoftAuthResult>? = null
    ) : MicrosoftAuthService {
        var requestCount = 0

        override suspend fun authenticate(
            onDeviceCode: (MicrosoftDeviceCode) -> Unit
        ): MicrosoftAuthResult {
            requestCount++
            deviceCode?.let(onDeviceCode)
            return result?.await() ?: MicrosoftAuthResult.Failure(
                MicrosoftAuthFailureKind.UNKNOWN,
                "not configured"
            )
        }
    }

    private class SequencedMicrosoftAuthService(
        private val results: ArrayDeque<MicrosoftAuthResult>
    ) : MicrosoftAuthService {
        var requestCount = 0

        override suspend fun authenticate(
            onDeviceCode: (MicrosoftDeviceCode) -> Unit
        ): MicrosoftAuthResult {
            requestCount++
            return results.removeFirst()
        }
    }

    private class FakeAccountApi(
        private val registerHandler: suspend (AccountRegisterRequest) -> ApiResult<AccountLoginResponse>
    ) : AccountApi {
        val requests = mutableListOf<AccountRegisterRequest>()

        override suspend fun login(
            request: AccountLoginRequest
        ): ApiResult<AccountLoginResponse> = error("Not used")

        override suspend fun register(
            request: AccountRegisterRequest
        ): ApiResult<AccountLoginResponse> {
            requests += request
            return registerHandler(request)
        }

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
        private val recordResult: Result<Unit> = Result.success(Unit)
    ) : SavedAccountStore {
        val recorded = mutableListOf<SavedAccount>()

        override suspend fun list(): Result<List<SavedAccount>> = Result.success(emptyList())

        override suspend fun recordSuccessfulLogin(account: SavedAccount): Result<Unit> {
            recorded += account
            return recordResult
        }

        override suspend fun clearLastLogged(): Result<Unit> = Result.success(Unit)

        override suspend fun delete(qq: String): Result<Unit> = Result.success(Unit)
    }

    private class FakeExternalBrowser(
        private val result: Result<Unit> = Result.success(Unit)
    ) : ExternalBrowser {
        val openedUrls = mutableListOf<String>()

        override fun open(url: String): Result<Unit> {
            openedUrls += url
            return result
        }
    }

    private class FakeClipboardService(
        private val result: Result<Unit> = Result.success(Unit)
    ) : ClipboardService {
        val copiedText = mutableListOf<String>()

        override fun copy(text: String): Result<Unit> {
            copiedText += text
            return result
        }
    }

    companion object {
        private val deviceCode = MicrosoftDeviceCode(
            verificationUrl = "https://microsoft.com/link",
            directVerificationUrl = "https://microsoft.com/link?otc=CODE",
            userCode = "CODE",
            expiresAt = Instant.parse("2099-01-01T00:00:00Z")
        )
        private val microsoftAccount = MicrosoftMinecraftAccount(
            uuid = "00000000-0000-0000-0000-000000000001",
            name = "MinecraftName",
            accessToken = "minecraft-token"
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
    }
}
