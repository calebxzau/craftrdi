package calebxzau.craftrdi.client.gamebridge

import calebxzau.craftrdi.shared.gamebridge.GameBridgeJson
import kotlinx.serialization.Serializable
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Duration

@Serializable
data class GameBridgeRuntimeMetadata(
    val pid: Long,
    val port: Int,
)

sealed interface SingleInstanceStartup {
    data object Acquired : SingleInstanceStartup
    data object ActivatedExisting : SingleInstanceStartup
    data class ActivationFailed(val reason: String) : SingleInstanceStartup
}

class SingleInstanceManager(
    private val userDataDir: Path,
    private val httpClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(1))
        .build(),
) : AutoCloseable {
    private val lockPath = userDataDir.resolve("runtime.lock")
    private val runtimePath = userDataDir.resolve("runtime.json")
    private var channel: FileChannel? = null
    private var lock: FileLock? = null

    fun acquireOrActivate(): SingleInstanceStartup {
        Files.createDirectories(userDataDir)
        val openedChannel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        val acquired = try {
            openedChannel.tryLock()
        } catch (_: OverlappingFileLockException) {
            null
        }
        if (acquired != null) {
            channel = openedChannel
            lock = acquired
            Files.deleteIfExists(runtimePath)
            return SingleInstanceStartup.Acquired
        }
        openedChannel.close()

        val metadata = readRuntimeMetadata()
            ?: return SingleInstanceStartup.ActivationFailed("没有找到正在运行的CraftRDI实例")
        if (metadata.port !in 1..65535) {
            return SingleInstanceStartup.ActivationFailed("运行时端口无效")
        }
        return if (activate(metadata.port)) {
            SingleInstanceStartup.ActivatedExisting
        } else {
            SingleInstanceStartup.ActivationFailed("无法激活正在运行的CraftRDI窗口")
        }
    }

    fun writeRuntime(port: Int) {
        check(lock?.isValid == true) { "The single-instance lock is not held" }
        require(port in 1..65535)
        val temporaryPath = runtimePath.resolveSibling("runtime.json.tmp")
        val content = GameBridgeJson.encodeToString(
            GameBridgeRuntimeMetadata.serializer(),
            GameBridgeRuntimeMetadata(ProcessHandle.current().pid(), port),
        )
        Files.writeString(
            temporaryPath,
            content,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE,
        )
        try {
            Files.move(
                temporaryPath,
                runtimePath,
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temporaryPath, runtimePath, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    override fun close() {
        if (lock?.isValid == true) {
            Files.deleteIfExists(runtimePath)
        }
        runCatching { lock?.release() }
        runCatching { channel?.close() }
        lock = null
        channel = null
        httpClient.close()
    }

    private fun readRuntimeMetadata(): GameBridgeRuntimeMetadata? = runCatching {
        if (!Files.isRegularFile(runtimePath)) return null
        GameBridgeJson.decodeFromString(
            GameBridgeRuntimeMetadata.serializer(),
            Files.readString(runtimePath),
        )
    }.getOrNull()

    private fun activate(port: Int): Boolean = runCatching {
        val request = HttpRequest.newBuilder()
            .uri(URI.create("http://127.0.0.1:$port/app/activate"))
            .timeout(Duration.ofSeconds(1))
            .POST(HttpRequest.BodyPublishers.noBody())
            .build()
        httpClient.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 204
    }.getOrDefault(false)
}
