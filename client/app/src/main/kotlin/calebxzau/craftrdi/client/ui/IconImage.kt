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
    return rememberRemoteImage(url, fallback)
}

@Composable
fun rememberRemoteImage(url: String?): ImageBitmap? = rememberRemoteImage(url, null)

@Composable
fun rememberLocalFirstImage(bytes: ByteArray?, remoteUrl: String?): ImageBitmap? {
    val local = remember(bytes) {
        bytes?.let { runCatching { Image.makeFromEncoded(it).toComposeImageBitmap() }.getOrNull() }
    }
    val remote = rememberRemoteImage(remoteUrl.takeIf { local == null })
    return local ?: remote
}

@Composable
private fun rememberRemoteImage(url: String?, fallback: ImageBitmap?): ImageBitmap? {
    val httpClient = koinInject<HttpClient>()
    val image by produceState(fallback, url, fallback) {
        value = fallback
        if (url.isNullOrBlank()) return@produceState

        value = try {
            Image.makeFromEncoded(httpClient.get(url).body<ByteArray>())
                .toComposeImageBitmap()
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            fallback
        }
    }
    return image
}
