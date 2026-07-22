package calebxzau.craftrdi.client.modcatalog

import calebxzau.craftrdi.client.modcatalog.brief.ModBrief
import calebxzau.craftrdi.client.modcatalog.brief.ModBriefCatalog
import calebxzau.craftrdi.client.modcatalog.brief.ModBriefProject
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.test.runTest
import java.nio.file.Path
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class UnifiedModCatalogTest {
    @Test
    fun mergesMappedProjectsAndPrefersModrinth() = runTest {
        val curseForge = project(ModPlatform.CURSEFORGE, "10", "example-cf", "Example")
        val modrinth = project(ModPlatform.MODRINTH, "mr-10", "example-mr", "Example")
        val catalog = FakeModCatalog(
            searches = mapOf(
                ModPlatform.CURSEFORGE to listOf(curseForge),
                ModPlatform.MODRINTH to listOf(modrinth)
            )
        )
        val briefCatalog = FakeBriefCatalog(
            ModBrief(
                mcmodId = 1,
                popularity = 100,
                name = "Example",
                nameCn = "示例",
                intro = "示例简介",
                logoUrl = null,
                projects = listOf(ModBriefProject("example-cf", "example-mr"))
            )
        )

        val result = UnifiedModCatalog(catalog, briefCatalog).search(
            UnifiedSearchRequest("example", ModTarget("1.20.1", ModLoader.forge))
        )

        assertEquals(1, result.items.size)
        assertEquals(ModPlatform.MODRINTH, result.items.single().preferred.ref.platform)
        assertEquals("示例", result.items.single().name)
        assertEquals("示例简介", result.items.single().summary)
        assertEquals("brief:1", result.items.single().identityKey)
        assertEquals(setOf(curseForge.ref, modrinth.ref), result.items.single().projects.map { it.ref }.toSet())
    }

    @Test
    fun keepsUnmappedSameNameProjectsSeparate() = runTest {
        val catalog = FakeModCatalog(
            searches = mapOf(
                ModPlatform.CURSEFORGE to listOf(project(ModPlatform.CURSEFORGE, "10", "one", "Shared Name")),
                ModPlatform.MODRINTH to listOf(project(ModPlatform.MODRINTH, "20", "two", "Shared Name"))
            )
        )

        val result = UnifiedModCatalog(catalog, null).search(
            UnifiedSearchRequest("shared", ModTarget("1.20.1", ModLoader.forge))
        )

        assertEquals(2, result.items.size)
    }

    @Test
    fun usesProjectChineseNameOverrideBeforeGeneralChineseName() = runTest {
        val modrinth = project(ModPlatform.MODRINTH, "mr-10", "example-mr", "Example")
        val briefCatalog = FakeBriefCatalog(
            ModBrief(
                mcmodId = 1,
                popularity = 100,
                name = "Example",
                nameCn = "通用中文名",
                intro = "中文简介",
                logoUrl = null,
                projects = listOf(
                    ModBriefProject(
                        curseForgeSlug = null,
                        modrinthSlug = "example-mr",
                        nameCnOverride = "项目中文名"
                    )
                )
            )
        )

        val project = UnifiedModCatalog(FakeModCatalog(emptyMap()), briefCatalog).unify(listOf(modrinth))

        assertEquals("项目中文名", project.name)
        assertEquals("中文简介", project.summary)
    }

    @Test
    fun ordersModrinthCurseForgeAndMcmodIconsForFallback() = runTest {
        val modrinth = project(
            ModPlatform.MODRINTH,
            "mr-10",
            "example-mr",
            "Example",
            "https://cdn.modrinth.com/icon.png"
        )
        val curseForge = project(
            ModPlatform.CURSEFORGE,
            "10",
            "example-cf",
            "Example",
            "https://media.forgecdn.net/icon.png"
        )
        val briefCatalog = FakeBriefCatalog(
            ModBrief(
                mcmodId = 1,
                popularity = 100,
                name = "Example",
                nameCn = "示例",
                intro = "示例简介",
                logoUrl = "https://mod.mcmod.cn/icon.png",
                projects = listOf(ModBriefProject("example-cf", "example-mr"))
            )
        )

        val project = UnifiedModCatalog(FakeModCatalog(emptyMap()), briefCatalog)
            .unify(listOf(curseForge, modrinth))

        assertEquals(
            listOf(
                "https://cdn.modrinth.com/icon.png",
                "https://media.forgecdn.net/icon.png",
                "https://mod.mcmod.cn/icon.png"
            ),
            project.iconUrls
        )
    }

    @Test
    fun keepsSuccessfulResultsWhenOnePlatformFails() = runTest {
        val modrinth = project(ModPlatform.MODRINTH, "20", "working", "Working")
        val catalog = FakeModCatalog(
            searches = mapOf(ModPlatform.MODRINTH to listOf(modrinth)),
            failures = setOf(ModPlatform.CURSEFORGE)
        )

        val result = UnifiedModCatalog(catalog, null).search(
            UnifiedSearchRequest("working", ModTarget("1.20.1", ModLoader.forge))
        )

        assertEquals(listOf(modrinth), result.items.map(UnifiedModProject::preferred))
        assertTrue(result.partial)
    }

    @Test
    fun keepsPlatformResultsWhenLocalBriefLookupFails() = runTest {
        val modrinth = project(ModPlatform.MODRINTH, "20", "working", "Working")
        val catalog = FakeModCatalog(searches = mapOf(ModPlatform.MODRINTH to listOf(modrinth)))
        val brokenBriefCatalog = object : ModBriefCatalog {
            override suspend fun findByMcmodId(mcmodId: Int): ModBrief? = error("broken database")
            override suspend fun findByProject(platform: ModPlatform, slug: String): ModBrief? = error("broken database")
            override suspend fun search(query: String, limit: Int): List<ModBrief> = error("broken database")
            override suspend fun popular(limit: Int): List<ModBrief> = error("broken database")
        }

        val result = UnifiedModCatalog(catalog, brokenBriefCatalog).search(
            UnifiedSearchRequest("working", ModTarget("1.20.1", ModLoader.forge))
        )

        assertEquals(listOf(modrinth), result.items.map(UnifiedModProject::preferred))
        assertEquals("Working", result.items.single().name)
    }

    private fun project(
        platform: ModPlatform,
        id: String,
        slug: String,
        name: String,
        iconUrl: String? = null
    ) = ModProject(
        ref = ModProjectRef(platform, id),
        slug = slug,
        name = name,
        summary = "$name summary",
        iconUrl = iconUrl,
        downloadCount = 10,
        updatedAt = Instant.parse("2026-01-01T00:00:00Z")
    )
}

private class FakeBriefCatalog(
    private vararg val briefs: ModBrief
) : ModBriefCatalog {
    override suspend fun findByMcmodId(mcmodId: Int): ModBrief? = briefs.firstOrNull { it.mcmodId == mcmodId }

    override suspend fun findByProject(platform: ModPlatform, slug: String): ModBrief? = briefs.firstOrNull { brief ->
        brief.projects.any { project ->
            when (platform) {
                ModPlatform.CURSEFORGE -> project.curseForgeSlug.equals(slug, ignoreCase = true)
                ModPlatform.MODRINTH -> project.modrinthSlug.equals(slug, ignoreCase = true)
            }
        }
    }

    override suspend fun search(query: String, limit: Int): List<ModBrief> = emptyList()
    override suspend fun popular(limit: Int): List<ModBrief> = emptyList()
}

private class FakeModCatalog(
    private val searches: Map<ModPlatform, List<ModProject>>,
    private val failures: Set<ModPlatform> = emptySet()
) : ModCatalog {
    override suspend fun searchMods(request: SearchRequest): SearchPage<ModProject> {
        if (request.platform in failures) {
            throw ModCatalogException.NetworkFailure(request.platform, IllegalStateException("unavailable"))
        }
        val items = searches[request.platform].orEmpty()
        return SearchPage(items, request.page, request.pageSize, items.size.toLong())
    }

    override suspend fun matchLocalFiles(files: List<Path>) = LocalModMatchResult(
        successfulPlatforms = emptySet(),
        platformFailures = emptyMap(),
        matched = emptyList(),
        unmatched = files.toSet(),
        unreadable = emptyMap()
    )

    override suspend fun getProjects(refs: Set<ModProjectRef>) = BatchLookup<ModProjectRef, ModProject>(emptyMap(), refs)
    override suspend fun getFiles(refs: Set<ModFileRef>) = BatchLookup<ModFileRef, ModFile>(emptyMap(), refs)
    override suspend fun resolveDownload(file: ModFile): ResolvedDownload = error("unused")
    override suspend fun listFiles(project: ModProjectRef, filter: ModFileFilter): List<ModFile> = emptyList()
}
