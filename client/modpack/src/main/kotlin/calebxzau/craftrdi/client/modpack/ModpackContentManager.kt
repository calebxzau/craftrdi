package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.download.FileExpectation
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.task.ClientTaskManager
import calebxzau.craftrdi.client.task.Task
import calebxzau.craftrdi.client.task.TaskProgress
import calebxzau.craftrdi.client.task.TaskQueue
import calebxzau.craftrdi.client.task.TaskSubmission
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.zip.ZipFile
import kotlin.io.path.name

enum class ModpackContentType(
    val directoryName: String,
    val displayName: String
) {
    RESOURCE_PACK("resourcepacks", "资源包"),
    SHADER_PACK("shaderpacks", "光影包")
}

data class LocalModpackContent(
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val iconBytes: ByteArray? = null,
    val description: String? = null
)

data class ModpackContentDownload(
    val fileName: String,
    val url: String,
    val size: Long,
    val sha1: String
)

class ModpackContentManager(
    private val versionsDirectory: Path,
    private val transfer: VerifiedFileTransfer,
    private val taskQueue: TaskQueue = ClientTaskManager
) {
    fun list(modpackId: UUID, type: ModpackContentType): Result<List<LocalModpackContent>> = runCatching {
        val directory = contentDirectory(modpackId, type)
        if (!Files.isDirectory(directory)) return@runCatching emptyList()
        Files.list(directory).use { paths ->
            paths
                .filter(::isVisibleContent)
                .map { path ->
                    val metadata = if (type == ModpackContentType.RESOURCE_PACK) {
                        readResourcePackMetadata(path)
                    } else {
                        null
                    }
                    LocalModpackContent(
                        name = path.name,
                        isDirectory = Files.isDirectory(path),
                        size = pathSize(path),
                        iconBytes = metadata?.iconBytes,
                        description = metadata?.description
                    )
                }
                .sorted(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                .toList()
        }
    }

    fun delete(modpackId: UUID, type: ModpackContentType, name: String): Result<Unit> = runCatching {
        val target = resolveEntry(modpackId, type, name)
        deleteRecursively(target)
    }

    fun install(
        modpackId: UUID,
        type: ModpackContentType,
        download: ModpackContentDownload
    ): Result<TaskSubmission> = runCatching {
        val fileName = safeFileName(download.fileName)
        val dedupeKey = "modpack-content:$modpackId:${type.name}:${download.sha1.lowercase()}"
        taskQueue.submit(
            task = Task.Leaf("下载${type.displayName}：$fileName") { context ->
                val target = contentDirectory(modpackId, type).resolve(fileName)
                context.emit(TaskProgress("正在下载$fileName", stage = "下载"))
                transfer.downloadVerified(
                    urls = listOf(download.url),
                    target = target,
                    expectation = FileExpectation(size = download.size, sha1 = download.sha1),
                    checkCancelled = context::ensureActive,
                    onProgress = { progress ->
                        context.emit(
                            TaskProgress(
                                message = "正在下载$fileName",
                                stage = "下载",
                                currentItem = fileName,
                                completedUnits = progress.transferredBytes,
                                totalUnits = progress.totalBytes.takeIf { it > 0 }
                            )
                        )
                    }
                )
                context.emit(TaskProgress("已安装$fileName", stage = "完成"))
            },
            dedupeKey = dedupeKey
        )
    }

    fun contentDirectory(modpackId: UUID, type: ModpackContentType): Path =
        versionsDirectory.resolve(modpackId.toString()).resolve(type.directoryName)

    private fun resolveEntry(modpackId: UUID, type: ModpackContentType, name: String): Path =
        contentDirectory(modpackId, type).resolve(safeFileName(name))

    private fun safeFileName(value: String): String {
        val name = value.trim()
        require(name.isNotEmpty()) { "文件名不能为空" }
        require(Path.of(name).fileName.toString() == name && name != "." && name != "..") {
            "无效的文件名：$value"
        }
        return name
    }

    private fun isVisibleContent(path: Path): Boolean {
        val name = path.name
        if (name.startsWith('.') || name.endsWith(".part", ignoreCase = true)) return false
        return Files.isDirectory(path) || Files.isRegularFile(path) && name.endsWith(".zip", ignoreCase = true)
    }

    private fun pathSize(path: Path): Long {
        if (Files.isRegularFile(path)) return Files.size(path)
        if (!Files.isDirectory(path)) return 0
        return Files.walk(path).use { paths ->
            paths.filter(Files::isRegularFile).mapToLong(Files::size).sum()
        }
    }

    private fun readResourcePackMetadata(path: Path): ResourcePackMetadata =
        if (Files.isDirectory(path)) {
            val icon = runCatching {
                val iconPath = path.resolve("pack.png")
                if (!Files.isRegularFile(iconPath) || Files.size(iconPath) > MAX_ICON_BYTES) null
                else Files.readAllBytes(iconPath)
            }.getOrNull()
            val description = runCatching { Files.readString(path.resolve("pack.mcmeta")) }
                .getOrNull()
                .toDescription()
            ResourcePackMetadata(icon, description)
        } else {
            runCatching {
                ZipFile(path.toFile()).use { zip ->
                    val icon = zip.getEntry("pack.png")?.let { entry ->
                        if (entry.size > MAX_ICON_BYTES) null
                        else zip.getInputStream(entry).use { input ->
                            input.readNBytes(MAX_ICON_BYTES + 1).takeIf { it.size <= MAX_ICON_BYTES }
                        }
                    }
                    val mcmeta = zip.getEntry("pack.mcmeta")?.let { entry ->
                        zip.getInputStream(entry).bufferedReader().use { it.readText() }
                    }
                    ResourcePackMetadata(icon, mcmeta.toDescription())
                }
            }.getOrElse { ResourcePackMetadata(null, "暂无描述") }
        }

    private fun String?.toDescription(): String = runCatching {
        this?.let(Json::parseToJsonElement)
            ?.jsonObject
            ?.get("pack")
            ?.jsonObject
            ?.get("description")
            .descriptionText()
    }.getOrNull()?.takeIf(String::isNotBlank) ?: "暂无描述"

    private fun JsonElement?.descriptionText(): String = when (this) {
        is JsonPrimitive -> content
        is JsonArray -> joinToString("") { it.descriptionText() }
        is JsonObject -> buildString {
            append(this@descriptionText["text"].descriptionText())
            append(this@descriptionText["extra"].descriptionText())
        }
        null -> ""
    }

    private data class ResourcePackMetadata(
        val iconBytes: ByteArray?,
        val description: String
    )

    private companion object {
        const val MAX_ICON_BYTES = 4 * 1024 * 1024
    }
}
