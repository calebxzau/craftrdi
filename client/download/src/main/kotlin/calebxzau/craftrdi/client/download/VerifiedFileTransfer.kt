package calebxzau.craftrdi.client.download

import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile

data class FileExpectation(
    val size: Long = -1,
    val sha1: String = "",
    val zip: Boolean = false,
    val digest: ExpectedDigest? = null
)

data class TransferProgress(
    val transferredBytes: Long,
    val totalBytes: Long
)

class VerifiedFileTransfer(
    private val httpClient: HttpClient
) {
    fun isValid(
        path: Path,
        expectation: FileExpectation,
        deep: Boolean = true,
        checkCancelled: () -> Unit = {}
    ): Boolean = try {
        validate(path, expectation, deep, checkCancelled)
    } catch (_: Exception) {
        checkCancelled()
        false
    }

    private fun validate(
        path: Path,
        expectation: FileExpectation,
        deep: Boolean,
        checkCancelled: () -> Unit
    ): Boolean {
        checkCancelled()
        if (!Files.isRegularFile(path)) return false
        if (expectation.size >= 0 && Files.size(path) != expectation.size) return false
        val digest = expectation.digest
            ?: expectation.sha1.takeIf(String::isNotBlank)?.let { ExpectedDigest(DigestAlgorithm.SHA1, it) }
        if (digest != null && deep) {
            if (!path.matches(digest, checkCancelled)) return false
        }
        if (expectation.zip && !runCatching {
                ZipFile(path.toFile()).use { it.entries().hasMoreElements() }
            }.getOrDefault(false)
        ) return false
        return expectation.size >= 0 || Files.size(path) > 0
    }

    suspend fun copyVerified(
        source: Path,
        target: Path,
        expectation: FileExpectation,
        checkCancelled: () -> Unit = {},
        onProgress: (TransferProgress) -> Unit = {}
    ) {
        require(isValid(source, expectation, checkCancelled = checkCancelled)) { "本地候选校验失败：$source" }
        val temporary = temporaryPath(target)
        try {
            target.parent?.let { Files.createDirectories(it) }
            Files.newInputStream(source).use { input ->
                Files.newOutputStream(temporary).use { output ->
                    copy(input, output, expectation.size, checkCancelled, onProgress)
                }
            }
            require(isValid(temporary, expectation, checkCancelled = checkCancelled)) { "复制后校验失败：$source" }
            replace(temporary, target)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    suspend fun downloadVerified(
        urls: List<String>,
        target: Path,
        expectation: FileExpectation,
        maxAttempts: Int = 6,
        checkCancelled: () -> Unit = {},
        onRetry: (attempt: Int, url: String, error: Throwable) -> Unit = { _, _, _ -> },
        onProgress: (TransferProgress) -> Unit = {}
    ) {
        if (isValid(target, expectation, checkCancelled = checkCancelled)) return
        require(urls.isNotEmpty()) { "下载地址为空：$target" }
        var lastFailure: Throwable? = null
        val availableUrls = urls.toMutableList()
        var cursor = 0
        repeat(maxAttempts) { index ->
            if (availableUrls.isEmpty()) return@repeat
            val url = availableUrls[cursor % availableUrls.size]
            val temporary = temporaryPath(target)
            try {
                target.parent?.let { Files.createDirectories(it) }
                httpClient.prepareGet(url).execute { response ->
                    if (!response.status.isSuccess()) {
                        throw HttpStatusFailure(response.status.value, url)
                    }
                    response.bodyAsChannel().toInputStream().use { input ->
                        Files.newOutputStream(temporary).use { output ->
                            copy(input, output, expectation.size, checkCancelled, onProgress)
                        }
                    }
                }
                check(isValid(temporary, expectation, checkCancelled = checkCancelled)) {
                    "下载文件校验失败：$url"
                }
                replace(temporary, target)
                return
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                checkCancelled()
                lastFailure = error
                onRetry(index + 1, url, error)
                if (error is HttpStatusFailure && error.status in 400..499 && error.status != 429) {
                    availableUrls.remove(url)
                } else {
                    cursor++
                }
                if (index + 1 < maxAttempts && availableUrls.isNotEmpty()) {
                    delay((index + 1) * 1000L)
                }
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
        throw IllegalStateException("无法修复文件：$target", lastFailure)
    }

    private fun copy(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        totalBytes: Long,
        checkCancelled: () -> Unit,
        onProgress: (TransferProgress) -> Unit
    ) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var transferred = 0L
        while (true) {
            checkCancelled()
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            transferred += read
            onProgress(TransferProgress(transferred, totalBytes))
        }
    }

    private fun temporaryPath(target: Path): Path =
        target.resolveSibling("${target.fileName}.part")

    private fun replace(source: Path, target: Path) {
        try {
            Files.move(
                source,
                target,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

private class HttpStatusFailure(
    val status: Int,
    url: String
) : IllegalStateException("HTTP $status: $url")
