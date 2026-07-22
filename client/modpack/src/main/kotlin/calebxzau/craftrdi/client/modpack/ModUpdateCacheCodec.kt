package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.ExpectedDigest
import calebxzau.craftrdi.client.modcatalog.DependencyRequirement
import calebxzau.craftrdi.client.modcatalog.ModDependency
import calebxzau.craftrdi.client.modcatalog.ModDependencyTarget
import calebxzau.craftrdi.client.modcatalog.ModFile
import calebxzau.craftrdi.client.modcatalog.ModFileRef
import calebxzau.craftrdi.client.modcatalog.ModPlatform
import calebxzau.craftrdi.client.modcatalog.ModProjectRef
import calebxzau.craftrdi.client.modcatalog.ReleaseChannel
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

private val UPDATE_CACHE_JSON = Json { ignoreUnknownKeys = true }

internal fun encodeCachedModFile(file: ModFile): String =
    UPDATE_CACHE_JSON.encodeToString(CachedModFile.from(file))

internal fun decodeCachedModFile(value: String): ModFile =
    UPDATE_CACHE_JSON.decodeFromString<CachedModFile>(value).toDomain()

@Serializable
private data class CachedModFile(
    val platform: String,
    val fileId: String,
    val projectPlatform: String,
    val projectId: String,
    val displayName: String,
    val fileName: String,
    val releaseChannel: String,
    val publishedAt: Long,
    val fileSize: Long,
    val minecraftVersions: List<String>,
    val loaders: List<String>,
    val digestAlgorithm: String,
    val digestValue: String,
    val dependencies: List<CachedModDependency>,
    val versionNumber: String?
) {
    fun toDomain() = ModFile(
        ref = ModFileRef(ModPlatform.valueOf(platform), fileId),
        project = ModProjectRef(ModPlatform.valueOf(projectPlatform), projectId),
        displayName = displayName,
        fileName = fileName,
        releaseChannel = ReleaseChannel.valueOf(releaseChannel),
        publishedAt = Instant.ofEpochMilli(publishedAt),
        fileSize = fileSize,
        minecraftVersions = minecraftVersions.toSet(),
        loaders = loaders.mapTo(linkedSetOf()) { ModLoader.valueOf(it) },
        expectedDigest = ExpectedDigest(DigestAlgorithm.valueOf(digestAlgorithm), digestValue),
        dependencies = dependencies.map(CachedModDependency::toDomain),
        versionNumber = versionNumber
    )

    companion object {
        fun from(file: ModFile) = CachedModFile(
            platform = file.ref.platform.name,
            fileId = file.ref.fileId,
            projectPlatform = file.project.platform.name,
            projectId = file.project.projectId,
            displayName = file.displayName,
            fileName = file.fileName,
            releaseChannel = file.releaseChannel.name,
            publishedAt = file.publishedAt.toEpochMilli(),
            fileSize = file.fileSize,
            minecraftVersions = file.minecraftVersions.sorted(),
            loaders = file.loaders.map { it.name }.sorted(),
            digestAlgorithm = file.expectedDigest.algorithm.name,
            digestValue = file.expectedDigest.value,
            dependencies = file.dependencies.map(CachedModDependency::from),
            versionNumber = file.versionNumber
        )
    }
}

@Serializable
private data class CachedModDependency(
    val targetType: String,
    val platform: String,
    val id: String,
    val requirement: String
) {
    fun toDomain() = ModDependency(
        target = when (targetType) {
            PROJECT_TARGET -> ModDependencyTarget.Project(
                ModProjectRef(ModPlatform.valueOf(platform), id)
            )
            FILE_TARGET -> ModDependencyTarget.File(
                ModFileRef(ModPlatform.valueOf(platform), id)
            )
            else -> error("未知缓存依赖目标：$targetType")
        },
        requirement = DependencyRequirement.valueOf(requirement)
    )

    companion object {
        fun from(dependency: ModDependency): CachedModDependency {
            val target = dependency.target
            return CachedModDependency(
                targetType = if (target is ModDependencyTarget.Project) PROJECT_TARGET else FILE_TARGET,
                platform = when (target) {
                    is ModDependencyTarget.Project -> target.ref.platform.name
                    is ModDependencyTarget.File -> target.ref.platform.name
                },
                id = when (target) {
                    is ModDependencyTarget.Project -> target.ref.projectId
                    is ModDependencyTarget.File -> target.ref.fileId
                },
                requirement = dependency.requirement.name
            )
        }
    }
}

private const val PROJECT_TARGET = "PROJECT"
private const val FILE_TARGET = "FILE"
