package calebxzau.craftrdi.client.modcatalog

import io.ktor.client.HttpClient
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import java.nio.file.Path
import kotlin.coroutines.cancellation.CancellationException

class DefaultModCatalog(
    httpClient: HttpClient,
    curseForgeConfig: CurseForgeConfig? = CurseForgeConfig(),
    modrinthConfig: ModrinthConfig? = ModrinthConfig()
) : ModCatalog {
    private val adapters: Map<ModPlatform, PlatformAdapter> = buildMap {
        curseForgeConfig?.let { put(ModPlatform.CURSEFORGE, CurseForgeAdapter(httpClient, it)) }
        modrinthConfig?.let { put(ModPlatform.MODRINTH, ModrinthAdapter(httpClient, it)) }
    }

    init {
        require(adapters.isNotEmpty()) { "At least one mod platform must be configured" }
    }

    override suspend fun matchLocalFiles(files: List<Path>): LocalModMatchResult {
        val hashedFiles = mutableListOf<LocalFileHashes>()
        val unreadable = linkedMapOf<Path, String>()
        files.distinct().forEach { path ->
            try {
                hashedFiles += hashLocalFile(path)
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                unreadable[path] = cause.message ?: cause::class.simpleName.orEmpty()
            }
        }

        if (hashedFiles.isEmpty()) {
            return LocalModMatchResult(
                successfulPlatforms = emptySet(),
                platformFailures = emptyMap(),
                matched = emptyList(),
                unmatched = emptySet(),
                unreadable = unreadable
            )
        }

        val results = supervisorScope {
            adapters.values.map { adapter ->
                async {
                    try {
                        PlatformResult.Success(adapter.platform, adapter.matchLocalFiles(hashedFiles))
                    } catch (cause: CancellationException) {
                        throw cause
                    } catch (cause: Exception) {
                        PlatformResult.Failure(
                            adapter.platform,
                            cause as? ModCatalogException
                                ?: ModCatalogException.NetworkFailure(adapter.platform, cause)
                        )
                    }
                }
            }.awaitAll()
        }

        val failures = results.filterIsInstance<PlatformResult.Failure>()
            .associate { it.platform to it.cause }
        val successful = results.filterIsInstance<PlatformResult.Success<*>>()
        if (successful.isEmpty()) throw ModCatalogException.AllPlatformsFailed(failures)

        val matchesByPath = linkedMapOf<Path, MutableList<ModFile>>()
        successful.forEach { result ->
            @Suppress("UNCHECKED_CAST")
            (result.value as Map<Path, ModFile>).forEach { (path, file) ->
                matchesByPath.getOrPut(path, ::mutableListOf) += file
            }
        }

        return LocalModMatchResult(
            successfulPlatforms = successful.mapTo(linkedSetOf()) { it.platform },
            platformFailures = failures,
            matched = hashedFiles.mapNotNull { hashes ->
                matchesByPath[hashes.path]?.let { LocalFileMatch(hashes.path, it) }
            },
            unmatched = hashedFiles.mapTo(linkedSetOf()) { it.path } - matchesByPath.keys,
            unreadable = unreadable
        )
    }

    override suspend fun getProjects(
        refs: Set<ModProjectRef>
    ): BatchLookup<ModProjectRef, ModProject> = batchLookup(
        refs = refs,
        platformOf = ModProjectRef::platform,
        idOf = ModProjectRef::projectId,
        request = PlatformAdapter::getProjects
    )

    override suspend fun getFiles(
        refs: Set<ModFileRef>
    ): BatchLookup<ModFileRef, ModFile> = batchLookup(
        refs = refs,
        platformOf = ModFileRef::platform,
        idOf = ModFileRef::fileId,
        request = PlatformAdapter::getFiles
    )

    override suspend fun getUpdates(
        files: Set<ModFile>,
        filter: ModFileFilter
    ): BatchLookup<ModFileRef, ModFile> {
        if (files.isEmpty()) return BatchLookup(emptyMap(), emptySet())
        val grouped = files.groupBy { it.ref.platform }
        val results = supervisorScope {
            grouped.map { (platform, platformFiles) ->
                async {
                    val adapter = adapters[platform]
                        ?: return@async PlatformResult.Failure(
                            platform,
                            ModCatalogException.PlatformUnavailable(platform)
                        )
                    try {
                        PlatformResult.Success(platform, adapter.getUpdates(platformFiles, filter))
                    } catch (cause: CancellationException) {
                        throw cause
                    } catch (cause: Exception) {
                        PlatformResult.Failure(
                            platform,
                            cause as? ModCatalogException ?: ModCatalogException.NetworkFailure(platform, cause)
                        )
                    }
                }
            }.awaitAll()
        }
        val failures = results.filterIsInstance<PlatformResult.Failure>()
            .associate { it.platform to it.cause }
        val successful = results.filterIsInstance<PlatformResult.Success<*>>()
        if (successful.isEmpty()) throw ModCatalogException.AllPlatformsFailed(failures)

        val found = linkedMapOf<ModFileRef, ModFile>()
        val missing = linkedSetOf<ModFileRef>()
        successful.forEach { result ->
            @Suppress("UNCHECKED_CAST")
            val lookup = result.value as PlatformLookup<ModFile>
            grouped.getValue(result.platform).forEach { installed ->
                lookup.found[installed.ref.fileId]?.let { found[installed.ref] = it }
                if (installed.ref.fileId in lookup.missing) missing += installed.ref
            }
        }
        return BatchLookup(found, missing, failures)
    }

    override suspend fun resolveDownload(file: ModFile): ResolvedDownload =
        adapter(file.ref.platform).resolveDownload(file)

    override suspend fun listFiles(
        project: ModProjectRef,
        filter: ModFileFilter
    ): List<ModFile> = adapter(project.platform).listFiles(project.projectId, filter)

    override suspend fun searchMods(request: SearchRequest): SearchPage<ModProject> =
        adapter(request.platform).searchMods(request)

    private fun adapter(platform: ModPlatform): PlatformAdapter =
        adapters[platform] ?: throw ModCatalogException.PlatformUnavailable(platform)

    private suspend fun <Ref, Value> batchLookup(
        refs: Set<Ref>,
        platformOf: (Ref) -> ModPlatform,
        idOf: (Ref) -> String,
        request: suspend PlatformAdapter.(Set<String>) -> PlatformLookup<Value>
    ): BatchLookup<Ref, Value> {
        if (refs.isEmpty()) return BatchLookup(emptyMap(), emptySet())
        val grouped = refs.groupBy(platformOf)
        val results = supervisorScope {
            grouped.map { (platform, platformRefs) ->
                async {
                    val adapter = adapters[platform]
                        ?: return@async PlatformResult.Failure(
                            platform,
                            ModCatalogException.PlatformUnavailable(platform)
                        )
                    try {
                        PlatformResult.Success(
                            platform,
                            adapter.request(platformRefs.mapTo(linkedSetOf(), idOf))
                        )
                    } catch (cause: CancellationException) {
                        throw cause
                    } catch (cause: Exception) {
                        PlatformResult.Failure(
                            platform,
                            cause as? ModCatalogException ?: ModCatalogException.NetworkFailure(platform, cause)
                        )
                    }
                }
            }.awaitAll()
        }

        val failures = results.filterIsInstance<PlatformResult.Failure>()
            .associate { it.platform to it.cause }
        val successful = results.filterIsInstance<PlatformResult.Success<*>>()
        if (successful.isEmpty()) throw ModCatalogException.AllPlatformsFailed(failures)

        val found = linkedMapOf<Ref, Value>()
        val missing = linkedSetOf<Ref>()
        successful.forEach { result ->
            @Suppress("UNCHECKED_CAST")
            val lookup = result.value as PlatformLookup<Value>
            grouped.getValue(result.platform).forEach { ref ->
                val id = idOf(ref)
                lookup.found[id]?.let { found[ref] = it }
                if (id in lookup.missing) missing += ref
            }
        }
        return BatchLookup(found, missing, failures)
    }

    private sealed interface PlatformResult {
        val platform: ModPlatform

        data class Success<T>(
            override val platform: ModPlatform,
            val value: T
        ) : PlatformResult

        data class Failure(
            override val platform: ModPlatform,
            val cause: ModCatalogException
        ) : PlatformResult
    }
}
