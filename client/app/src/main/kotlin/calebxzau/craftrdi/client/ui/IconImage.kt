package calebxzau.craftrdi.client.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import calebxzau.craftrdi.client.util.loadImageBitmap
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import kotlinx.coroutines.CancellationException
import org.jetbrains.skia.Image
import org.koin.compose.koinInject

@Composable
fun rememberIconImage(url: String?, fallbackPath: String): ImageBitmap? {
    val fallback = remember(fallbackPath) {
        runCatching { loadImageBitmap(fallbackPath) }.getOrNull()
    }
    return rememberRemoteImage(listOfNotNull(url), fallback)
}

@Composable
fun rememberRemoteImage(url: String?): ImageBitmap? = rememberRemoteImage(listOfNotNull(url), null)

@Composable
fun rememberRemoteImage(urls: List<String>): ImageBitmap? = rememberRemoteImage(urls, null)

@Composable
fun rememberLocalFirstImage(bytes: ByteArray?, remoteUrls: List<String>): ImageBitmap? {
    val local = remember(bytes) {
        bytes?.let { runCatching { Image.makeFromEncoded(it).toComposeImageBitmap() }.getOrNull() }
    }
    val remote = rememberRemoteImage(remoteUrls.takeIf { local == null }.orEmpty())
    return local ?: remote
}

@Composable
private fun rememberRemoteImage(urls: List<String>, fallback: ImageBitmap?): ImageBitmap? {
    val httpClient = koinInject<HttpClient>()
    val candidates = remember(urls) { urls.filter(String::isNotBlank).distinct() }
    val image by produceState(fallback, candidates, fallback) {
        value = fallback
        candidates.forEach { url ->
            val loaded = try {
                Image.makeFromEncoded(httpClient.get(url).body<ByteArray>())
                    .toComposeImageBitmap()
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                null
            }
            if (loaded != null) {
                value = loaded
                return@produceState
            }
        }
    }
    return image
}
