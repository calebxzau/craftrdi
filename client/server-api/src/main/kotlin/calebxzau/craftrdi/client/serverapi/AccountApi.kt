package calebxzau.craftrdi.client.serverapi

import calebxzau.craftrdi.shared.model.Response
import calebxzau.craftrdi.shared.model.account.AccountDeleteRequest
import calebxzau.craftrdi.shared.model.account.AccountDto
import calebxzau.craftrdi.shared.model.account.AccountLoginRequest
import calebxzau.craftrdi.shared.model.account.AccountLoginResponse
import calebxzau.craftrdi.shared.model.account.AccountProfileUpdateRequest
import calebxzau.craftrdi.shared.model.account.AccountRegisterRequest
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.timeout
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerializationException
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

interface AccountApi {
    suspend fun login(request: AccountLoginRequest): ApiResult<AccountLoginResponse>
    suspend fun register(request: AccountRegisterRequest): ApiResult<AccountLoginResponse>
    suspend fun updateProfile(token: String, request: AccountProfileUpdateRequest): ApiResult<AccountDto>
    suspend fun deleteAccount(token: String, request: AccountDeleteRequest): ApiResult<Unit>
}

class KtorAccountApi(
    private val httpClient: HttpClient,
    private val masterServerUrl: MasterServerUrlResolution
) : AccountApi {
    private val logger = KotlinLogging.logger {}

    override suspend fun login(
        request: AccountLoginRequest
    ): ApiResult<AccountLoginResponse> = requestWithData(
        method = HttpMethod.Post,
        path = "/account/login",
        request = request,
        timeoutMillis = LOGIN_TIMEOUT_MILLIS
    )

    override suspend fun register(
        request: AccountRegisterRequest
    ): ApiResult<AccountLoginResponse> = requestWithData(
        method = HttpMethod.Post,
        path = "/account/register",
        request = request,
        timeoutMillis = if (request.msa == null) {
            STANDARD_REGISTER_TIMEOUT_MILLIS
        } else {
            MICROSOFT_REGISTER_TIMEOUT_MILLIS
        }
    )

    override suspend fun deleteAccount(
        token: String,
        request: AccountDeleteRequest
    ): ApiResult<Unit> = requestWithoutData(
        method = HttpMethod.Delete,
        path = "/account/me",
        request = request,
        timeoutMillis = DELETE_ACCOUNT_TIMEOUT_MILLIS,
        token = token
    )

    override suspend fun updateProfile(
        token: String,
        request: AccountProfileUpdateRequest
    ): ApiResult<AccountDto> = requestWithData(
        method = HttpMethod.Put,
        path = "/account/profile",
        request = request,
        timeoutMillis = PROFILE_UPDATE_TIMEOUT_MILLIS,
        token = token
    )

    private suspend inline fun <reified Request : Any, reified Data : Any> requestWithData(
        method: HttpMethod,
        path: String,
        request: Request,
        timeoutMillis: Long,
        token: String? = null
    ): ApiResult<Data> =  request<Request, Data, Data>(
        method = method,
        path = path,
        request = request,
        timeoutMillis = timeoutMillis,
        token = token
    ) { envelope ->
        envelope.data
            ?.let { ApiResult.Success(it) }
            ?: ApiResult.Failure(
                kind = ApiFailureKind.PROTOCOL,
                message = PROTOCOL_ERROR_MESSAGE
            )
    }

    private suspend inline fun <reified Request : Any> requestWithoutData(
        method: HttpMethod,
        path: String,
        request: Request,
        timeoutMillis: Long,
        token: String? = null
    ): ApiResult<Unit> = request<Request, Unit, Unit>(
        method = method,
        path = path,
        request = request,
        timeoutMillis = timeoutMillis,
        token = token
    ) {
        ApiResult.Success(Unit)
    }

    private suspend inline fun <
        reified Request : Any,
        reified WireData,
        Data
    > request(
        method: HttpMethod,
        path: String,
        request: Request,
        timeoutMillis: Long,
        token: String?,
        success: (Response<WireData>) -> ApiResult<Data>
    ): ApiResult<Data> {
        val baseUrl = when (val resolution = masterServerUrl) {
            is MasterServerUrlResolution.Valid -> resolution.url
            is MasterServerUrlResolution.Invalid -> {
                logger.error { "Invalid master server URL: ${resolution.value}" }
                return ApiResult.Failure(
                    kind = ApiFailureKind.CONFIG,
                    message = CONFIG_ERROR_MESSAGE
                )
            }
        }
        val endpoint = "${baseUrl.value}$path"

        return try {
            val response = httpClient.request(endpoint) {
                this.method = method
                contentType(ContentType.Application.Json)
                accept(ContentType.Application.Json)
                timeout {
                    requestTimeoutMillis = timeoutMillis
                }
                token?.let { bearerAuth(it) }
                setBody(request)
            }
            if (!response.status.isSuccess()) {
                logger.warn { "${method.value} $endpoint -> unexpected HTTP ${response.status.value}" }
                return ApiResult.Failure(
                    kind = ApiFailureKind.PROTOCOL,
                    message = PROTOCOL_ERROR_MESSAGE
                )
            }

            val envelope = response.body<Response<WireData>>()
            if (!envelope.ok) {
                logger.warn { "${method.value} $endpoint -> business error ${envelope.code}" }
                ApiResult.Failure(
                    kind = ApiFailureKind.SERVER,
                    message = envelope.msg,
                    code = envelope.code
                )
            } else {
                success(envelope)
            }
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: HttpRequestTimeoutException) {
            timeoutFailure(method, endpoint, cause)
        } catch (cause: IOException) {
            networkFailure(method, endpoint, cause)
        } catch (cause: SerializationException) {
            protocolFailure(method, endpoint, cause)
        } catch (cause: Exception) {
            protocolFailure(method, endpoint, cause)
        }
    }

    private fun networkFailure(method: HttpMethod, endpoint: String, cause: Exception): ApiResult.Failure {
        logger.warn { "${method.value} $endpoint failed: ${cause::class.simpleName}" }
        return ApiResult.Failure(
            kind = ApiFailureKind.NETWORK,
            message = NETWORK_ERROR_MESSAGE
        )
    }

    private fun timeoutFailure(method: HttpMethod, endpoint: String, cause: Exception): ApiResult.Failure {
        logger.warn { "${method.value} $endpoint timed out: ${cause::class.simpleName}" }
        return ApiResult.Failure(
            kind = ApiFailureKind.TIMEOUT,
            message = NETWORK_ERROR_MESSAGE
        )
    }

    private fun protocolFailure(method: HttpMethod, endpoint: String, cause: Exception): ApiResult.Failure {
        logger.warn { "${method.value} $endpoint returned an invalid response: ${cause::class.simpleName}" }
        return ApiResult.Failure(
            kind = ApiFailureKind.PROTOCOL,
            message = PROTOCOL_ERROR_MESSAGE
        )
    }

    companion object {
        const val LOGIN_TIMEOUT_MILLIS = 10_000L
        const val STANDARD_REGISTER_TIMEOUT_MILLIS = 10_000L
        const val MICROSOFT_REGISTER_TIMEOUT_MILLIS = 20_000L
        const val PROFILE_UPDATE_TIMEOUT_MILLIS = 10_000L
        const val DELETE_ACCOUNT_TIMEOUT_MILLIS = 10_000L
        const val NETWORK_ERROR_MESSAGE = "无法连接服务器，请稍后重试"
        const val PROTOCOL_ERROR_MESSAGE = "服务器响应格式错误"
        const val CONFIG_ERROR_MESSAGE = "服务器地址配置错误"
    }
}

fun ApiResult.Failure.requiresMicrosoftReauthentication(): Boolean =
    kind == ApiFailureKind.SERVER && message in invalidMicrosoftSessionMessages

private val invalidMicrosoftSessionMessages = setOf(
    "无效的MC会话，请重新登录",
    "登录会话不匹配 请重试"
)
