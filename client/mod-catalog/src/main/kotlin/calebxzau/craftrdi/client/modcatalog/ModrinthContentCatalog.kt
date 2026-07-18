package calebxzau.craftrdi.client.modcatalog

import io.ktor.client.HttpClient
import io.ktor.http.HttpHeaders
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

enum class ModrinthContentType(val projectType: String) {
    RESOURCE_PACK("resourcepack"),
    SHADER_PACK("shader")
}

enum class ContentSearchSort(val index: String) {
    RELEVANCE("relevance"),
    DOWNLOADS("downloads"),
    UPDATED("updated")
}

data class ContentSearchRequest(
    val query: String = "",
    val type: ModrinthContentType,
    val minecraftVersion: String,
    val sort: ContentSearchSort = ContentSearchSort.RELEVANCE,
    val page: Int = 0,
    val pageSize: Int = 20
)

data class ContentProjectSummary(
    val id: String,
    val slug: String,
    val name: String,
    val summary: String,
    val iconUrl: String?,
    val bannerUrl: String?,
    val downloads: Long,
    val follows: Long,
    val updatedAt: Instant
)

data class ContentProjectDetails(
    val id: String,
    val name: String,
    val summary: String,
    val description: String,
    val iconUrl: String?,
    val downloads: Long,
    val followers: Long,
    val gallery: List<String>,
    val slug: String = ""
)

data class ContentVersionFile(
    val fileName: String,
    val url: String,
    val size: Long,
    val sha1: String
)

data class ContentVersion(
    val id: String,
    val name: String,
    val versionNumber: String,
    val publishedAt: Instant,
    val releaseChannel: ReleaseChannel,
    val changelog: String,
    val file: ContentVersionFile
)

interface ModrinthContentCatalog {
    suspend fun search(request: ContentSearchRequest): SearchPage<ContentProjectSummary>
    suspend fun getProject(projectId: String): ContentProjectDetails
    suspend fun listVersions(projectId: String, minecraftVersion: String): List<ContentVersion>
}

fun createModrinthContentCatalog(
    httpClient: HttpClient,
    config: ModrinthConfig = ModrinthConfig()
): ModrinthContentCatalog = DefaultModrinthContentCatalog(httpClient, config)

private class DefaultModrinthContentCatalog(
    httpClient: HttpClient,
    config: ModrinthConfig
) : ModrinthContentCatalog {
    private val platform = ModPlatform.MODRINTH
    private val transport = PlatformHttpTransport(
        httpClient = httpClient,
        platform = platform,
        baseUrl = config.baseUrl,
        defaultHeaders = mapOf(HttpHeaders.UserAgent to config.userAgent)
    )

    override suspend fun search(request: ContentSearchRequest): SearchPage<ContentProjectSummary> {
        require(request.page >= 0) { "页码不能为负数" }
        require(request.pageSize in 1..50) { "每页数量必须在1到50之间" }
        val facets = listOf(
            listOf("project_type:${request.type.projectType}"),
            listOf("versions:${request.minecraftVersion.trim()}")
        )
        val parameters = buildMap {
            request.query.trim().takeIf(String::isNotEmpty)?.let { put("query", it) }
            put("facets", Json.encodeToString(facets))
            put("index", request.sort.index)
            put("offset", (request.page * request.pageSize).toString())
            put("limit", request.pageSize.toString())
        }
        val response = getJson<ContentSearchResponse>("search", parameters)
        return SearchPage(
            items = response.hits
                .filter { it.projectType == request.type.projectType }
                .map { it.toSummary() },
            page = request.page,
            pageSize = request.pageSize,
            totalCount = response.totalHits
        )
    }

    override suspend fun getProject(projectId: String): ContentProjectDetails {
        val project = getJson<ContentProjectDto>("project/$projectId")
        return ContentProjectDetails(
            id = project.id,
            name = project.title,
            summary = project.description.orEmpty(),
            description = project.body.orEmpty(),
            iconUrl = project.iconUrl,
            downloads = project.downloads,
            followers = project.followers,
            gallery = project.gallery.mapNotNull { it.url.takeIf(String::isNotBlank) },
            slug = project.slug
        )
    }

    override suspend fun listVersions(projectId: String, minecraftVersion: String): List<ContentVersion> =
        getJson<List<ContentVersionDto>>(
            path = "project/$projectId/version",
            parameters = mapOf(
                "game_versions" to Json.encodeToString(listOf(minecraftVersion.trim()))
            )
        ).mapNotNull { it.toVersion() }
            .sortedByDescending(ContentVersion::publishedAt)

    private fun ContentSearchHitDto.toSummary() = ContentProjectSummary(
        id = projectId,
        slug = slug,
        name = title,
        summary = description.orEmpty(),
        iconUrl = iconUrl,
        bannerUrl = featuredGallery ?: gallery.firstOrNull(),
        downloads = downloads,
        follows = follows,
        updatedAt = dateModified.toCatalogInstant(platform)
    )

    private fun ContentVersionDto.toVersion(): ContentVersion? {
        val primary = files.firstOrNull { it.primary } ?: files.firstOrNull() ?: return null
        val sha1 = primary.hashes["sha1"]?.takeIf(String::isNotBlank) ?: return null
        return ContentVersion(
            id = id,
            name = name,
            versionNumber = versionNumber,
            publishedAt = datePublished.toCatalogInstant(platform),
            releaseChannel = when (versionType) {
                "alpha" -> ReleaseChannel.ALPHA
                "beta" -> ReleaseChannel.BETA
                else -> ReleaseChannel.RELEASE
            },
            changelog = changelog.orEmpty(),
            file = ContentVersionFile(
                fileName = primary.filename,
                url = primary.url,
                size = primary.size ?: -1,
                sha1 = sha1
            )
        )
    }

    private suspend inline fun <reified T> getJson(
        path: String,
        parameters: Map<String, String> = emptyMap()
    ): T = transport.get(path, parameters).decodeCatalogResponse(platform)
}

@Serializable
private data class ContentSearchResponse(
    val hits: List<ContentSearchHitDto>,
    val offset: Int,
    val limit: Int,
    @SerialName("total_hits") val totalHits: Long
)

@Serializable
private data class ContentSearchHitDto(
    @SerialName("project_id") val projectId: String,
    val slug: String,
    val title: String,
    val description: String? = null,
    @SerialName("project_type") val projectType: String,
    val downloads: Long = 0,
    val follows: Long = 0,
    @SerialName("icon_url") val iconUrl: String? = null,
    val gallery: List<String> = emptyList(),
    @SerialName("featured_gallery") val featuredGallery: String? = null,
    @SerialName("date_modified") val dateModified: String? = null
)

@Serializable
private data class ContentProjectDto(
    val id: String,
    val slug: String = "",
    val title: String,
    val description: String? = null,
    val body: String? = null,
    val downloads: Long = 0,
    val followers: Long = 0,
    @SerialName("icon_url") val iconUrl: String? = null,
    val gallery: List<ContentGalleryDto> = emptyList()
)

@Serializable
private data class ContentGalleryDto(val url: String = "")

@Serializable
private data class ContentVersionDto(
    val id: String,
    val name: String,
    @SerialName("version_number") val versionNumber: String,
    @SerialName("date_published") val datePublished: String? = null,
    @SerialName("version_type") val versionType: String? = null,
    val changelog: String? = null,
    val files: List<ContentFileDto> = emptyList()
)

@Serializable
private data class ContentFileDto(
    val filename: String,
    val url: String,
    val size: Long? = null,
    val primary: Boolean = false,
    val hashes: Map<String, String> = emptyMap()
)
