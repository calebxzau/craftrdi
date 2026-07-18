package calebxzau.craftrdi.client.serverapi

import calebxzau.craftrdi.shared.model.account.AccountLoginRequest
import calebxzau.craftrdi.shared.model.account.AccountDeleteRequest
import calebxzau.craftrdi.shared.model.account.AccountProfileUpdateRequest
import calebxzau.craftrdi.shared.model.account.AccountRegisterRequest
import calebxzau.craftrdi.shared.model.account.MsaCredentialsDto
import calebxzau.craftrdi.shared.model.system.HwSpec
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AccountApiTest {
    @Test
    fun sendsAuthenticatedProfileUpdateAndReturnsUpdatedAccount() = runTest {
        val engine = MockEngine { request ->
            assertEquals("PUT", request.method.value)
            assertEquals("/account/profile", request.url.encodedPath)
            assertEquals("Bearer jwt-token", request.headers[HttpHeaders.Authorization])
            assertEquals(ContentType.Application.Json, request.body.contentType)
            assertEquals("{\"name\":\"new-player\"}", request.body.toByteArray().decodeToString())
            respond(
                content = PROFILE_SUCCESS_RESPONSE,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val result = assertIs<ApiResult.Success<*>>(
            createApi(engine).updateProfile(
                token = "jwt-token",
                request = AccountProfileUpdateRequest(name = "new-player")
            )
        )
        val account = assertIs<calebxzau.craftrdi.shared.model.account.AccountDto>(result.data)

        assertEquals("new-player", account.name)
    }

    @Test
    fun sendsAuthenticatedAccountDeletionAndAcceptsEmptyData() = runTest {
        val engine = MockEngine { request ->
            assertEquals("DELETE", request.method.value)
            assertEquals("/account/me", request.url.encodedPath)
            assertEquals("Bearer jwt-token", request.headers[HttpHeaders.Authorization])
            val requestBody = request.body.toByteArray().decodeToString()
            assertTrue(requestBody.contains("\"pwd\":\"secret\""))
            respond(
                content = """{"code":0,"msg":"ok"}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val result = createApi(engine).deleteAccount(
            token = "jwt-token",
            request = AccountDeleteRequest(pwd = "secret")
        )

        assertIs<ApiResult.Success<Unit>>(result)
    }

    @Test
    fun sendsLoginRequestAndReturnsAccountSession() = runTest {
        val engine = MockEngine { request ->
            assertEquals("http", request.url.protocol.name)
            assertEquals("127.0.0.1", request.url.host)
            assertEquals(65100, request.url.port)
            assertEquals("/account/login", request.url.encodedPath)
            assertEquals(ContentType.Application.Json, request.body.contentType)
            val requestBody = request.body.toByteArray().decodeToString()
            assertTrue(requestBody.contains("\"usr\":\"player\""))
            assertTrue(requestBody.contains("\"pwd\":\"secret\""))
            assertTrue(requestBody.contains("\"model\":\"Manufacturer Model\""))

            respond(
                content = SUCCESS_RESPONSE,
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }
        val api = createApi(engine)

        val result = assertIs<ApiResult.Success<*>>(
            api.login(AccountLoginRequest(usr = "player", pwd = "secret", hwSpec = hwSpec()))
        )
        val session = assertIs<calebxzau.craftrdi.shared.model.account.AccountLoginResponse>(result.data)

        assertEquals("player", session.account.name)
        assertEquals("jwt-token", session.token)
    }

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

    @Test
    fun sendsStandardRegistrationWithTenSecondTimeout() = runTest {
        val engine = MockEngine { request ->
            assertEquals("/account/register", request.url.encodedPath)
            assertEquals(
                KtorAccountApi.STANDARD_REGISTER_TIMEOUT_MILLIS,
                request.getCapabilityOrNull(HttpTimeoutCapability)?.requestTimeoutMillis
            )
            val requestBody = request.body.toByteArray().decodeToString()
            assertTrue(requestBody.contains("\"name\":\"player\""))
            assertTrue("\"msa\"" !in requestBody)
            successResponse()
        }

        val result = createApi(engine).register(
            AccountRegisterRequest(
                name = "player",
                qq = "123456",
                pwd = "secret"
            )
        )

        assertIs<ApiResult.Success<*>>(result)
    }

    @Test
    fun sendsMicrosoftRegistrationWithTwentySecondTimeout() = runTest {
        val engine = MockEngine { request ->
            assertEquals("/account/register", request.url.encodedPath)
            assertEquals(
                KtorAccountApi.MICROSOFT_REGISTER_TIMEOUT_MILLIS,
                request.getCapabilityOrNull(HttpTimeoutCapability)?.requestTimeoutMillis
            )
            val requestBody = request.body.toByteArray().decodeToString()
            assertTrue(requestBody.contains("\"uuid\":\"00000000-0000-0000-0000-000000000001\""))
            assertTrue(requestBody.contains("\"accessToken\":\"minecraft-token\""))
            successResponse()
        }

        val result = createApi(engine).register(
            AccountRegisterRequest(
                name = "player",
                qq = "123456",
                pwd = "secret",
                msa = MsaCredentialsDto(
                    uuid = "00000000-0000-0000-0000-000000000001",
                    accessToken = "minecraft-token"
                )
            )
        )

        assertIs<ApiResult.Success<*>>(result)
    }

    @Test
    fun preservesServerBusinessError() = runTest {
        val engine = MockEngine {
            respond(
                content = """{"code":-401,"msg":"账号或密码错误"}""",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            )
        }

        val failure = assertIs<ApiResult.Failure>(
            createApi(engine).login(AccountLoginRequest("player", "wrong"))
        )

        assertEquals(ApiFailureKind.SERVER, failure.kind)
        assertEquals(-401, failure.code)
        assertEquals("账号或密码错误", failure.message)
    }

    @Test
    fun mapsNetworkFailure() = runTest {
        val engine = MockEngine { throw IOException("offline") }

        val failure = assertIs<ApiResult.Failure>(
            createApi(engine).login(AccountLoginRequest("player", "secret"))
        )

        assertEquals(ApiFailureKind.NETWORK, failure.kind)
        assertEquals(KtorAccountApi.NETWORK_ERROR_MESSAGE, failure.message)
    }

    @Test
    fun mapsInvalidJsonAndHttpStatusToProtocolFailure() = runTest {
        val invalidJsonApi = createApi(
            MockEngine {
                respond(
                    content = "not-json",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                )
            }
        )
        val httpErrorApi = createApi(MockEngine { respondError(HttpStatusCode.BadGateway) })

        val invalidJson = assertIs<ApiResult.Failure>(
            invalidJsonApi.login(AccountLoginRequest("player", "secret"))
        )
        val httpError = assertIs<ApiResult.Failure>(
            httpErrorApi.login(AccountLoginRequest("player", "secret"))
        )

        assertEquals(ApiFailureKind.PROTOCOL, invalidJson.kind)
        assertEquals(ApiFailureKind.PROTOCOL, httpError.kind)
    }

    @Test
    fun returnsConfigFailureWithoutSendingRequest() = runTest {
        var requestCount = 0
        val engine = MockEngine {
            requestCount++
            respondError(HttpStatusCode.InternalServerError)
        }
        val client = createHttpClient(engine)
        val api = KtorAccountApi(
            httpClient = client,
            masterServerUrl = MasterServerUrl.resolve("invalid")
        )

        val failure = assertIs<ApiResult.Failure>(
            api.login(AccountLoginRequest("player", "secret"))
        )

        assertEquals(ApiFailureKind.CONFIG, failure.kind)
        assertEquals(0, requestCount)
        client.close()
    }

    private fun createApi(engine: MockEngine): AccountApi {
        val client = createHttpClient(engine)
        return KtorAccountApi(
            httpClient = client,
            masterServerUrl = MasterServerUrl.resolve(MasterServerUrl.DEFAULT_VALUE)
        )
    }

    private fun createHttpClient(engine: MockEngine) = HttpClient(engine) {
        install(ContentNegotiation) {
            json(
                Json {
                    ignoreUnknownKeys = true
                    explicitNulls = false
                }
            )
        }
    }

    private fun MockRequestHandleScope.successResponse() = respond(
        content = SUCCESS_RESPONSE,
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
    )

    companion object {
        private const val PROFILE_SUCCESS_RESPONSE = """
            {
              "code": 0,
              "msg": "",
              "data": {
                "id": "account-id",
                "name": "new-player",
                "qq": "123456",
                "msid": null,
                "cloth": {
                  "isSlim": true,
                  "skin": "https://example.com/skin.png",
                  "cape": null
                }
              }
            }
        """

        private const val SUCCESS_RESPONSE = """
            {
              "code": 0,
              "msg": "",
              "data": {
                "account": {
                  "id": "account-id",
                  "name": "player",
                  "qq": "123456",
                  "msid": null,
                  "cloth": {
                    "isSlim": true,
                    "skin": "https://example.com/skin.png",
                    "cape": null
                  }
                },
                "token": "jwt-token"
              }
            }
        """
    }
}
