package calebxzau.craftrdi.client.play

import calebxzau.craftrdi.client.download.FileExpectation
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.game.MojangVersionManifest
import calebxzau.craftrdi.client.task.TaskContext
import calebxzau.craftrdi.client.task.TaskProgress
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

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
        log: (String) -> Unit
    ): MojangVersionManifest {
        val relativeManifest = Path.of(
            "versions",
            loaderVersion.dirName,
            "${loaderVersion.dirName}.json"
        )
        val targetManifest = minecraftDir.resolve(relativeManifest)
        readValidManifest(targetManifest, loaderVersion.dirName)?.let { return it }

        localRoots.forEach { root ->
            context.ensureActive()
            val candidate = root.resolve(relativeManifest)
            if (readValidManifest(candidate, loaderVersion.dirName) == null) return@forEach
            copyManifest(candidate, targetManifest, loaderVersion.dirName, context)
            log("[RDI] 从本地实例复制Loader manifest：$candidate")
            return requireNotNull(readValidManifest(targetManifest, loaderVersion.dirName))
        }

        Files.deleteIfExists(targetManifest)
        context.emit(TaskProgress("正在安装${loaderVersion.loader.name}", "Loader安装"))
        val launcherProfiles = ensureLauncherProfiles(context)
        val bootstrapper = ensureBootstrapper(context)
        val installer = ensureInstaller(loaderVersion, context, log)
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
        return readValidManifest(targetManifest, loaderVersion.dirName)
            ?: error("Loader安装完成后仍缺少有效manifest：$targetManifest")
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
        const val LAUNCHER_PROFILES_RESOURCE = "loader-installer/launcher_profiles.json"
        const val BOOTSTRAPPER_RESOURCE = "loader-installer/forge-install-bootstrapper.jar"
        val BOOTSTRAPPER_EXPECTATION = FileExpectation(
            size = 3_222,
            sha1 = "c69ec5c52aa0fa63efd74f593e2f26fc7b78909d",
            zip = true
        )
    }
}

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
