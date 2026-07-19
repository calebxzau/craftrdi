package calebxzau.craftrdi.client.modcatalog

import java.nio.file.Path

internal data class LocalFileHashes(
    val path: Path,
    val sha1: String,
    val curseForgeFingerprint: Long
)

internal data class PlatformLookup<V>(
    val found: Map<String, V>,
    val missing: Set<String>
)

internal interface PlatformAdapter {
    val platform: ModPlatform

    suspend fun matchLocalFiles(files: List<LocalFileHashes>): Map<Path, ModFile>

    suspend fun getProjects(ids: Set<String>): PlatformLookup<ModProject>

    suspend fun getFiles(ids: Set<String>): PlatformLookup<ModFile>

    suspend fun getUpdates(files: List<ModFile>, filter: ModFileFilter): PlatformLookup<ModFile>

    suspend fun resolveDownload(file: ModFile): ResolvedDownload

    suspend fun listFiles(projectId: String, filter: ModFileFilter): List<ModFile>

    suspend fun searchMods(request: SearchRequest): SearchPage<ModProject>
}
