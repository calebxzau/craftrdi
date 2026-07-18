package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.game.McInstallation
import calebxzau.craftrdi.client.game.McInstallationStore
import calebxzau.craftrdi.client.game.MojangVersionManifest
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.name

class LocalModpackScanner(
    private val installationStore: McInstallationStore,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val logger = KotlinLogging.logger {}

    fun observeCandidates(): Flow<List<LocalModpackCandidate>> =
        installationStore.observeAll()
            .map(::scan)
            .flowOn(Dispatchers.IO)

    suspend fun scan(installations: List<McInstallation>): List<LocalModpackCandidate> = coroutineScope {
        installations.map { installation ->
            async(Dispatchers.IO) { scanInstallation(installation) }
        }.awaitAll()
            .flatten()
            .distinctBy { it.versionDirectory.toAbsolutePath().normalize() }
            .sortedWith(
                compareBy<LocalModpackCandidate> { it.name.lowercase() }
                    .thenBy { it.versionDirectory.toString().lowercase() }
            )
    }

    private fun scanInstallation(installation: McInstallation): List<LocalModpackCandidate> {
        val versionsDirectory = installation.path.resolve("versions")
        if (!Files.isDirectory(versionsDirectory)) return emptyList()

        return runCatching {
            Files.list(versionsDirectory).use { paths ->
                paths.filter { Files.isDirectory(it) }
                    .map { directory -> scanCandidate(installation.path, directory) }
                    .filter { it != null }
                    .map { it!! }
                    .toList()
            }
        }.onFailure { error ->
            logger.warn(error) { "Failed to scan local modpacks in $versionsDirectory" }
        }.getOrDefault(emptyList())
    }

    private fun scanCandidate(mcInstallationPath: Path, directory: Path): LocalModpackCandidate? {
        val rejection = runCatching {
            val directoryName = directory.name
            val manifestPath = findExactManifest(directory, "$directoryName.json")
                ?: error("missing $directoryName.json")

            val modsDirectory = directory.resolve("mods")
            require(Files.isDirectory(modsDirectory)) { "missing mods directory" }
            require(hasDirectJar(modsDirectory)) { "mods directory has no direct jar file" }

            val manifest = json.decodeFromString<MojangVersionManifest>(Files.readString(manifestPath))
            val clientVersion = manifest.clientVersion?.trim().orEmpty()
            val mcVersion = McVersion.from(clientVersion)
                ?: error("unsupported clientVersion: $clientVersion")
            val loader = inferLoader(manifest.mainClass, clientVersion)
                ?: error("unsupported mainClass: ${manifest.mainClass}")
            require(loader in mcVersion.loaderVersions) {
                "$loader is not configured for ${mcVersion.mcVer}"
            }

            LocalModpackCandidate(
                name = directoryName,
                mcInstallationPath = mcInstallationPath,
                versionDirectory = directory,
                mcVersion = mcVersion,
                loader = loader
            )
        }

        return rejection.onSuccess { candidate ->
            logger.info { "Found local modpack ${candidate.name} at ${candidate.versionDirectory}" }
        }.onFailure { error ->
            logger.info { "Ignoring unsupported local modpack $directory: ${error.message}" }
        }.getOrNull()
    }

    private fun hasDirectJar(modsDirectory: Path): Boolean =
        Files.list(modsDirectory).use { paths ->
            paths.anyMatch { path ->
                Files.isRegularFile(path) && path.fileName.toString().endsWith(".jar", ignoreCase = true)
            }
        }

    private fun findExactManifest(directory: Path, fileName: String): Path? =
        Files.list(directory).use { paths ->
            paths.filter { it.fileName.toString() == fileName && Files.isRegularFile(it) }
                .findFirst()
                .orElse(null)
        }

    private fun inferLoader(mainClass: String?, clientVersion: String): ModLoader? = when (mainClass) {
        BOOTSTRAP_LAUNCHER -> if (isAtLeast121(clientVersion)) ModLoader.neoforge else ModLoader.forge
        LEGACY_LAUNCHWRAPPER -> ModLoader.forge
        FOUNDATION_LAUNCHER -> ModLoader.cleanroom
        else -> null
    }

    private fun isAtLeast121(version: String): Boolean {
        val parts = version.split('.').mapNotNull(String::toIntOrNull)
        val major = parts.getOrElse(0) { 0 }
        val minor = parts.getOrElse(1) { 0 }
        return major > 1 || major == 1 && minor >= 21
    }

    private companion object {
        const val BOOTSTRAP_LAUNCHER = "cpw.mods.bootstraplauncher.BootstrapLauncher"
        const val LEGACY_LAUNCHWRAPPER = "net.minecraft.launchwrapper.Launch"
        const val FOUNDATION_LAUNCHER = "top.outlands.foundation.boot.Foundation"
    }
}
