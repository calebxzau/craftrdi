package calebxzau.craftrdi.client.network

import calebxzau.craftrdi.client.filesystem.AppDirectories
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.http.HttpMethod
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import java.io.IOException
import java.time.Duration
import java.util.concurrent.TimeUnit

private const val HTTP_CACHE_SIZE_BYTES = 1024L * 1024L * 1024L
private const val CONNECT_TIMEOUT_SECONDS = 15L
private const val REQUEST_TIMEOUT_MILLIS = 60_000L
private const val SOCKET_TIMEOUT_MILLIS = 60_000L

private val retryableMethods = setOf(
    HttpMethod.Get,
    HttpMethod.Head,
    HttpMethod.Options
)

private val retryableStatusCodes = setOf(
    408,
    429,
    500,
    502,
    503,
    504
)

fun createHttpClient(proxyRuntime: ProxyRuntime): HttpClient {
    val okHttpClient = OkHttpClient.Builder()
        .cache(Cache(AppDirectories.httpCacheDir.toFile(), HTTP_CACHE_SIZE_BYTES))
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
        .proxySelector(proxyRuntime.proxySelector)
        .proxyAuthenticator(proxyRuntime.okHttpAuthenticator)
        .connectTimeout(Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
        .readTimeout(SOCKET_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        .writeTimeout(SOCKET_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        .addInterceptor(HttpMetricsInterceptor())
        .build()

    return HttpClient(OkHttp) {
        engine {
            preconfigured = okHttpClient
        }

        install(ContentNegotiation) {
            json(
                Json {
                    ignoreUnknownKeys = true
                    explicitNulls = false
                }
            )
        }

        install(HttpRequestRetry) {
            retryIf(maxRetries = 2) { request, response ->
                request.isRetryable() && response.status.value in retryableStatusCodes
            }
            retryOnExceptionIf(maxRetries = 2) { request, cause ->
                request.isRetryable() && cause is IOException
            }
            exponentialDelay()
        }

        install(HttpTimeout) {
            connectTimeoutMillis = CONNECT_TIMEOUT_SECONDS * 1000
            requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS
            socketTimeoutMillis = SOCKET_TIMEOUT_MILLIS
        }
    }
}

private fun HttpRequest.isRetryable(): Boolean = method in retryableMethods
private fun HttpRequestBuilder.isRetryable(): Boolean = method in retryableMethods

private class HttpMetricsInterceptor : Interceptor {
    private val logger = KotlinLogging.logger {}

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val startedAt = System.nanoTime()
        val safeUrl = request.url.newBuilder().query(null).build()

        return try {
            chain.proceed(request).also { response ->
                val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
                logger.info {
                    "${request.method} $safeUrl -> ${response.code} (${elapsedMillis} ms)"
                }
            }
        } catch (exception: Exception) {
            val elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000
            logger.warn(exception) {
                "${request.method} $safeUrl failed (${elapsedMillis} ms)"
            }
            throw exception
        }
    }
}
