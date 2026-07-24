package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.download.FileExpectation
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.task.ClientTaskManager
import calebxzau.craftrdi.client.task.Task
import calebxzau.craftrdi.client.task.TaskContext
import calebxzau.craftrdi.client.task.TaskProgress
import calebxzau.craftrdi.client.task.TaskQueue
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.nio.file.FileVisitOption
import java.nio.file.FileVisitResult
import java.nio.file.FileVisitResult.CONTINUE
import java.nio.file.FileSystemLoopException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
import java.nio.file.attribute.BasicFileAttributes
import java.util.EnumSet
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile
import kotlin.io.path.name
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

sealed interface ModpackInstallSource {
    data object Empty : ModpackInstallSource
    data class CopyFrom(val directory: Path) : ModpackInstallSource
    data class Archive(
        val preview: ModpackArchivePreview,
        val selectedOptionalFiles: Set<String>
    ) : ModpackInstallSource
}

data class ModpackInstallRequest(
    val source: ModpackInstallSource,
    val mcVersion: McVersion,
    val loader: ModLoader,
    val name: String,
    val comment: String?,
    val iconUrl: String?
)

class ModpackInstaller(
    private val store: ModpackStore,
    private val httpClient: HttpClient,
    private val versionsDirectory: Path,
    private val newId: () -> UUID = { Uuid.generateV7().toJavaUuid() },
    private val taskQueue: TaskQueue = ClientTaskManager,
    private val artifactLocator: LocalModpackArtifactLocator? = null,
    private val transfer: VerifiedFileTransfer? = null
) {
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
        request.iconUrl?.let { validateModpackIconUrl(httpClient, it) }
    }

    private fun createTask(request: ModpackInstallRequest): Task = Task.Leaf(
        title = "${if (request.source == ModpackInstallSource.Empty) "创建" else "导入"}整合包：${request.name}"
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
            when (val source = request.source) {
                ModpackInstallSource.Empty -> Files.createDirectories(temporaryDirectory.resolve("mods"))
                is ModpackInstallSource.CopyFrom -> {
                    context.emit(TaskProgress(message = "正在统计文件", stage = "统计"))
                    installCopySource(source.directory, temporaryDirectory, context)
                }
                is ModpackInstallSource.Archive -> installArchive(source, temporaryDirectory, context)
            }
            configureMinecraftOptions(temporaryDirectory)

            context.ensureActive()
            context.emit(
                TaskProgress(
                    message = "正在保存",
                    stage = "保存"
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
                            mcVer = request.mcVersion,
                            loader = request.loader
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

    private fun installCopySource(sourceDirectory: Path, targetDirectory: Path, context: TaskContext) {
        val copyPlan = buildCopyPlan(sourceDirectory, context)
        Files.createDirectories(targetDirectory)
        copyPlan.directories.forEach { relative ->
            context.ensureActive()
            Files.createDirectories(targetDirectory.resolve(relative))
        }
        copyPlan.files.forEachIndexed { index, file ->
            context.ensureActive()
            val target = targetDirectory.resolve(file.relativePath)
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
        }
    }

    private fun configureMinecraftOptions(versionDirectory: Path) {
        val optionsFile = versionDirectory.resolve("options.txt")
        val original = if (Files.exists(optionsFile)) Files.readString(optionsFile) else ""
        Files.writeString(
            optionsFile,
            mergeMinecraftOptions(
                original = original,
                overrides = linkedMapOf(
                    "darkMojangStudiosBackground" to "true",
                    "lang" to "zh_cn",
                    "forceUnicodeFont" to "true"
                )
            )
        )
    }

    private fun mergeMinecraftOptions(original: String, overrides: Map<String, String>): String {
        if (original.isBlank()) {
            return overrides.entries.joinToString("\n") { (key, value) -> "$key:$value" }
        }

        val lineSeparator = if ("\r\n" in original) "\r\n" else "\n"
        val updatedKeys = linkedSetOf<String>()
        val mergedLines = original.lineSequence().map { line ->
            val delimiterIndex = line.indexOf(':')
            if (delimiterIndex <= 0) return@map line
            val key = line.substring(0, delimiterIndex)
            val overrideValue = overrides[key] ?: return@map line
            updatedKeys += key
            "$key:$overrideValue"
        }.toMutableList()

        overrides.forEach { (key, value) ->
            if (key !in updatedKeys) mergedLines += "$key:$value"
        }
        return mergedLines.joinToString(lineSeparator)
    }

    private suspend fun installArchive(
        source: ModpackInstallSource.Archive,
        targetDirectory: Path,
        context: TaskContext
    ) {
        val locator = requireNotNull(artifactLocator) { "归档安装缺少本地文件查找器" }
        val fileTransfer = requireNotNull(transfer) { "归档安装缺少文件传输器" }
        require(
            Files.size(source.preview.archive) == source.preview.archiveSize &&
                Files.getLastModifiedTime(source.preview.archive).toMillis() == source.preview.archiveModifiedAt
        ) { "整合包安装包在确认后发生了变化，请重新选择" }
        val optionalKeys = source.preview.optionalFiles.mapTo(linkedSetOf(), ModpackArchiveFile::key)
        require(source.selectedOptionalFiles.all { it in optionalKeys }) { "选择了未知的可选文件" }
        val files = source.preview.requiredFiles + source.preview.optionalFiles.filter {
            it.key in source.selectedOptionalFiles
        }
        Files.createDirectories(targetDirectory)
        context.emit(TaskProgress("正在查找本地文件", "本地查找"))
        val localFiles = locator.findAll(files, context::ensureActive)
        val completed = AtomicInteger()
        val semaphore = Semaphore(ARCHIVE_FILE_PARALLELISM)
        coroutineScope {
            files.map { file ->
                async {
                    semaphore.withPermit {
                        context.ensureActive()
                        val target = checkedTarget(targetDirectory, file.targetPath)
                        target.parent?.let { Files.createDirectories(it) }
                        val expectation = FileExpectation(
                            size = file.size,
                            digest = file.digest
                        )
                        val local = localFiles[file.key]
                        if (local != null) {
                            fileTransfer.copyVerified(
                                source = local,
                                target = target,
                                expectation = expectation,
                                checkCancelled = context::ensureActive
                            )
                        } else {
                            fileTransfer.downloadVerified(
                                urls = file.urls,
                                target = target,
                                expectation = expectation,
                                checkCancelled = context::ensureActive
                            )
                        }
                        val count = completed.incrementAndGet()
                        context.emit(
                            TaskProgress(
                                message = "已安装$count/${files.size}",
                                stage = if (local == null) "下载" else "本地复用",
                                currentItem = file.displayName,
                                completedUnits = count.toLong(),
                                totalUnits = files.size.toLong()
                            )
                        )
                    }
                }
            }.awaitAll()
        }
        applyOverrides(source.preview, targetDirectory, context)
    }

    private fun applyOverrides(
        preview: ModpackArchivePreview,
        targetDirectory: Path,
        context: TaskContext
    ) {
        if (preview.overrides.isEmpty()) return
        var extractedBytes = 0L
        ZipFile(preview.archive.toFile()).use { zip ->
            preview.overrides.forEachIndexed { index, override ->
                context.ensureActive()
                val entry = requireNotNull(zip.getEntry(override.entryName)) { "覆盖文件已不存在：${override.entryName}" }
                val target = checkedTarget(targetDirectory, override.targetPath)
                target.parent?.let { Files.createDirectories(it) }
                zip.getInputStream(entry).use { input ->
                    Files.newOutputStream(target, CREATE, TRUNCATE_EXISTING).use { output ->
                        val buffer = ByteArray(COPY_BUFFER_SIZE)
                        while (true) {
                            context.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            extractedBytes += read
                            require(extractedBytes <= MAX_ARCHIVE_EXTRACTED_BYTES) { "归档解压后超过20GB" }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                context.emit(
                    TaskProgress(
                        message = "正在应用覆盖文件",
                        stage = "覆盖",
                        currentItem = override.targetPath,
                        completedUnits = index.toLong() + 1,
                        totalUnits = preview.overrides.size.toLong()
                    )
                )
            }
        }
    }

    private fun checkedTarget(root: Path, relative: String): Path {
        val normalizedRoot = root.toAbsolutePath().normalize()
        val target = normalizedRoot.resolve(relative).normalize()
        require(target.startsWith(normalizedRoot)) { "整合包路径越界：$relative" }
        return target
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
        private const val ARCHIVE_FILE_PARALLELISM = 8
        private const val MAX_ARCHIVE_EXTRACTED_BYTES = 20L * 1024 * 1024 * 1024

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

private val modpackIconLogger = KotlinLogging.logger {}

suspend fun validateModpackIconUrl(httpClient: HttpClient, url: String) {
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
        modpackIconLogger.warn(error) { "Invalid modpack icon $url: ${error.message}" }
        throw IllegalArgumentException("无效的图标：$url")
    }
}
