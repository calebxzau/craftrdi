package calebxzau.craftrdi.client.modcatalog

import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.ExpectedDigest
import calebxzau.craftrdi.shared.model.ModLoader
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.file.Path

internal class CurseForgeAdapter(
    httpClient: HttpClient,
    config: CurseForgeConfig
) : PlatformAdapter {
    override val platform = ModPlatform.CURSEFORGE
    private val transport = PlatformHttpTransport(
        httpClient = httpClient,
        platform = platform,
        baseUrl = config.baseUrl,
        defaultHeaders = mapOf("x-api-key" to config.apiKey)
    )

    override suspend fun matchLocalFiles(files: List<LocalFileHashes>): Map<Path, ModFile> {
        val filesByFingerprint = files.groupBy(LocalFileHashes::curseForgeFingerprint)
        val matches = linkedMapOf<Path, ModFile>()
        filesByFingerprint.keys.chunked(CURSEFORGE_FINGERPRINT_BATCH_SIZE).forEach { fingerprints ->
            val response = postJson<CfDataResponse<CfFingerprintDataDto>>(
                path = "fingerprints/$MINECRAFT_GAME_ID",
                body = Json.encodeToString(CfFingerprintRequest(fingerprints))
            )
            response.data.exactMatches.forEach { match ->
                val fingerprint = match.file.fileFingerprint ?: return@forEach
                val modFile = match.file.toDomain()
                filesByFingerprint[fingerprint].orEmpty().forEach { local ->
                    matches[local.path] = modFile
                }
            }
        }
        return matches
    }

    override suspend fun getProjects(ids: Set<String>): PlatformLookup<ModProject> {
        val numericIds = ids.mapNotNull { it.toIntOrNull() }
        val projects = numericIds.chunked(CURSEFORGE_BATCH_SIZE).flatMap { chunk ->
            postJson<CfDataResponse<List<CfProjectDto>>>(
                path = "mods",
                body = Json.encodeToString(CfProjectRequest(chunk))
            ).data
        }.filter { it.classId == MOD_CLASS_ID }
            .associate { it.id.toString() to it.toDomain() }
        return PlatformLookup(projects, ids - projects.keys)
    }

    override suspend fun getFiles(ids: Set<String>): PlatformLookup<ModFile> {
        val numericIds = ids.mapNotNull { it.toIntOrNull() }
        val files = numericIds.chunked(CURSEFORGE_BATCH_SIZE).flatMap { chunk ->
            postJson<CfDataResponse<List<CfFileDto>>>(
                path = "mods/files",
                body = Json.encodeToString(CfFileRequest(chunk))
            ).data
        }.associate { it.id.toString() to it.toDomain() }
        return PlatformLookup(files, ids - files.keys)
    }

    override suspend fun getUpdates(files: List<ModFile>, filter: ModFileFilter): PlatformLookup<ModFile> {
        val filesByProject = files.groupBy { it.project.projectId }
        val numericIds = filesByProject.keys.mapNotNull(String::toIntOrNull)
        val projects = numericIds.chunked(CURSEFORGE_BATCH_SIZE).flatMap { chunk ->
            postJson<CfDataResponse<List<CfProjectDto>>>(
                path = "mods",
                body = Json.encodeToString(CfProjectRequest(chunk))
            ).data
        }.associateBy { it.id.toString() }
        val found = linkedMapOf<String, ModFile>()
        filesByProject.forEach { (projectId, installedFiles) ->
            val latest = projects[projectId]?.latestFiles.orEmpty()
                .mapNotNull { runCatching { it.toDomain() }.getOrNull() }
                .filter { it.matches(filter) }
                .maxByOrNull(ModFile::publishedAt)
                ?: listFiles(projectId, filter).firstOrNull()
            latest?.let { file -> installedFiles.forEach { found[it.ref.fileId] = file } }
        }
        return PlatformLookup(found, files.mapTo(linkedSetOf()) { it.ref.fileId } - found.keys)
    }

    override suspend fun resolveDownload(file: ModFile): ResolvedDownload {
        require(file.ref.platform == platform) { "File does not belong to CurseForge" }
        val knownUrl = file.knownDownloadUrl
        val endpointUrl = knownUrl ?: requestDownloadUrl(file)
        val url = endpointUrl ?: deriveDownloadUrl(file)
        return ResolvedDownload(url, file.fileName, file.expectedDigest)
    }

    override suspend fun listFiles(projectId: String, filter: ModFileFilter): List<ModFile> {
        val numericId = projectId.toIntOrNull() ?: return emptyList()
        val files = linkedMapOf<Int, CfFileDto>()
        var index = 0
        while (true) {
            val response = getJson<CfFileListResponse>(
                path = "mods/$numericId/files",
                parameters = mapOf(
                    "gameVersion" to filter.target.minecraftVersion.trim(),
                    "modLoaderType" to filter.target.loader.curseForgeType().toString(),
                    "index" to index.toString(),
                    "pageSize" to CURSEFORGE_PAGE_SIZE.toString()
                )
            )
            response.data.forEach { files[it.id] = it }
            val pagination = response.pagination ?: break
            if (pagination.resultCount <= 0) break
            index += pagination.resultCount
            if (index >= pagination.totalCount) break
        }
        return files.values.asSequence()
            .map { it.toDomain() }
            .filter { it.releaseChannel in filter.channels }
            .sortedWith(compareByDescending<ModFile> { it.publishedAt }.thenBy { it.ref.fileId })
            .toList()
    }

    override suspend fun searchMods(request: SearchRequest): SearchPage<ModProject> {
        val parameters = buildMap {
            put("gameId", MINECRAFT_GAME_ID.toString())
            put("classId", MOD_CLASS_ID.toString())
            request.query.trim().takeIf(String::isNotBlank)?.let { put("searchFilter", it) }
            request.target?.let { target ->
                put("gameVersion", target.minecraftVersion.trim())
                put("modLoaderType", target.loader.curseForgeType().toString())
            }
            when (request.sort) {
                ModSearchSort.RELEVANCE -> Unit
                ModSearchSort.DOWNLOADS -> put("sortField", CURSEFORGE_SORT_DOWNLOADS.toString())
                ModSearchSort.UPDATED -> put("sortField", CURSEFORGE_SORT_UPDATED.toString())
            }
            put("sortOrder", "desc")
            put("index", (request.page * request.pageSize).toString())
            put("pageSize", request.pageSize.toString())
        }
        val response = getJson<CfProjectSearchResponse>("mods/search", parameters)
        return SearchPage(
            items = response.data.map { it.toDomain() },
            page = request.page,
            pageSize = request.pageSize,
            totalCount = response.pagination?.totalCount?.toLong() ?: response.data.size.toLong()
        )
    }

    private suspend fun requestDownloadUrl(file: ModFile): String? {
        val response = transport.get(
            path = "mods/${file.project.projectId}/files/${file.ref.fileId}/download-url",
            allowedStatuses = setOf(HttpStatusCode.Forbidden, HttpStatusCode.NotFound)
        )
        if (!response.status.isSuccess()) {
            response.bodyAsText()
            return null
        }
        return response.decodeCatalogResponse<CfDataResponse<String?>>(platform)
            .data
            ?.trim()
            ?.takeIf(String::isNotBlank)
    }

    private fun deriveDownloadUrl(file: ModFile): String {
        val fileId = file.ref.fileId
        if (fileId.length <= 4 || fileId.any { !it.isDigit() }) {
            throw ModCatalogException.DownloadUnavailable(file.ref)
        }
        val firstPart = fileId.take(4).toInt()
        val secondPart = fileId.drop(4).toInt()
        val encodedName = URLEncoder.encode(file.fileName, StandardCharsets.UTF_8).replace("+", "%20")
        return "https://mediafilez.forgecdn.net/files/$firstPart/$secondPart/$encodedName"
    }

    private fun CfProjectDto.toDomain(): ModProject = ModProject(
        ref = ModProjectRef(platform, id.toString()),
        slug = slug,
        name = name,
        summary = summary.orEmpty().trim(),
        iconUrl = logo?.url ?: logo?.thumbnailUrl,
        downloadCount = downloadCount ?: 0,
        updatedAt = dateModified.toCatalogInstant(platform)
    )

    private fun CfFileDto.toDomain(): ModFile {
        val name = fileName?.trim().orEmpty()
        if (id <= 0 || modId <= 0 || name.isEmpty()) throw invalidResponse()
        val digest = hashes.firstOrNull { it.algo == CURSEFORGE_SHA1_ALGORITHM }
            ?.value
            ?.trim()
            ?.takeIf(String::isNotBlank)
            ?.let { ExpectedDigest(DigestAlgorithm.SHA1, it.lowercase()) }
            ?: fileFingerprint?.let {
                ExpectedDigest(DigestAlgorithm.CURSEFORGE_MURMUR2, it.toString())
            }
            ?: throw invalidResponse()
        val ref = ModFileRef(platform, id.toString())
        return ModFile(
            ref = ref,
            project = ModProjectRef(platform, modId.toString()),
            displayName = displayName?.trim()?.takeIf(String::isNotBlank) ?: name,
            fileName = name,
            releaseChannel = releaseType.toReleaseChannel(),
            publishedAt = fileDate.toCatalogInstant(platform),
            fileSize = fileLength ?: fileSizeOnDisk ?: 0,
            minecraftVersions = gameVersions.filter { it.firstOrNull()?.isDigit() == true }.toSet(),
            loaders = gameVersions.mapNotNull(String::toSupportedModLoader).toSet(),
            expectedDigest = digest,
            dependencies = dependencies.mapNotNull { it.toDomain() }
        ).also { file ->
            file.knownDownloadUrl = downloadUrl?.trim()?.takeIf(String::isNotBlank)
        }
    }

    private fun CfDependencyDto.toDomain(): ModDependency? {
        val projectId = modId?.takeIf { it > 0 } ?: return null
        val requirement = when (relationType) {
            1 -> DependencyRequirement.EMBEDDED
            2 -> DependencyRequirement.OPTIONAL
            3 -> DependencyRequirement.REQUIRED
            4 -> DependencyRequirement.TOOL
            5 -> DependencyRequirement.INCOMPATIBLE
            6 -> DependencyRequirement.INCLUDED
            else -> return null
        }
        return ModDependency(
            target = ModDependencyTarget.Project(ModProjectRef(platform, projectId.toString())),
            requirement = requirement
        )
    }

    private suspend inline fun <reified T> getJson(
        path: String,
        parameters: Map<String, String> = emptyMap()
    ): T = transport.get(path, parameters).decodeCatalogResponse(platform)

    private suspend inline fun <reified T> postJson(path: String, body: String): T =
        transport.post(path, body).decodeCatalogResponse(platform)

    private fun invalidResponse(cause: Throwable? = null) =
        ModCatalogException.InvalidResponse(platform, cause)

    private fun Int?.toReleaseChannel(): ReleaseChannel = when (this) {
        1 -> ReleaseChannel.RELEASE
        2 -> ReleaseChannel.BETA
        3 -> ReleaseChannel.ALPHA
        else -> throw invalidResponse()
    }

    private fun ModLoader.curseForgeType(): Int = when (this) {
        ModLoader.forge, ModLoader.cleanroom -> 1
        ModLoader.neoforge -> 6
    }

    private fun ModFile.matches(filter: ModFileFilter): Boolean =
        releaseChannel in filter.channels &&
            (minecraftVersions.isEmpty() || filter.target.minecraftVersion in minecraftVersions) &&
            (loaders.isEmpty() || filter.target.loader in loaders)

    companion object {
        private const val MINECRAFT_GAME_ID = 432
        private const val MOD_CLASS_ID = 6L
        private const val CURSEFORGE_BATCH_SIZE = 50
        private const val CURSEFORGE_FINGERPRINT_BATCH_SIZE = 1_000
        private const val CURSEFORGE_PAGE_SIZE = 50
        private const val CURSEFORGE_SHA1_ALGORITHM = 1
        private const val CURSEFORGE_SORT_UPDATED = 3
        private const val CURSEFORGE_SORT_DOWNLOADS = 6
    }
}

@Serializable
private data class CfDataResponse<T>(val data: T)

@Serializable
private data class CfProjectRequest(
    val modIds: List<Int>,
    val filterPcOnly: Boolean = true
)

@Serializable
private data class CfFileRequest(val fileIds: List<Int>)

@Serializable
private data class CfFingerprintRequest(val fingerprints: List<Long>)

@Serializable
private data class CfProjectDto(
    val id: Int,
    val name: String,
    val slug: String,
    val summary: String? = null,
    val downloadCount: Long? = null,
    val classId: Long? = null,
    val logo: CfLogoDto? = null,
    val dateModified: String? = null,
    val latestFiles: List<CfFileDto> = emptyList()
)

@Serializable
private data class CfLogoDto(
    val thumbnailUrl: String? = null,
    val url: String? = null
)

@Serializable
private data class CfProjectSearchResponse(
    val data: List<CfProjectDto> = emptyList(),
    val pagination: CfPaginationDto? = null
)

@Serializable
private data class CfFileListResponse(
    val data: List<CfFileDto> = emptyList(),
    val pagination: CfPaginationDto? = null
)

@Serializable
private data class CfPaginationDto(
    val index: Int = 0,
    val pageSize: Int = 0,
    val resultCount: Int = 0,
    val totalCount: Int = 0
)

@Serializable
private data class CfFileDto(
    val id: Int,
    val modId: Int,
    val displayName: String? = null,
    val fileName: String? = null,
    val releaseType: Int? = null,
    val hashes: List<CfFileHashDto> = emptyList(),
    val fileDate: String? = null,
    val fileLength: Long? = null,
    val fileSizeOnDisk: Long? = null,
    val downloadUrl: String? = null,
    val gameVersions: List<String> = emptyList(),
    val dependencies: List<CfDependencyDto> = emptyList(),
    val fileFingerprint: Long? = null
)

@Serializable
private data class CfFileHashDto(
    val value: String? = null,
    val algo: Int? = null
)

@Serializable
private data class CfDependencyDto(
    val modId: Long? = null,
    val relationType: Int? = null
)

@Serializable
private data class CfFingerprintDataDto(
    val exactMatches: List<CfFingerprintMatchDto> = emptyList()
)

@Serializable
private data class CfFingerprintMatchDto(
    val id: Int = 0,
    val file: CfFileDto
)
