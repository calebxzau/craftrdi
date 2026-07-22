package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.ExpectedDigest
import calebxzau.craftrdi.client.modcatalog.ModFile
import calebxzau.craftrdi.client.modcatalog.ModFileRef
import calebxzau.craftrdi.client.modcatalog.ModPlatform
import calebxzau.craftrdi.client.modcatalog.ModProjectRef
import calebxzau.craftrdi.client.modcatalog.UnifiedModCatalog
import calebxzau.craftrdi.client.modcatalog.UnifiedModProject
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

enum class ModpackArchiveFormat { CURSEFORGE, MODRINTH }

data class ModpackArchivePreview(
    val archive: Path,
    val archiveSize: Long,
    val archiveModifiedAt: Long,
    val format: ModpackArchiveFormat,
    val name: String,
    val summary: String?,
    val mcVersion: McVersion,
    val loader: ModLoader,
    val files: List<ModpackArchiveFile>,
    val embeddedMods: List<ModpackArchiveEmbeddedMod>,
    val overrides: List<ModpackArchiveOverride>
) {
    val requiredFiles: List<ModpackArchiveFile> get() = files.filter(ModpackArchiveFile::required)
    val optionalFiles: List<ModpackArchiveFile> get() = files.filterNot(ModpackArchiveFile::required)
}

data class ModpackArchiveFile(
    val key: String,
    val targetPath: String,
    val displayName: String,
    val summary: String?,
    val iconUrls: List<String>,
    val size: Long,
    val digest: ExpectedDigest,
    val urls: List<String>,
    val required: Boolean
)

data class ModpackArchiveOverride(
    val entryName: String,
    val targetPath: String,
    val size: Long,
    val layer: Int
)

data class ModpackArchiveEmbeddedMod(
    val key: String,
    val targetPath: String,
    val displayName: String,
    val summary: String?,
    val iconUrls: List<String>,
    val size: Long
)

class ModpackArchiveReader(
    private val catalog: UnifiedModCatalog,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    suspend fun inspect(archive: Path): ModpackArchivePreview {
        require(Files.isRegularFile(archive)) { "找不到整合包文件：$archive" }
        return ZipFile(archive.toFile()).use { zip ->
            val entries = readEntries(zip)
            val curseManifests = entries.filter { !it.isDirectory && it.name == CURSE_MANIFEST }
            val modrinthManifests = entries.filter { !it.isDirectory && it.name == MODRINTH_MANIFEST }
            require(curseManifests.size + modrinthManifests.size == 1) {
                if (curseManifests.isEmpty() && modrinthManifests.isEmpty()) {
                    "压缩包根目录缺少整合包清单"
                } else {
                    "压缩包根目录存在多个整合包清单"
                }
            }
            curseManifests.singleOrNull()?.let { inspectCurseForge(zip, it, entries, archive) }
                ?: inspectModrinth(zip, modrinthManifests.single(), entries, archive)
        }
    }

    private suspend fun inspectCurseForge(
        zip: ZipFile,
        manifestEntry: ZipEntry,
        entries: List<ZipEntry>,
        archive: Path
    ): ModpackArchivePreview {
        val manifest = json.decodeFromString<CurseManifest>(readText(zip, manifestEntry))
        require(manifest.overrides == null || manifest.overrides == OVERRIDES) {
            "CurseForge整合包只支持根目录overrides"
        }
        val mcVersion = supportedVersion(manifest.minecraft.version)
        val loader = supportedLoader(
            manifest.minecraft.modLoaders.firstOrNull { it.primary }?.id
                ?: manifest.minecraft.modLoaders.firstOrNull()?.id,
            mcVersion
        )
        val refs = manifest.files.mapTo(linkedSetOf()) {
            ModFileRef(ModPlatform.CURSEFORGE, it.fileId.toString())
        }
        val lookup = catalog.getFiles(refs)
        require(lookup.missing.isEmpty() && lookup.platformFailures.isEmpty()) {
            "无法解析CurseForge文件：${lookup.missing.joinToString { it.fileId }}"
        }
        val projects = localizedProjects(lookup.found.values)
        val semaphore = Semaphore(FILE_PARALLELISM)
        val files = coroutineScope {
            manifest.files.map { item ->
                async {
                    semaphore.withPermit {
                        val file = requireNotNull(lookup.found[ModFileRef(ModPlatform.CURSEFORGE, item.fileId.toString())])
                        require(file.project.projectId == item.projectId.toString()) {
                            "CurseForge项目与文件不匹配：${item.projectId}/${item.fileId}"
                        }
                        require(file.fileSize > 0) { "CurseForge文件大小无效：${item.fileId}" }
                        val download = catalog.resolveDownload(file)
                        validateUrl(download.url, MODRINTH_HOSTS+CURSEFORGE_HOSTS)
                        val project = projects[file.project]
                        ModpackArchiveFile(
                            key = "cf:${item.fileId}",
                            targetPath = safeTarget("mods/${download.fileName}"),
                            displayName = project?.name ?: file.displayName,
                            summary = project?.summary,
                            iconUrls = project?.iconUrls.orEmpty(),
                            size = file.fileSize,
                            digest = download.expectedDigest,
                            urls = listOf(download.url),
                            required = item.required
                        )
                    }
                }
            }.awaitAll()
        }
        validateTargetConflicts(files)
        val overrides = readOverrides(entries, includeClientOverrides = false)
        val embeddedMods = inspectEmbeddedMods(zip, overrides)
        validateEmbeddedModConflicts(files, embeddedMods)
        return ModpackArchivePreview(
            archive = archive,
            archiveSize = Files.size(archive),
            archiveModifiedAt = Files.getLastModifiedTime(archive).toMillis(),
            format = ModpackArchiveFormat.CURSEFORGE,
            name = manifest.name.trim().ifEmpty { archive.fileName.toString().substringBeforeLast('.') },
            summary = null,
            mcVersion = mcVersion,
            loader = loader,
            files = files,
            embeddedMods = embeddedMods,
            overrides = overrides
        )
    }

    private suspend fun inspectModrinth(
        zip: ZipFile,
        manifestEntry: ZipEntry,
        entries: List<ZipEntry>,
        archive: Path
    ): ModpackArchivePreview {
        val index = json.decodeFromString<ModrinthIndex>(readText(zip, manifestEntry))
        require(index.formatVersion > 0) { "不支持的Modrinth整合包格式版本：${index.formatVersion}" }
        require(index.game.equals("minecraft", ignoreCase = true)) { "不支持的游戏类型：${index.game}" }
        val mcVersion = supportedVersion(index.dependencies["minecraft"].orEmpty())
        val loaderEntry = index.dependencies.keys.firstOrNull { ModLoader.from(it) != null }
        val loader = supportedLoader(loaderEntry, mcVersion)
        val clientFiles = index.files.mapIndexedNotNull { indexNumber, entry ->
            when (entry.env?.client ?: Environment.REQUIRED) {
                Environment.UNSUPPORTED -> null
                Environment.REQUIRED, Environment.OPTIONAL -> {
                    val sha1 = entry.hashes["sha1"]?.trim().orEmpty()
                    require(sha1.isNotEmpty()) { "Modrinth文件缺少SHA-1：${entry.path}" }
                    require(entry.fileSize >= 0) { "Modrinth文件大小无效：${entry.path}" }
                    require(entry.downloads.isNotEmpty()) { "Modrinth文件缺少下载地址：${entry.path}" }
                    entry.downloads.forEach { validateUrl(it, MODRINTH_HOSTS+CURSEFORGE_HOSTS) }
                    ParsedModrinthFile(indexNumber, entry, sha1.lowercase())
                }
            }
        }
        val refsByIndex = clientFiles.mapNotNull { parsed ->
            parsed.entry.modrinthFileRef()?.let { parsed.index to it }
        }.toMap()
        val matchedFiles = if (refsByIndex.isEmpty()) {
            emptyMap()
        } else {
            try {
                catalog.getFiles(refsByIndex.values.toSet()).found
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                emptyMap()
            }
        }
        val projects = localizedProjects(matchedFiles.values)
        val files = clientFiles.map { parsed ->
            val entry = parsed.entry
            val matchedFile = refsByIndex[parsed.index]?.let(matchedFiles::get)
            val project = matchedFile?.project?.let(projects::get)
            ModpackArchiveFile(
                key = "mr:${parsed.index}",
                targetPath = safeTarget(entry.path),
                displayName = project?.name ?: matchedFile?.displayName ?: entry.path.substringAfterLast('/'),
                summary = project?.summary,
                iconUrls = project?.iconUrls.orEmpty(),
                size = entry.fileSize,
                digest = ExpectedDigest(DigestAlgorithm.SHA1, parsed.sha1),
                urls = entry.downloads.distinct(),
                required = entry.env?.client != Environment.OPTIONAL
            )
        }
        validateTargetConflicts(files)
        val overrides = readOverrides(entries, includeClientOverrides = true)
        val embeddedMods = inspectEmbeddedMods(zip, overrides)
        validateEmbeddedModConflicts(files, embeddedMods)
        return ModpackArchivePreview(
            archive = archive,
            archiveSize = Files.size(archive),
            archiveModifiedAt = Files.getLastModifiedTime(archive).toMillis(),
            format = ModpackArchiveFormat.MODRINTH,
            name = index.name.trim().ifEmpty { archive.fileName.toString().substringBeforeLast('.') },
            summary = index.summary?.trim()?.ifEmpty { null },
            mcVersion = mcVersion,
            loader = loader,
            files = files,
            embeddedMods = embeddedMods,
            overrides = overrides
        )
    }

    private suspend fun inspectEmbeddedMods(
        zip: ZipFile,
        overrides: List<ModpackArchiveOverride>
    ): List<ModpackArchiveEmbeddedMod> {
        val modOverrides = overrides
            .filter {
                it.targetPath.substringBefore('/').equals("mods", ignoreCase = true) &&
                    it.targetPath.endsWith(".jar", ignoreCase = true)
            }
            .associateBy { it.targetPath.lowercase() }
            .values
            .toList()
        if (modOverrides.isEmpty()) return emptyList()

        val tempDirectory = Files.createTempDirectory("craftrdi-modpack-mods-")
        return try {
            val overrideByPath = linkedMapOf<Path, ModpackArchiveOverride>()
            modOverrides.forEachIndexed { index, override ->
                val tempFile = tempDirectory.resolve("$index.jar")
                val entry = requireNotNull(zip.getEntry(override.entryName)) { "覆盖文件已不存在：${override.entryName}" }
                zip.getInputStream(entry).use { input -> Files.copy(input, tempFile) }
                overrideByPath[tempFile] = override
            }
            val matchResult = try {
                catalog.matchLocalFiles(overrideByPath.keys.toList())
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }
            val matchesByPath = matchResult?.matched.orEmpty().associateBy { it.path }
            val projects = localizedProjects(matchesByPath.values.flatMap { it.matches })
            overrideByPath.map { (path, override) ->
                val matchedFile = matchesByPath[path]?.matches
                    ?.sortedByDescending { it.ref.platform == ModPlatform.MODRINTH }
                    ?.firstOrNull()
                val project = matchedFile?.project?.let(projects::get)
                ModpackArchiveEmbeddedMod(
                    key = "zip:${override.entryName}",
                    targetPath = override.targetPath,
                    displayName = project?.name ?: matchedFile?.displayName
                        ?: override.targetPath.substringAfterLast('/'),
                    summary = project?.summary,
                    iconUrls = project?.iconUrls.orEmpty(),
                    size = Files.size(path)
                )
            }
        } finally {
            tempDirectory.toFile().deleteRecursively()
        }
    }

    private suspend fun localizedProjects(files: Collection<ModFile>): Map<ModProjectRef, UnifiedModProject> {
        val refs = files.mapTo(linkedSetOf(), ModFile::project)
        if (refs.isEmpty()) return emptyMap()
        val rawProjects = try {
            catalog.getProjects(refs).found
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            return emptyMap()
        }
        val result = linkedMapOf<ModProjectRef, UnifiedModProject>()
        rawProjects.forEach { (ref, project) ->
            result[ref] = catalog.unify(listOf(project))
        }
        return result
    }

    private fun ModrinthFile.modrinthFileRef(): ModFileRef? = downloads.firstNotNullOfOrNull { value ->
        val uri = runCatching { URI(value) }.getOrNull() ?: return@firstNotNullOfOrNull null
        if (!uri.host.equals("cdn.modrinth.com", ignoreCase = true)) return@firstNotNullOfOrNull null
        val segments = uri.path.trim('/').split('/')
        segments.getOrNull(3)
            ?.takeIf { segments.getOrNull(0) == "data" && segments.getOrNull(2) == "versions" && it.isNotBlank() }
            ?.let { ModFileRef(ModPlatform.MODRINTH, it) }
    }

    private fun readEntries(zip: ZipFile): List<ZipEntry> {
        val entries = zip.entries().asSequence().toList()
        require(entries.size <= MAX_ARCHIVE_ENTRIES) { "压缩包条目超过$MAX_ARCHIVE_ENTRIES 个" }
        val knownSize = entries.asSequence().filterNot { it.isDirectory }.map { it.size }
            .filter { it >= 0 }.sum()
        require(knownSize <= MAX_EXTRACTED_BYTES) { "压缩包解压后超过20GB" }
        return entries
    }

    private fun readOverrides(entries: List<ZipEntry>, includeClientOverrides: Boolean): List<ModpackArchiveOverride> {
        val result = mutableListOf<ModpackArchiveOverride>()
        val layerPaths = mutableMapOf<Int, MutableSet<String>>()
        entries.forEach { entry ->
            if (entry.isDirectory) return@forEach
            val normalized = entry.name.replace('\\', '/')
            val (root, layer) = when {
                normalized.startsWith("$OVERRIDES/") -> OVERRIDES to 0
                includeClientOverrides && normalized.startsWith("$CLIENT_OVERRIDES/") -> CLIENT_OVERRIDES to 1
                else -> return@forEach
            }
            val target = safeTarget(normalized.removePrefix("$root/"))
            val key = target.lowercase()
            require(layerPaths.getOrPut(layer, ::linkedSetOf).add(key)) { "覆盖目录存在重复路径：$target" }
            result += ModpackArchiveOverride(entry.name, target, entry.size, layer)
        }
        return result.sortedWith(compareBy(ModpackArchiveOverride::layer).thenBy(ModpackArchiveOverride::entryName))
    }

    private fun supportedVersion(value: String): McVersion {
        val version = McVersion.from(value.trim())
        require(version != null && version.enabled) { "暂不支持MC版本${value.trim()}" }
        return version
    }

    private fun supportedLoader(value: String?, mcVersion: McVersion): ModLoader {
        val loader = value?.let(ModLoader::from)
        require(loader != null && loader in mcVersion.loaderVersions) { "暂不支持Mod加载器${value.orEmpty().ifBlank { "未知" }}" }
        return loader
    }

    private fun validateTargetConflicts(files: List<ModpackArchiveFile>) {
        val paths = linkedSetOf<String>()
        files.forEach { require(paths.add(it.targetPath.lowercase())) { "清单存在重复目标路径：${it.targetPath}" } }
    }

    private fun validateEmbeddedModConflicts(
        files: List<ModpackArchiveFile>,
        embeddedMods: List<ModpackArchiveEmbeddedMod>
    ) {
        val manifestTargets = files.mapTo(linkedSetOf()) { it.targetPath.lowercase() }
        embeddedMods.forEach { embedded ->
            require(embedded.targetPath.lowercase() !in manifestTargets) {
                "清单Mod与覆盖目录Mod路径冲突：${embedded.targetPath}"
            }
        }
    }

    private fun safeTarget(raw: String): String {
        val normalized = raw.replace('\\', '/').trimStart()
        require(normalized.isNotEmpty()) { "整合包文件路径为空" }
        require(!normalized.startsWith('/') && !DRIVE_PATH.matches(normalized)) { "整合包路径越界：$raw" }
        val parts = normalized.split('/').filter(String::isNotEmpty)
        require(parts.isNotEmpty() && parts.none { it == "." || it == ".." }) { "整合包路径越界：$raw" }
        return parts.joinToString("/")
    }

    private fun validateUrl(value: String, allowedHosts: Set<String>) {
        val uri = runCatching { URI(value) }.getOrElse { throw IllegalArgumentException("无效下载地址：$value") }
        require(uri.scheme.equals("https", ignoreCase = true) && uri.host?.lowercase() in allowedHosts) {
            "不允许的下载地址：$value"
        }
    }

    private fun readText(zip: ZipFile, entry: ZipEntry): String {
        require(entry.size <= MAX_MANIFEST_BYTES || entry.size < 0) { "整合包清单过大" }
        val bytes = zip.getInputStream(entry).use { it.readNBytes(MAX_MANIFEST_BYTES + 1) }
        require(bytes.size <= MAX_MANIFEST_BYTES) { "整合包清单过大" }
        return bytes.toString(StandardCharsets.UTF_8)
    }

    @Serializable
    private data class CurseManifest(
        val name: String,
        val minecraft: CurseMinecraft,
        val overrides: String? = null,
        val files: List<CurseFile> = emptyList()
    )

    @Serializable
    private data class CurseMinecraft(
        val version: String,
        val modLoaders: List<CurseLoader> = emptyList()
    )

    @Serializable
    private data class CurseLoader(val id: String, val primary: Boolean = false)

    @Serializable
    private data class CurseFile(
        @SerialName("projectID") val projectId: Int,
        @SerialName("fileID") val fileId: Int,
        val required: Boolean = true
    )

    @Serializable
    private data class ModrinthIndex(
        val formatVersion: Int,
        val game: String,
        val name: String,
        val summary: String? = null,
        val files: List<ModrinthFile> = emptyList(),
        val dependencies: Map<String, String> = emptyMap()
    )

    @Serializable
    private data class ModrinthFile(
        val path: String,
        val hashes: Map<String, String>,
        val env: ModrinthEnvironment? = null,
        val downloads: List<String> = emptyList(),
        val fileSize: Long
    )

    private data class ParsedModrinthFile(
        val index: Int,
        val entry: ModrinthFile,
        val sha1: String
    )

    @Serializable
    private data class ModrinthEnvironment(val client: Environment = Environment.REQUIRED)

    @Serializable
    private enum class Environment {
        @SerialName("required") REQUIRED,
        @SerialName("optional") OPTIONAL,
        @SerialName("unsupported") UNSUPPORTED
    }

    companion object {
        private const val CURSE_MANIFEST = "manifest.json"
        private const val MODRINTH_MANIFEST = "modrinth.index.json"
        private const val OVERRIDES = "overrides"
        private const val CLIENT_OVERRIDES = "client-overrides"
        private const val FILE_PARALLELISM = 8
        private const val MAX_ARCHIVE_ENTRIES = 100_000
        private const val MAX_EXTRACTED_BYTES = 20L * 1024 * 1024 * 1024
        private const val MAX_MANIFEST_BYTES = 4 * 1024 * 1024
        private val DRIVE_PATH = Regex("^[A-Za-z]:[/\\\\].*")
        private val MODRINTH_HOSTS = setOf("cdn.modrinth.com", "github.com", "raw.githubusercontent.com", "gitlab.com")
        private val CURSEFORGE_HOSTS = setOf("mediafilez.forgecdn.net", "edge.forgecdn.net", "media.forgecdn.net")
    }
}
