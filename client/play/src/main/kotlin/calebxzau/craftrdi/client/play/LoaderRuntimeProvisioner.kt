package calebxzau.craftrdi.client.play

import calebxzau.craftrdi.client.download.FileExpectation
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.game.MojangDownloadArtifact
import calebxzau.craftrdi.client.game.MojangLibrary
import calebxzau.craftrdi.client.game.MojangVersionManifest
import calebxzau.craftrdi.client.task.TaskContext
import calebxzau.craftrdi.client.task.TaskProgress
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

internal fun interface LoaderInstallerRunner {
    fun run(
        command: List<String>,
        workingDirectory: Path,
        checkCancelled: () -> Unit,
        log: (String) -> Unit
    )
}

internal class HeadlessLoaderInstallerRunner(
    private val startProcess: (List<String>, Path) -> Process = { command, workingDirectory ->
        ProcessBuilder(command)
            .directory(workingDirectory.toFile())
            .redirectErrorStream(true)
            .start()
    }
) : LoaderInstallerRunner {
    override fun run(
        command: List<String>,
        workingDirectory: Path,
        checkCancelled: () -> Unit,
        log: (String) -> Unit
    ) {
        val process = startProcess(command, workingDirectory)
        try {
            process.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                while (process.isAlive || reader.ready()) {
                    checkCancelled()
                    if (reader.ready()) {
                        reader.readLine()?.takeIf(String::isNotBlank)?.let { log("[Loader] $it") }
                    } else {
                        Thread.sleep(100)
                    }
                }
            }
            val exitCode = process.waitFor()
            check(exitCode == 0) { "Loader installer退出代码$exitCode" }
        } catch (error: Throwable) {
            process.destroy()
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
            throw error
        }
    }
}

internal class LoaderRuntimeProvisioner(
    private val minecraftDir: Path,
    private val javaExecutable: Path,
    private val transfer: VerifiedFileTransfer,
    private val preferMirror: () -> Boolean,
    private val runner: LoaderInstallerRunner = HeadlessLoaderInstallerRunner(),
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    suspend fun ensureInstalled(
        loaderVersion: ModLoader.Version,
        localRoots: List<Path>,
        context: TaskContext,
        clientMappings: MojangDownloadArtifact? = null,
        log: (String) -> Unit
    ): MojangVersionManifest {
        val relativeManifest = Path.of(
            "versions",
            loaderVersion.dirName,
            "${loaderVersion.dirName}.json"
        )
        val targetManifest = minecraftDir.resolve(relativeManifest)
        var manifest = readValidManifest(targetManifest, loaderVersion.dirName)
        if (manifest == null) {
            val source = localRoots.firstOrNull { root ->
                context.ensureActive()
                readValidManifest(root.resolve(relativeManifest), loaderVersion.dirName) != null
            }
            if (source != null) {
                val candidate = source.resolve(relativeManifest)
                copyManifest(candidate, targetManifest, loaderVersion.dirName, context)
                log("[RDI] 从本地实例复制Loader manifest：$candidate")
                manifest = requireNotNull(readValidManifest(targetManifest, loaderVersion.dirName))
            }
        }

        val installer = ensureInstaller(loaderVersion, context, log)
        val installProfile = readInstallProfile(installer)
        installProfile.clientMappingsPath?.let { path ->
            repairClientMappings(
                path = path,
                artifact = requireNotNull(clientMappings) { "缺少客户端映射元数据" },
                localRoots = localRoots,
                context = context,
                log = log
            )
        }
        repairProfileLibraries(installProfile.libraries, localRoots, context, log)
        val generatedFiles = installProfile.generatedFiles
        val currentManifest = manifest
        if (currentManifest != null) {
            repairGeneratedFilesFromLocal(generatedFiles, localRoots, context, log)
            val invalid = invalidGeneratedFiles(generatedFiles, context)
            if (invalid.isEmpty()) return currentManifest
            log("[RDI] Loader生成文件缺失或损坏：${invalid.joinToString { it.relativePath.toString() }}")
        }

        invalidGeneratedFiles(generatedFiles, context).forEach { file ->
            Files.deleteIfExists(minecraftDir.resolve(file.relativePath))
        }
        Files.deleteIfExists(targetManifest)
        context.emit(TaskProgress("正在安装${loaderVersion.loader.name}", "Loader安装"))
        val launcherProfiles = ensureLauncherProfiles(context)
        val bootstrapper = ensureBootstrapper(context)
        log("[RDI] 使用无头Bootstrapper安装${loaderVersion.dirName}")
        runner.run(
            command = buildHeadlessLoaderInstallerCommand(
                javaExecutable = javaExecutable,
                bootstrapper = bootstrapper,
                installer = installer,
                minecraftDir = minecraftDir
            ),
            workingDirectory = minecraftDir,
            checkCancelled = context::ensureActive,
            log = log
        )
        check(Files.isRegularFile(launcherProfiles)) { "Loader安装后launcher_profiles.json丢失" }
        val installedManifest = readValidManifest(targetManifest, loaderVersion.dirName)
            ?: error("Loader安装完成后仍缺少有效manifest：$targetManifest")
        val invalid = invalidGeneratedFiles(generatedFiles, context)
        check(invalid.isEmpty()) {
            "Loader安装后生成文件校验失败：${invalid.joinToString { it.relativePath.toString() }}"
        }
        return installedManifest
    }

    private fun ensureLauncherProfiles(context: TaskContext): Path {
        val target = minecraftDir.resolve(LAUNCHER_PROFILES_FILE)
        if (isValidLauncherProfiles(target)) return target
        writeResourceAtomically(LAUNCHER_PROFILES_RESOURCE, target, context)
        check(isValidLauncherProfiles(target)) { "内置launcher_profiles.json无效" }
        return target
    }

    private fun isValidLauncherProfiles(path: Path): Boolean {
        if (!Files.isRegularFile(path)) return false
        val root = runCatching { json.parseToJsonElement(Files.readString(path)) as? JsonObject }.getOrNull()
            ?: return false
        return root["profiles"] is JsonObject
    }

    private fun ensureBootstrapper(context: TaskContext): Path {
        val target = minecraftDir.resolve(BOOTSTRAPPER_FILE)
        if (transfer.isValid(
                target,
                BOOTSTRAPPER_EXPECTATION,
                checkCancelled = context::ensureActive
            )
        ) return target
        writeResourceAtomically(BOOTSTRAPPER_RESOURCE, target, context)
        check(transfer.isValid(
            target,
            BOOTSTRAPPER_EXPECTATION,
            checkCancelled = context::ensureActive
        )) { "内置forge-install-bootstrapper.jar校验失败" }
        return target
    }

    private suspend fun ensureInstaller(
        loaderVersion: ModLoader.Version,
        context: TaskContext,
        log: (String) -> Unit
    ): Path {
        val installer = minecraftDir.resolve("installers/${loaderVersion.dirName}-installer.jar")
        transfer.downloadVerified(
            urls = orderedInstallerUrls(loaderVersion.installerUrl),
            target = installer,
            expectation = FileExpectation(sha1 = loaderVersion.installerSha1, zip = true),
            checkCancelled = context::ensureActive,
            onRetry = { attempt, url, error ->
                log("[RDI] Loader installer第${attempt}次下载失败：$url · ${error.message}")
            }
        )
        return installer
    }

    private fun readInstallProfile(installer: Path): LoaderInstallProfile {
        return ZipFile(installer.toFile()).use { zip ->
            val entry = zip.getEntry(INSTALL_PROFILE_FILE)
                ?: error("Loader installer缺少$INSTALL_PROFILE_FILE：$installer")
            val profile = zip.getInputStream(entry).bufferedReader(StandardCharsets.UTF_8).use { reader ->
                json.parseToJsonElement(reader.readText()) as? JsonObject
                    ?: error("Loader install_profile.json无效：$installer")
            }
            val data = profile["data"] as? JsonObject
            val clientMappingsPath = data?.clientValue("MOJMAPS")?.let(::profileLibraryPath)
            val generatedFiles = GENERATED_CLIENT_KEYS.mapNotNull { key ->
                if (data == null) return@mapNotNull null
                val relativePath = data.clientValue(key)?.let(::profileLibraryPath) ?: return@mapNotNull null
                val sha1 = data.clientValue("${key}_SHA")
                    ?.trim()
                    ?.trim('\'', '"')
                    .orEmpty()
                LoaderGeneratedFile(
                    relativePath = relativePath,
                    expectation = FileExpectation(sha1 = sha1, zip = true)
                )
            }.distinctBy { it.relativePath }
            val librarySerializer = ListSerializer(MojangLibrary.serializer())
            val libraries = profile["libraries"]?.let { element ->
                json.decodeFromJsonElement(librarySerializer, element)
            }.orEmpty().mapNotNull { library ->
                val artifact = library.downloads.artifact ?: return@mapNotNull null
                val path = artifact.path?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                LoaderProfileLibrary(
                    relativePath = Path.of("libraries").resolve(path),
                    expectation = FileExpectation(
                        size = artifact.size.takeIf { it > 0 } ?: -1,
                        sha1 = artifact.sha1,
                        zip = true
                    ),
                    urls = profileLibraryUrls(artifact.url, path)
                )
            }.distinctBy { it.relativePath }
            LoaderInstallProfile(clientMappingsPath, generatedFiles, libraries)
        }
    }

    private fun JsonObject.clientValue(key: String): String? =
        ((this[key] as? JsonObject)?.get("client") as? JsonPrimitive)?.contentOrNull

    private fun profileLibraryPath(value: String): Path? {
        val trimmed = value.trim()
        if (!trimmed.startsWith('[') || !trimmed.endsWith(']')) return null
        val descriptor = trimmed.substring(1, trimmed.length - 1)
        val parts = descriptor.split("@", limit = 2)
        val coordinates = parts[0].split(':')
        if (coordinates.size < 3) return null
        val group = coordinates[0].replace('.', '/')
        val artifact = coordinates[1]
        val version = coordinates[2]
        val classifier = coordinates.getOrNull(3)?.takeIf(String::isNotBlank)
        val extension = parts.getOrNull(1)?.ifBlank { null } ?: "jar"
        val fileName = buildString {
            append(artifact).append('-').append(version)
            if (classifier != null) append('-').append(classifier)
            append('.').append(extension)
        }
        return Path.of("libraries", group, artifact, version, fileName)
    }

    private fun profileLibraryUrls(official: String, path: String): List<String> {
        val mirror = "https://bmclapi2.bangbang93.com/maven/${path.trimStart('/')}"
        val ordered = if (preferMirror()) listOf(mirror, official) else listOf(official, mirror)
        return ordered.filter(String::isNotBlank).distinct()
    }

    private suspend fun repairProfileLibraries(
        libraries: List<LoaderProfileLibrary>,
        localRoots: List<Path>,
        context: TaskContext,
        log: (String) -> Unit
    ) {
        libraries.forEachIndexed { index, library ->
            context.ensureActive()
            val target = minecraftDir.resolve(library.relativePath)
            if (transfer.isValid(target, library.expectation, checkCancelled = context::ensureActive)) {
                return@forEachIndexed
            }
            val localSource = localRoots.firstOrNull { root ->
                transfer.isValid(
                    root.resolve(library.relativePath),
                    library.expectation,
                    checkCancelled = context::ensureActive
                )
            }
            context.emit(
                TaskProgress(
                    message = "正在修复Loader库${index + 1}/${libraries.size}",
                    stage = "Loader库",
                    currentItem = library.relativePath.toString()
                )
            )
            if (localSource != null) {
                log("[RDI] 从本地实例复制Loader库：${library.relativePath}")
                transfer.copyVerified(
                    source = localSource.resolve(library.relativePath),
                    target = target,
                    expectation = library.expectation,
                    checkCancelled = context::ensureActive
                )
            } else {
                log("[RDI] 下载Loader库：${library.relativePath}")
                transfer.downloadVerified(
                    urls = library.urls,
                    target = target,
                    expectation = library.expectation,
                    checkCancelled = context::ensureActive,
                    onRetry = { attempt, url, error ->
                        log("[RDI] Loader库第${attempt}次下载失败：$url · ${error.message}")
                    }
                )
            }
        }
    }

    private suspend fun repairClientMappings(
        path: Path,
        artifact: MojangDownloadArtifact,
        localRoots: List<Path>,
        context: TaskContext,
        log: (String) -> Unit
    ) {
        val expectation = FileExpectation(
            size = artifact.size.takeIf { it > 0 } ?: -1,
            sha1 = artifact.sha1
        )
        val target = minecraftDir.resolve(path)
        if (transfer.isValid(target, expectation, checkCancelled = context::ensureActive)) return
        val localSource = localRoots.firstOrNull { root ->
            transfer.isValid(
                root.resolve(path),
                expectation,
                checkCancelled = context::ensureActive
            )
        }
        context.emit(
            TaskProgress(
                message = "正在修复客户端映射",
                stage = "Loader映射",
                currentItem = path.toString()
            )
        )
        if (localSource != null) {
            log("[RDI] 从本地实例复制客户端映射：$path")
            transfer.copyVerified(
                source = localSource.resolve(path),
                target = target,
                expectation = expectation,
                checkCancelled = context::ensureActive
            )
        } else {
            log("[RDI] 下载客户端映射：$path")
            transfer.downloadVerified(
                urls = listOf(artifact.url),
                target = target,
                expectation = expectation,
                checkCancelled = context::ensureActive
            )
        }
    }

    private suspend fun repairGeneratedFilesFromLocal(
        files: List<LoaderGeneratedFile>,
        localRoots: List<Path>,
        context: TaskContext,
        log: (String) -> Unit
    ) {
        files.forEach fileLoop@ { file ->
            val target = minecraftDir.resolve(file.relativePath)
            if (transfer.isValid(target, file.expectation, checkCancelled = context::ensureActive)) {
                return@fileLoop
            }
            for (root in localRoots) {
                context.ensureActive()
                val candidate = root.resolve(file.relativePath)
                if (!transfer.isValid(candidate, file.expectation, checkCancelled = context::ensureActive)) continue
                log("[RDI] 从本地实例复制Loader生成文件：${file.relativePath}")
                transfer.copyVerified(
                    source = candidate,
                    target = target,
                    expectation = file.expectation,
                    checkCancelled = context::ensureActive
                )
                return@fileLoop
            }
        }
    }

    private fun invalidGeneratedFiles(
        files: List<LoaderGeneratedFile>,
        context: TaskContext
    ): List<LoaderGeneratedFile> = files.filterNot { file ->
        transfer.isValid(
            minecraftDir.resolve(file.relativePath),
            file.expectation,
            checkCancelled = context::ensureActive
        )
    }

    private fun copyManifest(
        source: Path,
        target: Path,
        expectedId: String,
        context: TaskContext
    ) {
        context.ensureActive()
        target.parent?.let { Files.createDirectories(it) }
        val temporary = target.resolveSibling("${target.fileName}.part")
        try {
            Files.copy(source, temporary, StandardCopyOption.REPLACE_EXISTING)
            context.ensureActive()
            require(readValidManifest(temporary, expectedId) != null) {
                "复制后的Loader manifest无效：$source"
            }
            moveReplacingAtomically(temporary, target)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun readValidManifest(path: Path, expectedId: String): MojangVersionManifest? {
        if (!Files.isRegularFile(path)) return null
        return runCatching {
            json.decodeFromString<MojangVersionManifest>(Files.readString(path))
        }.getOrNull()?.takeIf { manifest ->
            manifest.mainClass?.isNotBlank() == true &&
                (manifest.id.isBlank() || manifest.id == expectedId) &&
                manifest.libraries.isNotEmpty()
        }
    }

    private fun writeResourceAtomically(resource: String, target: Path, context: TaskContext) {
        context.ensureActive()
        target.parent?.let { Files.createDirectories(it) }
        val temporary = target.resolveSibling("${target.fileName}.part")
        try {
            Files.write(temporary, readResource(resource))
            context.ensureActive()
            moveReplacingAtomically(temporary, target)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun orderedInstallerUrls(official: String): List<String> {
        val mirror = mirrorMavenUrl(official)
        val ordered = if (preferMirror()) listOf(mirror, official) else listOf(official, mirror)
        return ordered.mapNotNull { it?.takeIf(String::isNotBlank) }.distinct()
    }

    private fun mirrorMavenUrl(url: String): String? {
        val marker = when {
            "/net/minecraftforge/" in url -> "/net/minecraftforge/"
            "/net/neoforged/" in url -> "/net/neoforged/"
            else -> return null
        }
        val path = marker.trim('/') + "/" + url.substringAfter(marker)
        return "https://bmclapi2.bangbang93.com/maven/$path"
    }

    private fun readResource(path: String): ByteArray =
        requireNotNull(javaClass.classLoader.getResourceAsStream(path)) {
            "缺少内置Loader安装资源：$path"
        }.use { it.readBytes() }

    private companion object {
        const val LAUNCHER_PROFILES_FILE = "launcher_profiles.json"
        const val BOOTSTRAPPER_FILE = "forge-install-bootstrapper.jar"
        const val INSTALL_PROFILE_FILE = "install_profile.json"
        const val LAUNCHER_PROFILES_RESOURCE = "loader-installer/launcher_profiles.json"
        const val BOOTSTRAPPER_RESOURCE = "loader-installer/forge-install-bootstrapper.jar"
        val GENERATED_CLIENT_KEYS = listOf("MC_EXTRA", "MC_SRG", "PATCHED")
        val BOOTSTRAPPER_EXPECTATION = FileExpectation(
            size = 3_222,
            sha1 = "c69ec5c52aa0fa63efd74f593e2f26fc7b78909d",
            zip = true
        )
    }
}

private data class LoaderGeneratedFile(
    val relativePath: Path,
    val expectation: FileExpectation
)

private data class LoaderProfileLibrary(
    val relativePath: Path,
    val expectation: FileExpectation,
    val urls: List<String>
)

private data class LoaderInstallProfile(
    val clientMappingsPath: Path?,
    val generatedFiles: List<LoaderGeneratedFile>,
    val libraries: List<LoaderProfileLibrary>
)

internal fun buildHeadlessLoaderInstallerCommand(
    javaExecutable: Path,
    bootstrapper: Path,
    installer: Path,
    minecraftDir: Path
): List<String> = listOf(
    javaExecutable.toAbsolutePath().normalize().toString(),
    "-cp",
    listOf(bootstrapper, installer)
        .joinToString(File.pathSeparator) { it.toAbsolutePath().normalize().toString() },
    "com.bangbang93.ForgeInstaller",
    minecraftDir.toAbsolutePath().normalize().toString()
)

internal fun moveReplacingAtomically(source: Path, target: Path) {
    try {
        Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
    }
}
