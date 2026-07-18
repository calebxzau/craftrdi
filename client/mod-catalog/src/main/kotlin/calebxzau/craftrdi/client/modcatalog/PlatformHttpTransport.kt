package calebxzau.craftrdi.client.modcatalog

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.retry
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerializationException
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

internal class PlatformHttpTransport(
    private val httpClient: HttpClient,
    private val platform: ModPlatform,
    private val baseUrl: String,
    private val defaultHeaders: Map<String, String>
) {
    suspend fun get(
        path: String,
        parameters: Map<String, String> = emptyMap(),
        allowedStatuses: Set<HttpStatusCode> = emptySet()
    ): HttpResponse = execute(allowedStatuses) {
        httpClient.get(endpoint(path)) {
            retry { noRetry() }
            headers { defaultHeaders.forEach { (name, value) -> append(name, value) } }
            accept(ContentType.Application.Json)
            parameters.forEach { (name, value) -> parameter(name, value) }
        }
    }

    suspend fun post(path: String, body: String): HttpResponse = execute {
        httpClient.post(endpoint(path)) {
            retry { noRetry() }
            headers { defaultHeaders.forEach { (name, value) -> append(name, value) } }
            contentType(ContentType.Application.Json)
            accept(ContentType.Application.Json)
            setBody(body)
        }
    }

    private suspend fun execute(
        allowedStatuses: Set<HttpStatusCode> = emptySet(),
        request: suspend () -> HttpResponse
    ): HttpResponse {
        val response = try {
            request()
        } catch (cause: CancellationException) {
            throw cause
        } catch (cause: IOException) {
            throw ModCatalogException.NetworkFailure(platform, cause)
        } catch (cause: Exception) {
            throw ModCatalogException.NetworkFailure(platform, cause)
        }
        if (response.status.isSuccess() || response.status in allowedStatuses) return response
        response.bodyAsText()
        throw when (response.status) {
            HttpStatusCode.Unauthorized, HttpStatusCode.Forbidden ->
                ModCatalogException.Unauthorized(platform)

            HttpStatusCode.TooManyRequests -> ModCatalogException.RateLimited(
                platform,
                response.headers[HttpHeaders.RetryAfter]?.toLongOrNull()?.times(1000)
            )

            else -> ModCatalogException.InvalidResponse(
                platform,
                IllegalStateException("Unexpected HTTP ${response.status.value}")
            )
        }
    }

    private fun endpoint(path: String): String =
        "${baseUrl.trimEnd('/')}/${path.trimStart('/')}"
}

internal suspend inline fun <reified T> HttpResponse.decodeCatalogResponse(
    platform: ModPlatform
): T = try {
    body()
} catch (cause: CancellationException) {
    throw cause
} catch (cause: SerializationException) {
    throw ModCatalogException.InvalidResponse(platform, cause)
} catch (cause: Exception) {
    throw ModCatalogException.InvalidResponse(platform, cause)
}
