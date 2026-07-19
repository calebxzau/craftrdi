package calebxzau.craftrdi.client.modcatalog

import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.ExpectedDigest
import calebxzau.craftrdi.shared.model.ModLoader
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Path

internal class ModrinthAdapter(
    httpClient: HttpClient,
    config: ModrinthConfig
) : PlatformAdapter {
    override val platform = ModPlatform.MODRINTH
    private val transport = PlatformHttpTransport(
        httpClient = httpClient,
        platform = platform,
        baseUrl = config.baseUrl,
        defaultHeaders = mapOf(HttpHeaders.UserAgent to config.userAgent)
    )

    override suspend fun matchLocalFiles(files: List<LocalFileHashes>): Map<Path, ModFile> {
        val filesBySha1 = files.groupBy { it.sha1.lowercase() }
        val matches = linkedMapOf<Path, ModFile>()
        filesBySha1.keys.chunked(MODRINTH_BATCH_SIZE).forEach { hashes ->
            val versions = postJson<Map<String, MrVersionDto>>(
                path = "version_files",
                body = Json.encodeToString(MrHashRequest(hashes))
            )
            versions.forEach { (hash, version) ->
                val primary = version.primaryFile() ?: return@forEach
                if (!primary.hashes["sha1"].equals(hash, ignoreCase = true)) return@forEach
                val modFile = version.toDomain(primary)
                filesBySha1[hash.lowercase()].orEmpty().forEach { local ->
                    matches[local.path] = modFile
                }
            }
        }
        return matches
    }

    override suspend fun getProjects(ids: Set<String>): PlatformLookup<ModProject> {
        val projects = ids.chunked(MODRINTH_BATCH_SIZE).flatMap { chunk ->
            getJson<List<MrProjectDto>>(
                path = "projects",
                parameters = mapOf("ids" to Json.encodeToString(chunk))
            )
        }.filter { it.projectType == "mod" }
            .associate { it.id to it.toDomain() }
        return PlatformLookup(projects, ids - projects.keys)
    }

    override suspend fun getFiles(ids: Set<String>): PlatformLookup<ModFile> {
        val files = ids.chunked(MODRINTH_BATCH_SIZE).flatMap { chunk ->
            getJson<List<MrVersionDto>>(
                path = "versions",
                parameters = mapOf("ids" to Json.encodeToString(chunk))
            )
        }.associate { it.id to it.toDomain() }
        return PlatformLookup(files, ids - files.keys)
    }

    override suspend fun getUpdates(files: List<ModFile>, filter: ModFileFilter): PlatformLookup<ModFile> {
        val filesByHash = files
            .filter { it.expectedDigest.algorithm == DigestAlgorithm.SHA1 }
            .groupBy { it.expectedDigest.value.lowercase() }
        val found = linkedMapOf<String, ModFile>()
        val fallbackProjects = linkedSetOf<String>()
        filesByHash.keys.chunked(MODRINTH_BATCH_SIZE).forEach { hashes ->
            val updates = postJson<Map<String, MrVersionDto>>(
                path = "version_files/update",
                body = Json.encodeToString(
                    MrHashUpdateRequest(
                        hashes = hashes,
                        loaders = listOf(filter.target.loader.modrinthName()),
                        gameVersions = listOf(filter.target.minecraftVersion)
                    )
                )
            )
            updates.forEach { (hash, version) ->
                val update = version.toDomain()
                val installedFiles = filesByHash[hash.lowercase()].orEmpty()
                if (update.releaseChannel in filter.channels) {
                    installedFiles.forEach { found[it.ref.fileId] = update }
                } else {
                    installedFiles.mapTo(fallbackProjects) { it.project.projectId }
                }
            }
        }
        files.filter { it.project.projectId in fallbackProjects }
            .groupBy(ModFile::project)
            .forEach { (project, installedFiles) ->
                listFiles(project.projectId, filter).firstOrNull()?.let { latest ->
                    installedFiles.forEach { found[it.ref.fileId] = latest }
                }
            }
        return PlatformLookup(found, files.mapTo(linkedSetOf()) { it.ref.fileId } - found.keys)
    }

    override suspend fun resolveDownload(file: ModFile): ResolvedDownload {
        require(file.ref.platform == platform) { "File does not belong to Modrinth" }
        var url = file.knownDownloadUrl
        if (url == null) {
            val response = transport.get(
                path = "version/${file.ref.fileId}",
                allowedStatuses = setOf(HttpStatusCode.NotFound)
            )
            if (!response.status.isSuccess()) {
                response.bodyAsText()
                throw ModCatalogException.DownloadUnavailable(file.ref)
            }
            url = response.decodeCatalogResponse<MrVersionDto>(platform).toDomain().knownDownloadUrl
        }
        return ResolvedDownload(
            url = url ?: throw ModCatalogException.DownloadUnavailable(file.ref),
            fileName = file.fileName,
            expectedDigest = file.expectedDigest
        )
    }

    override suspend fun listFiles(projectId: String, filter: ModFileFilter): List<ModFile> {
        val versions = getJson<List<MrVersionDto>>(
            path = "project/$projectId/version",
            parameters = mapOf(
                "game_versions" to Json.encodeToString(listOf(filter.target.minecraftVersion.trim())),
                "loaders" to Json.encodeToString(listOf(filter.target.loader.modrinthName()))
            )
        )
        return versions.asSequence()
            .map { it.toDomain() }
            .filter { it.releaseChannel in filter.channels }
            .distinctBy { it.ref }
            .sortedWith(compareByDescending<ModFile> { it.publishedAt }.thenBy { it.ref.fileId })
            .toList()
    }

    override suspend fun searchMods(request: SearchRequest): SearchPage<ModProject> {
        val facets = buildList {
            add(listOf("project_type:mod"))
            request.target?.let { target ->
                add(listOf("versions:${target.minecraftVersion.trim()}"))
                add(listOf("categories:${target.loader.modrinthName()}"))
            }
        }
        val parameters = buildMap {
            request.query.trim().takeIf(String::isNotBlank)?.let { put("query", it) }
            put("facets", Json.encodeToString(facets))
            put("index", request.sort.modrinthName())
            put("offset", (request.page * request.pageSize).toString())
            put("limit", request.pageSize.toString())
        }
        val response = getJson<MrSearchResponse>("search", parameters)
        return SearchPage(
            items = response.hits.filter { it.projectType == "mod" }.map { it.toDomain() },
            page = request.page,
            pageSize = request.pageSize,
            totalCount = response.totalHits
        )
    }

    private fun MrProjectDto.toDomain(): ModProject = ModProject(
        ref = ModProjectRef(platform, id),
        slug = slug,
        name = title,
        summary = description.orEmpty().trim(),
        iconUrl = iconUrl,
        downloadCount = downloads,
        updatedAt = updated.toCatalogInstant(platform)
    )

    private fun MrSearchHitDto.toDomain(): ModProject = ModProject(
        ref = ModProjectRef(platform, projectId),
        slug = slug,
        name = title,
        summary = description.orEmpty().trim(),
        iconUrl = iconUrl,
        downloadCount = downloads,
        updatedAt = dateModified.toCatalogInstant(platform)
    )

    private fun MrVersionDto.toDomain(primary: MrFileDto = primaryFile() ?: throw invalidResponse()): ModFile {
        val sha1 = primary.hashes["sha1"]?.trim()?.takeIf(String::isNotBlank)
            ?: throw invalidResponse()
        val fileName = primary.filename.trim().takeIf(String::isNotBlank)
            ?: throw invalidResponse()
        val directUrl = primary.url.trim().takeIf(String::isNotBlank)
            ?: throw invalidResponse()
        val ref = ModFileRef(platform, id)
        return ModFile(
            ref = ref,
            project = ModProjectRef(platform, projectId),
            displayName = name.trim().takeIf(String::isNotBlank) ?: versionNumber,
            fileName = fileName,
            releaseChannel = versionType.toReleaseChannel(),
            publishedAt = datePublished.toCatalogInstant(platform),
            fileSize = primary.size ?: 0,
            minecraftVersions = gameVersions.toSet(),
            loaders = loaders.mapNotNull(String::toSupportedModLoader).toSet(),
            expectedDigest = ExpectedDigest(DigestAlgorithm.SHA1, sha1.lowercase()),
            dependencies = dependencies.mapNotNull { it.toDomain() },
            versionNumber = versionNumber
        ).also { file ->
            file.knownDownloadUrl = directUrl
        }
    }

    private fun MrVersionDto.primaryFile(): MrFileDto? =
        files.firstOrNull(MrFileDto::primary) ?: files.firstOrNull()

    private fun MrDependencyDto.toDomain(): ModDependency? {
        val target = when {
            !versionId.isNullOrBlank() -> ModDependencyTarget.File(
                ModFileRef(platform, versionId)
            )

            !projectId.isNullOrBlank() -> ModDependencyTarget.Project(
                ModProjectRef(platform, projectId)
            )

            else -> return null
        }
        val requirement = when (dependencyType) {
            "required" -> DependencyRequirement.REQUIRED
            "optional" -> DependencyRequirement.OPTIONAL
            "incompatible" -> DependencyRequirement.INCOMPATIBLE
            "embedded" -> DependencyRequirement.EMBEDDED
            else -> return null
        }
        return ModDependency(target, requirement)
    }

    private suspend inline fun <reified T> getJson(
        path: String,
        parameters: Map<String, String> = emptyMap()
    ): T = transport.get(path, parameters).decodeCatalogResponse(platform)

    private suspend inline fun <reified T> postJson(path: String, body: String): T =
        transport.post(path, body).decodeCatalogResponse(platform)

    private fun invalidResponse(cause: Throwable? = null) =
        ModCatalogException.InvalidResponse(platform, cause)

    private fun String?.toReleaseChannel(): ReleaseChannel = when (this) {
        "release" -> ReleaseChannel.RELEASE
        "beta" -> ReleaseChannel.BETA
        "alpha" -> ReleaseChannel.ALPHA
        else -> throw invalidResponse()
    }

    private fun ModLoader.modrinthName(): String = when (this) {
        ModLoader.forge, ModLoader.cleanroom -> "forge"
        ModLoader.neoforge -> "neoforge"
    }

    private fun ModSearchSort.modrinthName(): String = when (this) {
        ModSearchSort.RELEVANCE -> "relevance"
        ModSearchSort.DOWNLOADS -> "downloads"
        ModSearchSort.UPDATED -> "updated"
    }

    companion object {
        private const val MODRINTH_BATCH_SIZE = 100
    }
}

@Serializable
private data class MrHashRequest(
    val hashes: List<String>,
    val algorithm: String = "sha1"
)

@Serializable
private data class MrHashUpdateRequest(
    val hashes: List<String>,
    val algorithm: String = "sha1",
    val loaders: List<String>,
    @SerialName("game_versions") val gameVersions: List<String>
)

@Serializable
private data class MrProjectDto(
    val id: String,
    val slug: String,
    val title: String,
    val description: String? = null,
    @SerialName("project_type") val projectType: String,
    val downloads: Long = 0,
    @SerialName("icon_url") val iconUrl: String? = null,
    val updated: String? = null
)

@Serializable
private data class MrVersionDto(
    val id: String,
    val name: String,
    @SerialName("version_number") val versionNumber: String,
    @SerialName("project_id") val projectId: String,
    @SerialName("version_type") val versionType: String? = null,
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    @SerialName("date_published") val datePublished: String? = null,
    val files: List<MrFileDto> = emptyList(),
    val dependencies: List<MrDependencyDto> = emptyList()
)

@Serializable
private data class MrFileDto(
    val filename: String,
    val url: String,
    val primary: Boolean = false,
    val size: Long? = null,
    val hashes: Map<String, String> = emptyMap()
)

@Serializable
private data class MrDependencyDto(
    @SerialName("version_id") val versionId: String? = null,
    @SerialName("project_id") val projectId: String? = null,
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("dependency_type") val dependencyType: String? = null
)

@Serializable
private data class MrSearchResponse(
    val hits: List<MrSearchHitDto> = emptyList(),
    @SerialName("total_hits") val totalHits: Long = 0
)

@Serializable
private data class MrSearchHitDto(
    val slug: String,
    val title: String,
    val description: String? = null,
    @SerialName("project_type") val projectType: String,
    val downloads: Long = 0,
    @SerialName("icon_url") val iconUrl: String? = null,
    @SerialName("project_id") val projectId: String,
    @SerialName("date_modified") val dateModified: String? = null
)
