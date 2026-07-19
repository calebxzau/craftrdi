package calebxzau.craftrdi.client.modcatalog

import calebxzau.craftrdi.client.download.ExpectedDigest
import calebxzau.craftrdi.shared.model.ModLoader
import java.nio.file.Path
import java.time.Instant

enum class ModPlatform {
    CURSEFORGE,
    MODRINTH
}

data class ModProjectRef(
    val platform: ModPlatform,
    val projectId: String
)

data class ModFileRef(
    val platform: ModPlatform,
    val fileId: String
)

data class ModProject(
    val ref: ModProjectRef,
    val slug: String,
    val name: String,
    val summary: String,
    val iconUrl: String?,
    val downloadCount: Long,
    val updatedAt: Instant
)

data class ModFile(
    val ref: ModFileRef,
    val project: ModProjectRef,
    val displayName: String,
    val fileName: String,
    val releaseChannel: ReleaseChannel,
    val publishedAt: Instant,
    val fileSize: Long,
    val minecraftVersions: Set<String>,
    val loaders: Set<ModLoader>,
    val expectedDigest: ExpectedDigest,
    val dependencies: List<ModDependency>,
    val versionNumber: String? = null
) {
    internal var knownDownloadUrl: String? = null
}

enum class ReleaseChannel {
    RELEASE,
    BETA,
    ALPHA
}

data class ModTarget(
    val minecraftVersion: String,
    val loader: ModLoader
) {
    init {
        require(minecraftVersion.isNotBlank()) { "Minecraft version cannot be blank" }
    }
}

data class ModFileFilter(
    val target: ModTarget,
    val channels: Set<ReleaseChannel> = setOf(ReleaseChannel.RELEASE)
) {
    init {
        require(channels.isNotEmpty()) { "At least one release channel is required" }
    }
}

enum class ModSearchSort {
    RELEVANCE,
    DOWNLOADS,
    UPDATED
}

data class SearchRequest(
    val query: String,
    val platform: ModPlatform,
    val target: ModTarget? = null,
    val sort: ModSearchSort = ModSearchSort.RELEVANCE,
    val page: Int = 0,
    val pageSize: Int = 20
) {
    init {
        require(page >= 0) { "Page cannot be negative" }
        require(pageSize in 1..50) { "Page size must be between 1 and 50" }
    }
}

data class SearchPage<T>(
    val items: List<T>,
    val page: Int,
    val pageSize: Int,
    val totalCount: Long
) {
    val hasNextPage: Boolean
        get() = (page + 1L) * pageSize < totalCount
}

sealed interface ModDependencyTarget {
    data class Project(val ref: ModProjectRef) : ModDependencyTarget
    data class File(val ref: ModFileRef) : ModDependencyTarget
}

data class ModDependency(
    val target: ModDependencyTarget,
    val requirement: DependencyRequirement
)

enum class DependencyRequirement {
    REQUIRED,
    OPTIONAL,
    INCOMPATIBLE,
    EMBEDDED,
    TOOL,
    INCLUDED
}

data class ResolvedDownload(
    val url: String,
    val fileName: String,
    val expectedDigest: ExpectedDigest
)

data class BatchLookup<K, V>(
    val found: Map<K, V>,
    val missing: Set<K>,
    val platformFailures: Map<ModPlatform, ModCatalogException> = emptyMap()
)

data class LocalFileMatch(
    val path: Path,
    val matches: List<ModFile>
)

data class LocalModMatchResult(
    val successfulPlatforms: Set<ModPlatform>,
    val platformFailures: Map<ModPlatform, ModCatalogException>,
    val matched: List<LocalFileMatch>,
    val unmatched: Set<Path>,
    val unreadable: Map<Path, String>
)
