package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.task.ClientTaskManager
import calebxzau.craftrdi.client.task.Task
import calebxzau.craftrdi.client.task.TaskContext
import calebxzau.craftrdi.client.task.TaskProgress
import calebxzau.craftrdi.client.task.TaskQueue
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.nio.file.FileVisitOption
import java.nio.file.FileVisitResult
import java.nio.file.FileVisitResult.CONTINUE
import java.nio.file.FileSystemLoopException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.attribute.BasicFileAttributes
import java.util.EnumSet
import java.util.UUID
import kotlin.io.path.name

data class ModpackInstallRequest(
    val candidate: LocalModpackCandidate,
    val name: String,
    val comment: String?,
    val iconUrl: String?
)

class ModpackInstaller(
    private val store: ModpackStore,
    private val httpClient: HttpClient,
    private val versionsDirectory: Path,
    private val newId: () -> UUID = { UuidV7.generate() },
    private val taskQueue: TaskQueue = ClientTaskManager
) {
    private val logger = KotlinLogging.logger {}

    suspend fun install(request: ModpackInstallRequest): Result<String> = runCatching {
        val normalized = normalize(request)
        validate(normalized)
        val dedupeKey = installDedupeKey(normalized.name)
        check(taskQueue.activeEntry(dedupeKey) == null) { "已有同名整合包正在安装" }
        val submission = taskQueue.submit(createTask(normalized), dedupeKey)
        check(submission.submitted) { "已有同名整合包正在安装" }
        submission.runId
    }

    private suspend fun validate(request: ModpackInstallRequest) {
        require(request.name.isNotEmpty()) { "整合包名称不能为空" }
        check(taskQueue.activeEntry(installDedupeKey(request.name)) == null) {
            "已有同名整合包正在安装"
        }
        check(store.findByName(request.name).getOrThrow() == null) { "整合包名称已存在" }
        request.iconUrl?.let { validateImageUrl(it) }
    }

    private suspend fun validateImageUrl(url: String) {
        try {
            httpClient.prepareGet(url).execute { response ->
                require(response.status.isSuccess()) { "图标地址请求失败：${response.status}" }
                val contentType = response.headers[HttpHeaders.ContentType]?.substringBefore(';')?.trim()
                require(contentType?.startsWith("image/", ignoreCase = true) == true) {
                    "图标地址没有返回图片"
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            logger.warn(error) { "Invalid modpack icon $url: ${error.message}" }
            throw IllegalArgumentException("无效的图标：$url")
        }
    }

    private fun createTask(request: ModpackInstallRequest): Task = Task.Leaf(
        title = "安装整合包：${request.name}"
    ) { context ->
        installFiles(request, context)
    }

    private suspend fun installFiles(request: ModpackInstallRequest, context: TaskContext) {
        val id = newId()
        val temporaryDirectory = versionsDirectory.resolve("$id.installing")
        val targetDirectory = versionsDirectory.resolve(id.toString())
        var targetCreated = false
        var committed = false

        try {
            context.emit(TaskProgress(message = "正在准备", stage = "准备"))
            context.emit(TaskProgress(message = "正在统计文件", stage = "统计"))
            val copyPlan = buildCopyPlan(request.candidate.versionDirectory, context)
            Files.createDirectories(temporaryDirectory)
            copyPlan.directories.forEach { relative ->
                context.ensureActive()
                Files.createDirectories(temporaryDirectory.resolve(relative))
            }

            copyPlan.files.forEachIndexed { index, file ->
                context.ensureActive()
                val target = temporaryDirectory.resolve(file.relativePath)
                target.parent?.let { Files.createDirectories(it) }
                context.emit(
                    TaskProgress(
                        message = "正在复制",
                        stage = "复制",
                        currentItem = file.relativePath.toString(),
                        completedUnits = index.toLong(),
                        totalUnits = copyPlan.files.size.toLong()
                    )
                )
                copyFile(file.sourcePath, target, context)
                val completed = index.toLong() + 1
                context.emit(
                    TaskProgress(
                        message = "已复制 $completed/${copyPlan.files.size}",
                        stage = "复制",
                        currentItem = file.relativePath.toString(),
                        completedUnits = completed,
                        totalUnits = copyPlan.files.size.toLong()
                    )
                )
            }

            context.ensureActive()
            context.emit(
                TaskProgress(
                    message = "正在保存",
                    stage = "保存",
                    completedUnits = copyPlan.files.size.toLong(),
                    totalUnits = copyPlan.files.size.toLong()
                )
            )
            withContext(NonCancellable) {
                movePath(temporaryDirectory, targetDirectory)
                targetCreated = true
                try {
                    store.save(
                        Modpack(
                            id = id,
                            name = request.name,
                            comment = request.comment,
                            iconUrl = request.iconUrl,
                            downloadUrl = null,
                            mcVer = request.candidate.mcVersion,
                            loader = request.candidate.loader
                        )
                    ).getOrThrow()
                    committed = true
                } catch (error: Exception) {
                    if (targetCreated) deleteRecursively(targetDirectory)
                    throw error
                }
            }
        } catch (cancellation: CancellationException) {
            if (!committed) throw cancellation
        } finally {
            withContext(NonCancellable) {
                deleteRecursively(temporaryDirectory)
                if (!committed && targetCreated) deleteRecursively(targetDirectory)
            }
        }
    }

    private fun buildCopyPlan(sourceDirectory: Path, context: TaskContext): CopyPlan {
        val directories = mutableListOf<Path>()
        val files = mutableListOf<CopyFile>()
        try {
            Files.walkFileTree(
                sourceDirectory,
                EnumSet.of(FileVisitOption.FOLLOW_LINKS),
                Int.MAX_VALUE,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        context.ensureActive()
                        sourceDirectory.relativize(dir).takeIf { it.toString().isNotEmpty() }?.let(directories::add)
                        return CONTINUE
                    }

                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        context.ensureActive()
                        require(attrs.isRegularFile) { "不支持的文件类型或无法读取的文件链接：$file" }
                        files += CopyFile(file, sourceDirectory.relativize(file))
                        return CONTINUE
                    }

                    override fun visitFileFailed(file: Path, error: java.io.IOException): FileVisitResult {
                        if (error is FileSystemLoopException) {
                            throw IllegalStateException("文件链接形成循环：$file", error)
                        }
                        throw error
                    }
                }
            )
        } catch (error: FileSystemLoopException) {
            throw IllegalStateException("文件链接形成循环：${error.file}", error)
        }
        return CopyPlan(directories, files)
    }

    private fun copyFile(source: Path, target: Path, context: TaskContext) {
        Files.newInputStream(source).use { input ->
            Files.newOutputStream(target, CREATE_NEW).use { output ->
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                while (true) {
                    context.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
    }

    private fun normalize(request: ModpackInstallRequest) = request.copy(
        name = request.name.trim(),
        comment = request.comment?.trim()?.ifEmpty { null },
        iconUrl = request.iconUrl?.trim()?.ifEmpty { null }
    )

    private data class CopyPlan(
        val directories: List<Path>,
        val files: List<CopyFile>
    )

    private data class CopyFile(
        val sourcePath: Path,
        val relativePath: Path
    )

    companion object {
        private const val COPY_BUFFER_SIZE = 64 * 1024

        fun installDedupeKey(name: String): String = "modpack-install:${name.trim().lowercase()}"

        fun deleteStaleInstallDirectories(versionsDirectory: Path) {
            if (!Files.isDirectory(versionsDirectory)) return
            Files.list(versionsDirectory).use { paths ->
                paths.filter { Files.isDirectory(it) && it.name.endsWith(".installing") }
                    .forEach(::deleteRecursively)
            }
        }

    }
}
