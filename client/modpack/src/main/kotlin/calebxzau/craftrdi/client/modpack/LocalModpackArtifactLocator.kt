package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.download.FileExpectation
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.game.McInstallationStore
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

class LocalModpackArtifactLocator(
    private val versionsDirectory: Path,
    private val installationStore: McInstallationStore,
    private val downloadsDirectory: Path,
    private val transfer: VerifiedFileTransfer
) {
    suspend fun findAll(
        files: List<ModpackArchiveFile>,
        checkCancelled: () -> Unit
    ): Map<String, Path> {
        if (files.isEmpty()) return emptyMap()
        val instanceDirectories = mutableListOf<Path>()
        instanceDirectories += versionDirectories(versionsDirectory)
        installationStore.list().getOrDefault(emptyList()).forEach { installation ->
            instanceDirectories += versionDirectories(installation.path.resolve("versions"))
        }
        val wantedSizes = files.mapTo(linkedSetOf(), ModpackArchiveFile::size)
        val instanceFiles = findInstanceModFiles(instanceDirectories, wantedSizes).groupBy { Files.size(it) }
        val downloads = findDownloads(wantedSizes, checkCancelled).groupBy { Files.size(it) }
        return buildMap {
            files.forEach { file ->
                checkCancelled()
                val expectation = FileExpectation(size = file.size, digest = file.digest)
                val relativeTarget = Path.of(file.targetPath)
                val candidates = linkedSetOf<Path>()
                instanceDirectories.forEach { candidates.add(it.resolve(relativeTarget)) }
                candidates += instanceFiles[file.size].orEmpty()
                candidates += downloads[file.size].orEmpty()
                candidates.firstOrNull { candidate ->
                    checkCancelled()
                    Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS) &&
                        transfer.isValid(candidate, expectation, checkCancelled = checkCancelled)
                }?.let { put(file.key, it) }
            }
        }
    }

    private fun versionDirectories(root: Path): List<Path> {
        if (!Files.isDirectory(root)) return emptyList()
        return Files.list(root).use { paths ->
            paths.filter {
                Files.isDirectory(it, LinkOption.NOFOLLOW_LINKS) &&
                    !it.fileName.toString().endsWith(".installing")
            }.toList()
        }
    }

    private fun findDownloads(sizes: Set<Long>, checkCancelled: () -> Unit): List<Path> {
        if (!Files.isDirectory(downloadsDirectory)) return emptyList()
        return Files.walk(downloadsDirectory, DOWNLOAD_DEPTH).use { paths ->
            paths.filter { path ->
                checkCancelled()
                Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
                    runCatching { Files.size(path) in sizes }.getOrDefault(false)
            }.toList()
        }
    }

    private fun findInstanceModFiles(
        versionDirectories: List<Path>,
        sizes: Set<Long>
    ): List<Path> = versionDirectories.flatMap { versionDirectory ->
        val modsDirectory = versionDirectory.resolve("mods")
        if (!Files.isDirectory(modsDirectory, LinkOption.NOFOLLOW_LINKS)) return@flatMap emptyList()
        Files.list(modsDirectory).use { paths ->
            paths.filter { path ->
                Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) &&
                    runCatching { Files.size(path) in sizes }.getOrDefault(false)
            }.toList()
        }
    }

    private companion object {
        const val DOWNLOAD_DEPTH = 3
    }
}
