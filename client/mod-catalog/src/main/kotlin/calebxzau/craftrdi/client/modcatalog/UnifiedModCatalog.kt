package calebxzau.craftrdi.client.modcatalog

import calebxzau.craftrdi.client.modcatalog.brief.ModBriefCatalog
import calebxzau.craftrdi.client.modcatalog.brief.ModBrief
import calebxzau.craftrdi.client.modcatalog.brief.ModBriefProject
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope

private val logger = KotlinLogging.logger {}

data class UnifiedSearchRequest(
    val query: String,
    val target: ModTarget,
    val sort: ModSearchSort = ModSearchSort.RELEVANCE,
    val page: Int = 0,
    val pageSize: Int = 20
)

data class UnifiedModProject(
    val preferred: ModProject,
    val projects: List<ModProject>,
    val nameOverride: String? = null,
    val summaryOverride: String? = null,
    val iconUrlOverride: String? = null,
    val identityKey: String = "${preferred.ref.platform}:${preferred.ref.projectId}"
) {
    val name: String
        get() = nameOverride ?: preferred.name

    val summary: String
        get() = summaryOverride ?: preferred.summary

    val platformIconUrls: List<String>
        get() = (listOfNotNull(preferred.iconUrl) + projects.mapNotNull(ModProject::iconUrl)).distinct()

    val iconUrls: List<String>
        get() = (platformIconUrls + listOfNotNull(iconUrlOverride)).distinct()

    val iconUrl: String?
        get() = iconUrls.firstOrNull()

    val downloadCount: Long
        get() = projects.maxOfOrNull(ModProject::downloadCount) ?: preferred.downloadCount

    val updatedAt: java.time.Instant
        get() = projects.maxOfOrNull(ModProject::updatedAt) ?: preferred.updatedAt

    val projectUrl: String
        get() = when (preferred.ref.platform) {
            ModPlatform.MODRINTH -> "https://modrinth.com/mod/${preferred.slug}"
            ModPlatform.CURSEFORGE -> "https://www.curseforge.com/minecraft/mc-mods/${preferred.slug}"
        }
}

data class UnifiedSearchPage(
    val items: List<UnifiedModProject>,
    val hasNextPage: Boolean,
    val partial: Boolean
)

class UnifiedModCatalog(
    private val catalog: ModCatalog,
    private val briefCatalog: ModBriefCatalog?
) : AutoCloseable {
    suspend fun search(request: UnifiedSearchRequest): UnifiedSearchPage = coroutineScope {
        val results = ModPlatform.entries.map { platform ->
            async {
                runCatching {
                    catalog.searchMods(
                        SearchRequest(
                            query = request.query,
                            platform = platform,
                            target = request.target,
                            sort = request.sort,
                            page = request.page,
                            pageSize = request.pageSize
                        )
                    )
                }.fold(
                    onSuccess = { PlatformSearch.Success(platform, it) },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        val failure = error as? ModCatalogException
                            ?: ModCatalogException.NetworkFailure(platform, error)
                        PlatformSearch.Failure(platform, failure)
                    }
                )
            }
        }.awaitAll()

        val successful = results.filterIsInstance<PlatformSearch.Success>()
        val failures = results.filterIsInstance<PlatformSearch.Failure>()
        if (successful.isEmpty()) {
            throw ModCatalogException.AllPlatformsFailed(failures.associate { it.platform to it.error })
        }

        val pages = successful.associate { it.platform to it.page }
        val interleaved = interleave(
            pages[ModPlatform.MODRINTH]?.items.orEmpty(),
            pages[ModPlatform.CURSEFORGE]?.items.orEmpty()
        )
        val grouped = linkedMapOf<String, ProjectGroup>()
        interleaved.forEach { project ->
            val brief = findBrief(project)
            val key = brief?.let { "brief:${it.mcmodId}" }
                ?: "${project.ref.platform}:${project.ref.projectId}"
            grouped.getOrPut(key) { ProjectGroup(brief) }.projects.add(project)
        }
        val items = grouped.values.map { group ->
            val distinct = group.projects.distinctBy(ModProject::ref)
            createUnified(
                projects = distinct,
                brief = group.brief
            )
        }.let { merged ->
            when (request.sort) {
                ModSearchSort.RELEVANCE -> merged
                ModSearchSort.DOWNLOADS -> merged.sortedByDescending(UnifiedModProject::downloadCount)
                ModSearchSort.UPDATED -> merged.sortedByDescending(UnifiedModProject::updatedAt)
            }
        }

        UnifiedSearchPage(
            items = items,
            hasNextPage = successful.any { it.page.hasNextPage },
            partial = failures.isNotEmpty()
        )
    }

    suspend fun unify(projects: List<ModProject>): UnifiedModProject {
        require(projects.isNotEmpty()) { "没有可合并的Mod项目" }
        val brief = projects.firstNotNullOfOrNull { project ->
            findBrief(project)
        }
        return createUnified(projects.distinctBy(ModProject::ref), brief)
    }

    private fun createUnified(projects: List<ModProject>, brief: ModBrief?): UnifiedModProject {
        val preferred = projects.firstOrNull { it.ref.platform == ModPlatform.MODRINTH } ?: projects.first()
        val briefProject = brief?.projects?.firstOrNull { it.matches(preferred) }
            ?: brief?.projects?.firstOrNull { mapped -> projects.any(mapped::matches) }
        return UnifiedModProject(
            preferred = preferred,
            projects = projects.sortedByDescending { it.ref.platform == ModPlatform.MODRINTH },
            nameOverride = briefProject?.nameCnOverride?.takeIf(String::isNotBlank)
                ?: brief?.nameCn?.takeIf(String::isNotBlank),
            summaryOverride = brief?.intro?.takeIf(String::isNotBlank),
            iconUrlOverride = brief?.logoUrl?.takeIf(String::isNotBlank),
            identityKey = brief?.let { "brief:${it.mcmodId}" }
                ?: "${projects.first().ref.platform}:${projects.first().ref.projectId}"
        )
    }

    suspend fun listFiles(
        project: UnifiedModProject,
        filter: ModFileFilter
    ): List<ModFile> {
        val failures = linkedMapOf<ModPlatform, ModCatalogException>()
        project.projects
            .sortedByDescending { it.ref.platform == ModPlatform.MODRINTH }
            .forEach { candidate ->
                val files = runCatching { catalog.listFiles(candidate.ref, filter) }
                    .onFailure { error ->
                        if (error is CancellationException) throw error
                        failures[candidate.ref.platform] = error as? ModCatalogException
                            ?: ModCatalogException.NetworkFailure(candidate.ref.platform, error)
                    }
                    .getOrNull()
                    ?: return@forEach
                if (files.isNotEmpty()) return files
            }
        if (failures.size == project.projects.map { it.ref.platform }.distinct().size && failures.isNotEmpty()) {
            throw ModCatalogException.AllPlatformsFailed(failures)
        }
        return emptyList()
    }

    suspend fun getProject(ref: ModProjectRef): ModProject? =
        catalog.getProjects(setOf(ref)).found[ref]

    suspend fun getProjects(refs: Set<ModProjectRef>): BatchLookup<ModProjectRef, ModProject> =
        catalog.getProjects(refs)

    suspend fun resolveProject(ref: ModProjectRef, target: ModTarget): UnifiedModProject? {
        val primary = getProject(ref) ?: return null
        val brief = findBrief(primary)
            ?: return createUnified(listOf(primary), null)
        val projects = mutableListOf(primary)
        brief.projects.forEach { mapped ->
            val candidates = listOfNotNull(
                mapped.modrinthSlug?.let { ModPlatform.MODRINTH to it },
                mapped.curseForgeSlug?.let { ModPlatform.CURSEFORGE to it }
            )
            candidates.forEach candidateLoop@{ (platform, slug) ->
                if (projects.any { it.ref.platform == platform && it.slug.equals(slug, ignoreCase = true) }) {
                    return@candidateLoop
                }
                runCatching {
                    catalog.searchMods(
                        SearchRequest(
                            query = slug,
                            platform = platform,
                            target = target,
                            pageSize = 10
                        )
                    ).items.firstOrNull { it.slug.equals(slug, ignoreCase = true) }
                }.onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                    ?.let(projects::add)
            }
        }
        return createUnified(projects.distinctBy(ModProject::ref), brief)
    }

    suspend fun getFile(ref: ModFileRef): ModFile? =
        catalog.getFiles(setOf(ref)).found[ref]

    suspend fun getFiles(refs: Set<ModFileRef>): BatchLookup<ModFileRef, ModFile> =
        catalog.getFiles(refs)

    suspend fun getUpdates(
        files: Set<ModFile>,
        filter: ModFileFilter
    ): BatchLookup<ModFileRef, ModFile> = catalog.getUpdates(files, filter)

    suspend fun identityKey(project: ModProject): String =
        findBrief(project)
            ?.let { "brief:${it.mcmodId}" }
            ?: "${project.ref.platform}:${project.ref.projectId}"

    suspend fun resolveDownload(file: ModFile): ResolvedDownload = catalog.resolveDownload(file)

    suspend fun matchLocalFiles(files: List<java.nio.file.Path>): LocalModMatchResult =
        catalog.matchLocalFiles(files)

    override fun close() {
        runCatching { briefCatalog?.close() }
            .onFailure { error -> logger.warn(error) { "关闭MC百科Mod目录失败" } }
    }

    private suspend fun findBrief(project: ModProject): ModBrief? {
        val localCatalog = briefCatalog ?: return null
        return try {
            localCatalog.findByProject(project.ref.platform, project.slug)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            logger.warn(error) { "查询MC百科Mod目录失败：${project.ref.platform}/${project.slug}" }
            null
        }
    }

    private fun interleave(first: List<ModProject>, second: List<ModProject>): List<ModProject> = buildList {
        repeat(maxOf(first.size, second.size)) { index ->
            first.getOrNull(index)?.let(::add)
            second.getOrNull(index)?.let(::add)
        }
    }

    private sealed interface PlatformSearch {
        val platform: ModPlatform

        data class Success(
            override val platform: ModPlatform,
            val page: SearchPage<ModProject>
        ) : PlatformSearch

        data class Failure(
            override val platform: ModPlatform,
            val error: ModCatalogException
        ) : PlatformSearch
    }

    private data class ProjectGroup(
        val brief: ModBrief?,
        val projects: MutableList<ModProject> = mutableListOf()
    )
}

private fun ModBriefProject.matches(project: ModProject): Boolean = when (project.ref.platform) {
    ModPlatform.CURSEFORGE -> curseForgeSlug.equals(project.slug, ignoreCase = true)
    ModPlatform.MODRINTH -> modrinthSlug.equals(project.slug, ignoreCase = true)
}
