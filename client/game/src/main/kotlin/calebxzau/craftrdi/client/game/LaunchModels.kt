package calebxzau.craftrdi.client.game

import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import java.nio.file.Path
import java.util.Locale

data class GameInstallation(
    val minecraftDir: Path,
    val instanceDir: Path,
    val javaExecutable: Path
) {
    val librariesDir: Path get() = minecraftDir.resolve("libraries")
    val assetsDir: Path get() = minecraftDir.resolve("assets")
    val versionsDir: Path get() = minecraftDir.resolve("versions")
}

data class LaunchAccount(
    val username: String,
    val uuid: String,
    val accessToken: String,
    val userType: String = "msa",
    val xuid: String = "",
    val clientId: String = ""
)

data class GameWindowSize(
    val width: Int,
    val height: Int
)

data class QuickPlayOptions(
    val path: String? = null,
    val singleplayer: String? = null,
    val multiplayer: String? = null,
    val realms: String? = null
)

data class GameLaunchRequest(
    val mcVersion: McVersion,
    val installation: GameInstallation,
    val account: LaunchAccount,
    val loaderVersion: ModLoader.Version = mcVersion.loaderVersions.values.first(),
    val versionId: String = loaderVersion.dirName,
    val platform: LaunchPlatform = LaunchPlatform.detectHost(),
    val osVersion: String = System.getProperty("os.version").orEmpty(),
    val windowSize: GameWindowSize? = null,
    val quickPlay: QuickPlayOptions? = null,
    val maxMemoryMb: Int = 8192,
    val extraJvmArgs: List<String> = emptyList(),
    val additionalClasspath: List<Path> = emptyList(),
    val launcherName: String = "craftrdi",
    val launcherVersion: String = "0.1.0"
)

data class GameLaunchPlan(
    val command: List<String>,
    val workingDir: Path,
    val mainClass: String,
    val jvmArgs: List<String>,
    val gameArgs: List<String>,
    val classpath: List<Path>
)

enum class CpuArch {
    X64,
    ARM64
}

enum class LaunchPlatform(
    val ruleOsName: String,
    val arch: CpuArch,
    val rawArch: String
) {
    WINDOWS_X64("windows", CpuArch.X64, "amd64"),
    WINDOWS_ARM64("windows", CpuArch.ARM64, "aarch64"),
    LINUX_X64("linux", CpuArch.X64, "amd64"),
    LINUX_ARM64("linux", CpuArch.ARM64, "aarch64"),
    MACOS_X64("osx", CpuArch.X64, "x86_64"),
    MACOS_ARM64("osx", CpuArch.ARM64, "aarch64");

    companion object {
        fun detectHost(): LaunchPlatform {
            val osName = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
            val rawArch = System.getProperty("os.arch").orEmpty().lowercase(Locale.ROOT)
            val arm64 = rawArch.contains("aarch64") || rawArch.contains("arm64")
            val x64 = rawArch.contains("amd64") || rawArch.contains("x86_64")
            if (!arm64 && !x64) {
                throw GameLaunchException(GameLaunchError.UnsupportedPlatform(osName, rawArch))
            }
            return when {
                osName.contains("win") -> if (arm64) WINDOWS_ARM64 else WINDOWS_X64
                osName.contains("mac") || osName.contains("os x") -> if (arm64) MACOS_ARM64 else MACOS_X64
                osName.contains("linux") -> if (arm64) LINUX_ARM64 else LINUX_X64
                else -> throw GameLaunchException(GameLaunchError.UnsupportedPlatform(osName, rawArch))
            }
        }
    }
}

sealed class GameLaunchError {
    data class UnsupportedPlatform(val osName: String, val arch: String) : GameLaunchError()
    data class MissingManifest(val path: Path) : GameLaunchError()
    data class InvalidManifest(val path: Path, val reason: String) : GameLaunchError()
    data class MissingJavaExecutable(val path: Path) : GameLaunchError()
    data class MissingMainClass(val versionId: String) : GameLaunchError()
    data class MissingLibraries(val paths: List<Path>) : GameLaunchError()
    data class MissingNatives(val path: Path) : GameLaunchError()
    data class MissingVersionJar(val candidates: List<Path>) : GameLaunchError()
    data class InvalidLibraryDescriptor(val descriptor: String) : GameLaunchError()
    data class UnresolvedTokens(val values: List<String>) : GameLaunchError()
    data class InvalidAdditionalClasspath(val paths: List<Path>) : GameLaunchError()
    data class MissingGameBridgeDependency(val dependency: String, val location: String?) : GameLaunchError()
}

class GameLaunchException(val launchError: GameLaunchError) : RuntimeException(launchError.toString())

data class GameExit(val exitCode: Int)

sealed interface GameProcessEvent {
    data class Output(val line: String) : GameProcessEvent
    data class Exited(val exitCode: Int) : GameProcessEvent
}

class RunningGame internal constructor(
    val process: Process,
    val events: Flow<GameProcessEvent>,
    private val exit: Deferred<GameExit>
) {
    suspend fun awaitExit(): GameExit = exit.await()

    fun stop(force: Boolean = false) {
        if (force) {
            process.destroyForcibly()
        } else {
            process.destroy()
        }
    }
}
