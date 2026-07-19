package calebxzau.craftrdi.client.modcatalog

import io.ktor.client.HttpClient
import java.nio.file.Path

interface ModCatalog {
    suspend fun matchLocalFiles(files: List<Path>): LocalModMatchResult

    suspend fun getProjects(
        refs: Set<ModProjectRef>
    ): BatchLookup<ModProjectRef, ModProject>

    suspend fun getFiles(
        refs: Set<ModFileRef>
    ): BatchLookup<ModFileRef, ModFile>

    suspend fun getUpdates(
        files: Set<ModFile>,
        filter: ModFileFilter
    ): BatchLookup<ModFileRef, ModFile> {
        val found = linkedMapOf<ModFileRef, ModFile>()
        files.groupBy(ModFile::project).forEach { (project, installedFiles) ->
            listFiles(project, filter).firstOrNull()?.let { latest ->
                installedFiles.forEach { file -> found[file.ref] = latest }
            }
        }
        return BatchLookup(found, files.mapTo(linkedSetOf(), ModFile::ref) - found.keys)
    }

    suspend fun resolveDownload(file: ModFile): ResolvedDownload

    suspend fun listFiles(
        project: ModProjectRef,
        filter: ModFileFilter
    ): List<ModFile>

    suspend fun searchMods(request: SearchRequest): SearchPage<ModProject>
}

data class CurseForgeConfig(
    val apiKey: String = DEFAULT_CURSEFORGE_API_KEY,
    val baseUrl: String = "https://api.curseforge.com/v1"
) {
    init {
        require(apiKey.isNotBlank()) { "CurseForge API key cannot be blank" }
        require(baseUrl.isNotBlank()) { "CurseForge base URL cannot be blank" }
    }
}

data class ModrinthConfig(
    val userAgent: String = "craftrdi",
    val baseUrl: String = "https://api.modrinth.com/v2"
) {
    init {
        require(userAgent.isNotBlank()) { "Modrinth User-Agent cannot be blank" }
        require(baseUrl.isNotBlank()) { "Modrinth base URL cannot be blank" }
    }
}

fun createModCatalog(
    httpClient: HttpClient,
    curseForgeConfig: CurseForgeConfig? = CurseForgeConfig(),
    modrinthConfig: ModrinthConfig? = ModrinthConfig()
): ModCatalog = DefaultModCatalog(httpClient, curseForgeConfig, modrinthConfig)

private val DEFAULT_CURSEFORGE_API_KEY: String = byteArrayOf(
    36, 50, 97, 36, 49, 48, 36, 55, 87, 87, 86, 49, 87, 69, 76, 99, 119, 88, 56, 88,
    112, 55, 100, 54, 56, 77, 72, 115, 46, 53, 103, 114, 84, 121, 90, 86, 97, 54,
    83, 121, 110, 121, 101, 83, 121, 77, 104, 49, 114, 115, 69, 56, 57, 110, 73,
    97, 48, 57, 122, 79
).decodeToString()
