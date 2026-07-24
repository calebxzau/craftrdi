package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.database.ModFileCacheEntry
import calebxzau.craftrdi.client.database.ModFileCacheStore
import calebxzau.craftrdi.client.database.ModUpdateCacheEntry
import calebxzau.craftrdi.client.database.ModUpdateCacheFilter
import calebxzau.craftrdi.client.database.ModUpdateCacheStore
import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.ExpectedDigest
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.modcatalog.BatchLookup
import calebxzau.craftrdi.client.modcatalog.DependencyRequirement
import calebxzau.craftrdi.client.modcatalog.LocalFileMatch
import calebxzau.craftrdi.client.modcatalog.LocalModMatchResult
import calebxzau.craftrdi.client.modcatalog.ModCatalog
import calebxzau.craftrdi.client.modcatalog.ModCatalogException
import calebxzau.craftrdi.client.modcatalog.ModDependency
import calebxzau.craftrdi.client.modcatalog.ModDependencyTarget
import calebxzau.craftrdi.client.modcatalog.ModFile
import calebxzau.craftrdi.client.modcatalog.ModFileFilter
import calebxzau.craftrdi.client.modcatalog.ModFileRef
import calebxzau.craftrdi.client.modcatalog.ModPlatform
import calebxzau.craftrdi.client.modcatalog.ModProject
import calebxzau.craftrdi.client.modcatalog.ModProjectRef
import calebxzau.craftrdi.client.modcatalog.ReleaseChannel
import calebxzau.craftrdi.client.modcatalog.ResolvedDownload
import calebxzau.craftrdi.client.modcatalog.SearchPage
import calebxzau.craftrdi.client.modcatalog.SearchRequest
import calebxzau.craftrdi.client.modcatalog.UnifiedModCatalog
import calebxzau.craftrdi.client.modcatalog.brief.ModBrief
import calebxzau.craftrdi.client.modcatalog.brief.ModBriefCatalog
import calebxzau.craftrdi.client.modcatalog.brief.ModBriefProject
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid
import kotlin.test.Test
import kotlin.test.assertEquals

class ModpackModManagerTest {
    @Test
    fun loadsLocalizedNameAndOriginalProjectNameFromCache() = runTest {
        val root = Files.createTempDirectory("mod-cache-localized-name")
        val modpack = modpack()
        val jar = root.resolve("${modpack.id}/mods/example.jar")
        Files.createDirectories(jar.parent)
        ZipOutputStream(Files.newOutputStream(jar)).use { output ->
            output.putNextEntry(ZipEntry("META-INF/mods.toml"))
            output.write(
                """
                [[mods]]
                modId="example"
                displayName="Example"
                """.trimIndent().encodeToByteArray()
            )
            output.closeEntry()
        }
        val cache = ModFileCacheEntry(
            modpackId = modpack.id,
            fileName = jar.fileName.toString(),
            fileSize = Files.size(jar),
            modifiedAt = Files.getLastModifiedTime(jar).toMillis(),
            sha1 = "abc",
            murmur2 = 1,
            displayName = "缓存中文名称",
            version = "1.0",
            summary = "缓存中文简介",
            iconUrl = null,
            platform = ModPlatform.MODRINTH.name,
            projectId = "example-project",
            projectSlug = "example",
            projectName = "English Name",
            fileId = "example-file",
            checkedAt = 1
        )
        val manager = ModpackModManager(
            fileService = ModpackModFileService(root),
            cacheStore = FixedCacheStore(cache),
            updateCacheStore = EmptyUpdateCacheStore,
            catalog = UnifiedModCatalog(
                PlanCatalog(emptyMap(), emptyMap()),
                SingleBriefCatalog(
                    ModBrief(
                        mcmodId = 1,
                        popularity = 1,
                        name = "Example",
                        nameCn = "最新中文名称",
                        intro = "本地MC百科简介",
                        logoUrl = null,
                        projects = listOf(ModBriefProject(null, "example"))
                    )
                )
            ),
            transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("unused") }))
        )

        try {
            val managed = manager.load(modpack).getOrThrow().single()

            assertEquals("最新中文名称", managed.displayName)
            assertEquals("English Name", managed.project?.preferred?.name)
            assertEquals("本地MC百科简介", managed.project?.summary)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun resolvesRequiredDependenciesAndInstalledConflicts() = runTest {
        val dependencyProject = project("dependency")
        val dependencyFile = file("dependency-file", dependencyProject.ref)
        val conflictProject = project("conflict")
        val conflictFile = file("conflict-file", conflictProject.ref)
        val toolProject = project("tool")
        val toolFile = file("tool-file", toolProject.ref)
        val target = file(
            id = "target",
            project = project("target").ref,
            dependencies = listOf(
                ModDependency(ModDependencyTarget.Project(dependencyProject.ref), DependencyRequirement.REQUIRED),
                ModDependency(ModDependencyTarget.Project(conflictProject.ref), DependencyRequirement.INCOMPATIBLE),
                ModDependency(ModDependencyTarget.Project(toolProject.ref), DependencyRequirement.TOOL)
            )
        )
        val catalog = PlanCatalog(
            projects = listOf(dependencyProject, conflictProject, toolProject).associateBy { it.ref },
            filesByProject = mapOf(
                dependencyProject.ref to listOf(dependencyFile),
                toolProject.ref to listOf(toolFile)
            )
        )
        val root = Files.createTempDirectory("mod-plan")
        val manager = ModpackModManager(
            fileService = ModpackModFileService(root),
            cacheStore = EmptyCacheStore,
            updateCacheStore = EmptyUpdateCacheStore,
            catalog = UnifiedModCatalog(catalog, null),
            transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("unused") }))
        )
        val installedConflict = ManagedModFile(
            local = LocalModFile(
                path = root.resolve("conflict.jar"),
                fileName = "conflict.jar",
                enabled = true,
                size = 1,
                modifiedAt = 1,
                metadata = ModJarMetadata(listOf(DeclaredMod("conflict", "Conflict", "1")), "mods.toml")
            ),
            installedFile = conflictFile
        )

        try {
            val plan = manager.createInstallPlan(modpack(), target, listOf(installedConflict)).getOrThrow()

            assertEquals(listOf(dependencyFile), plan.required)
            assertEquals(listOf(toolFile), plan.tools)
            assertEquals(listOf(installedConflict), plan.conflicts)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun rejectsImportWhenJarMetadataDeclaresAnotherLoader() = runTest {
        val root = Files.createTempDirectory("mod-import-compatibility")
        val jar = root.resolve("forge-only.jar")
        ZipOutputStream(Files.newOutputStream(jar)).use { output ->
            output.putNextEntry(ZipEntry("META-INF/mods.toml"))
            output.write(
                """
                modLoader="javafml"
                [[mods]]
                modId="forge_only"
                displayName="Forge Only"
                """.trimIndent().encodeToByteArray()
            )
            output.closeEntry()
        }
        val manager = ModpackModManager(
            fileService = ModpackModFileService(root),
            cacheStore = EmptyCacheStore,
            updateCacheStore = EmptyUpdateCacheStore,
            catalog = UnifiedModCatalog(PlanCatalog(emptyMap(), emptyMap()), null),
            transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("unused") }))
        )

        try {
            val plan = manager.createImportPlan(modpack(ModLoader.neoforge), listOf(jar))

            assertEquals(ModImportStatus.INCOMPATIBLE, plan.candidates.single().status)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun refreshesCachedFilesProjectsAndUpdatesInBatches() = runTest {
        val root = Files.createTempDirectory("mod-refresh-batch")
        val firstProject = project("first")
        val secondProject = project("second")
        val firstFile = file("first-old", firstProject.ref)
        val secondFile = file("second-old", secondProject.ref)
        val firstUpdate = file("first-new", firstProject.ref)
        val secondUpdate = file("second-new", secondProject.ref)
        val catalog = RecordingRefreshCatalog(
            projects = listOf(firstProject, secondProject).associateBy { it.ref },
            files = listOf(firstFile, secondFile).associateBy { it.ref },
            updates = mapOf(firstFile.ref to firstUpdate, secondFile.ref to secondUpdate)
        )
        val manager = ModpackModManager(
            fileService = ModpackModFileService(root),
            cacheStore = EmptyCacheStore,
            updateCacheStore = EmptyUpdateCacheStore,
            catalog = UnifiedModCatalog(catalog, null),
            transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("unused") }))
        )
        val current = listOf(firstFile, secondFile).map { installed ->
            ManagedModFile(
                local = LocalModFile(
                    path = root.resolve(installed.fileName),
                    fileName = installed.fileName,
                    enabled = true,
                    size = 1,
                    modifiedAt = 1,
                    metadata = ModJarMetadata(listOf(DeclaredMod(installed.ref.fileId, installed.displayName, "1")), "mods.toml")
                ),
                installedFile = installed,
                project = UnifiedModCatalog(catalog, null).unify(listOf(catalog.projects.getValue(installed.project))),
                cachedSha1 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                cachedMurmur2 = 1
            )
        }

        try {
            val result = manager.refreshOnlineStages(modpack(), current).last()

            assertEquals(1, catalog.fileRequests.size)
            assertEquals(setOf(firstFile.ref, secondFile.ref), catalog.fileRequests.single())
            assertEquals(1, catalog.projectRequests.size)
            assertEquals(setOf(firstProject.ref, secondProject.ref), catalog.projectRequests.single())
            assertEquals(1, catalog.updateRequests.size)
            assertEquals(setOf(firstFile.ref, secondFile.ref), catalog.updateRequests.single())
            assertEquals(listOf(firstUpdate, secondUpdate), result.files.map { it.latestFile })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun reusesUpdateResultsForTwentyFourHours() = runTest {
        val root = Files.createTempDirectory("mod-update-cache")
        val project = project("example")
        val installed = file("example-old", project.ref)
        val unchangedProject = project("unchanged")
        val unchanged = file("unchanged-current", unchangedProject.ref)
        val update = file("example-new", project.ref).copy(
            publishedAt = Instant.parse("2026-07-20T00:00:00Z")
        )
        val catalog = RecordingRefreshCatalog(
            projects = listOf(project, unchangedProject).associateBy { it.ref },
            files = listOf(installed, unchanged).associateBy { it.ref },
            updates = mapOf(installed.ref to update)
        )
        val updateCache = RecordingUpdateCacheStore()
        var clock = 1_000_000L
        val manager = ModpackModManager(
            fileService = ModpackModFileService(root),
            cacheStore = EmptyCacheStore,
            updateCacheStore = updateCache,
            catalog = UnifiedModCatalog(catalog, null),
            transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("unused") })),
            now = { clock }
        )
        val current = listOf(installed to project, unchanged to unchangedProject).map { (file, modProject) ->
            ManagedModFile(
                local = LocalModFile(
                    path = root.resolve(file.fileName),
                    fileName = file.fileName,
                    enabled = true,
                    size = 1,
                    modifiedAt = 1,
                    metadata = ModJarMetadata(
                        listOf(DeclaredMod(file.ref.fileId, file.displayName, "1")),
                        "mods.toml"
                    )
                ),
                installedFile = file,
                project = UnifiedModCatalog(catalog, null).unify(listOf(modProject)),
                cachedSha1 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                cachedMurmur2 = 1
            )
        }
        val pack = modpack()

        try {
            val first = manager.refreshOnlineStages(pack, current).last()
            clock += 24L * 60 * 60 * 1_000 - 1
            val cached = manager.refreshOnlineStages(pack, current).last()
            clock += 2
            val expired = manager.refreshOnlineStages(pack, current).last()

            assertEquals(listOf(update, null), first.files.map { it.latestFile })
            assertEquals(listOf(update, null), cached.files.map { it.latestFile })
            assertEquals(listOf(update, null), expired.files.map { it.latestFile })
            assertEquals(2, catalog.updateRequests.size)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun emitsProjectBriefBeforeRequestingUpdates() = runTest {
        val root = Files.createTempDirectory("mod-refresh-brief-first")
        val project = project("example")
        val installed = file("example-old", project.ref)
        val catalog = RecordingRefreshCatalog(
            projects = mapOf(project.ref to project),
            files = mapOf(installed.ref to installed),
            updates = mapOf(installed.ref to file("example-new", project.ref))
        )
        val manager = ModpackModManager(
            fileService = ModpackModFileService(root),
            cacheStore = EmptyCacheStore,
            updateCacheStore = EmptyUpdateCacheStore,
            catalog = UnifiedModCatalog(
                catalog,
                SingleBriefCatalog(
                    ModBrief(
                        mcmodId = 1,
                        popularity = 1,
                        name = "Example",
                        nameCn = "示例模组",
                        intro = "先显示的本地简介",
                        logoUrl = null,
                        projects = listOf(ModBriefProject(null, project.slug))
                    )
                )
            ),
            transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("unused") }))
        )
        val current = listOf(
            ManagedModFile(
                local = LocalModFile(
                    path = root.resolve(installed.fileName),
                    fileName = installed.fileName,
                    enabled = true,
                    size = 1,
                    modifiedAt = 1,
                    metadata = ModJarMetadata(listOf(DeclaredMod("example", "Example", "1")), "mods.toml")
                ),
                installedFile = installed,
                cachedSha1 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                cachedMurmur2 = 1
            )
        )

        try {
            val firstStage = manager.refreshOnlineStages(modpack(), current).first()

            assertEquals(ModRefreshStage.PROJECTS, firstStage.stage)
            assertEquals("示例模组", firstStage.files.single().displayName)
            assertEquals("先显示的本地简介", firstStage.files.single().project?.summary)
            assertEquals(emptyList(), catalog.updateRequests)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun refreshMatchesReadableJarWithoutLocalMetadata() = runTest {
        val root = Files.createTempDirectory("mod-refresh-metadata-less")
        val jar = root.resolve("library.jar")
        ZipOutputStream(Files.newOutputStream(jar)).use { }
        val project = project("library")
        val matchedFile = file("library-file", project.ref)
        val catalog = RecordingRefreshCatalog(
            projects = mapOf(project.ref to project),
            files = mapOf(matchedFile.ref to matchedFile),
            updates = emptyMap(),
            matches = mapOf(jar to listOf(matchedFile))
        )
        val manager = ModpackModManager(
            fileService = ModpackModFileService(root),
            cacheStore = EmptyCacheStore,
            updateCacheStore = EmptyUpdateCacheStore,
            catalog = UnifiedModCatalog(catalog, null),
            transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("unused") }))
        )
        val current = listOf(
            ManagedModFile(
                local = LocalModFile(
                    path = jar,
                    fileName = jar.fileName.toString(),
                    enabled = true,
                    size = Files.size(jar),
                    modifiedAt = Files.getLastModifiedTime(jar).toMillis(),
                    metadata = ModJarMetadata(emptyList(), null)
                ),
                cachedSha1 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                cachedMurmur2 = 1
            )
        )

        try {
            val refreshed = manager.refreshOnlineStages(modpack(), current).last().files.single()

            assertEquals(matchedFile, refreshed.installedFile)
            assertEquals(true, refreshed.valid)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun importAcceptsMetadataLessJarWhenCatalogMatchesIt() = runTest {
        val root = Files.createTempDirectory("mod-import-metadata-less")
        val jar = root.resolve("library.jar")
        ZipOutputStream(Files.newOutputStream(jar)).use { }
        val project = project("library")
        val matchedFile = file("library-file", project.ref)
        val catalog = RecordingRefreshCatalog(
            projects = mapOf(project.ref to project),
            files = mapOf(matchedFile.ref to matchedFile),
            updates = emptyMap(),
            matches = mapOf(jar to listOf(matchedFile))
        )
        val manager = ModpackModManager(
            fileService = ModpackModFileService(root),
            cacheStore = EmptyCacheStore,
            updateCacheStore = EmptyUpdateCacheStore,
            catalog = UnifiedModCatalog(catalog, null),
            transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("unused") }))
        )

        try {
            val candidate = manager.createImportPlan(modpack(), listOf(jar)).candidates.single()

            assertEquals(ModImportStatus.COMPATIBLE, candidate.status)
            assertEquals(matchedFile, candidate.matchedFile)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun refreshFallsBackToCurseForgeAndKeepsCachedModrinthProject() = runTest {
        val root = Files.createTempDirectory("mod-refresh-platform-fallback")
        val jar = root.resolve("example.jar")
        val modrinthProject = project("example-mr")
        val curseForgeProject = ModProject(
            ref = ModProjectRef(ModPlatform.CURSEFORGE, "123"),
            slug = "example-cf",
            name = "Example CF",
            summary = "",
            iconUrl = null,
            downloadCount = 0,
            updatedAt = Instant.EPOCH
        )
        val modrinthFile = file("example-mr-old", modrinthProject.ref)
        val curseForgeFile = file("123-old", curseForgeProject.ref).copy(
            ref = ModFileRef(ModPlatform.CURSEFORGE, "10"),
            project = curseForgeProject.ref
        )
        val curseForgeUpdate = curseForgeFile.copy(
            ref = ModFileRef(ModPlatform.CURSEFORGE, "11"),
            displayName = "CF Update",
            fileName = "cf-update.jar",
            publishedAt = Instant.parse("2026-02-01T00:00:00Z")
        )
        val modrinthFailure = ModCatalogException.NetworkFailure(
            ModPlatform.MODRINTH,
            IllegalStateException("unavailable")
        )
        val catalog = RecordingRefreshCatalog(
            projects = mapOf(curseForgeProject.ref to curseForgeProject),
            files = mapOf(modrinthFile.ref to modrinthFile, curseForgeFile.ref to curseForgeFile),
            updates = mapOf(curseForgeFile.ref to curseForgeUpdate),
            projectFailures = mapOf(ModPlatform.MODRINTH to modrinthFailure),
            updateFailures = mapOf(ModPlatform.MODRINTH to modrinthFailure)
        )
        val manager = ModpackModManager(
            fileService = ModpackModFileService(root),
            cacheStore = EmptyCacheStore,
            updateCacheStore = EmptyUpdateCacheStore,
            catalog = UnifiedModCatalog(catalog, null),
            transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("unused") }))
        )
        val current = listOf(
            ManagedModFile(
                local = LocalModFile(
                    path = jar,
                    fileName = jar.fileName.toString(),
                    enabled = true,
                    size = 1,
                    modifiedAt = 1,
                    metadata = ModJarMetadata(listOf(DeclaredMod("example", "Example", "1")), "mods.toml")
                ),
                installedFile = modrinthFile,
                platformFiles = listOf(modrinthFile, curseForgeFile),
                project = UnifiedModCatalog(catalog, null).unify(listOf(modrinthProject)),
                cachedSha1 = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                cachedMurmur2 = 1
            )
        )

        try {
            val result = manager.refreshOnlineStages(modpack(), current).last()
            val refreshed = result.files.single()

            assertEquals(modrinthFile, refreshed.installedFile)
            assertEquals(curseForgeUpdate, refreshed.latestFile)
            assertEquals(ModPlatform.MODRINTH, refreshed.project?.preferred?.ref?.platform)
            assertEquals(setOf(modrinthFile.ref, curseForgeFile.ref), catalog.updateRequests.single())
            assertEquals(true, result.partial)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun simplifiesCurseForgeVersionsByRemovingSharedSegments() {
        assertEquals(
            SimplifiedModVersions(
                current = "3.25.70.1980",
                latest = "3.25.75.1998"
            ),
            simplifyCurseForgeVersions(
                currentName = "sophisticatedbackpacks-1.21.11-3.25.70.1980.jar",
                latestName = "sophisticatedbackpacks-1.21.11-3.25.75.1998.jar"
            )
        )
    }

    @Test
    fun preservesCompleteModFileInUpdateCache() {
        val project = ModProjectRef(ModPlatform.CURSEFORGE, "123")
        val source = file(
            id = "456",
            project = project,
            dependencies = listOf(
                ModDependency(
                    ModDependencyTarget.Project(ModProjectRef(ModPlatform.CURSEFORGE, "789")),
                    DependencyRequirement.REQUIRED
                ),
                ModDependency(
                    ModDependencyTarget.File(ModFileRef(ModPlatform.CURSEFORGE, "999")),
                    DependencyRequirement.INCOMPATIBLE
                )
            )
        ).copy(versionNumber = "2.0.0")

        assertEquals(source, decodeCachedModFile(encodeCachedModFile(source)))
    }

    private fun modpack(loader: ModLoader = ModLoader.forge) = Modpack(
        id = Uuid.generateV7().toJavaUuid(),
        name = "Test",
        comment = null,
        iconUrl = null,
        downloadUrl = null,
        mcVer = McVersion.MC20,
        loader = loader
    )

    private fun project(id: String) = ModProject(
        ref = ModProjectRef(ModPlatform.MODRINTH, id),
        slug = id,
        name = id,
        summary = "",
        iconUrl = null,
        downloadCount = 0,
        updatedAt = Instant.EPOCH
    )

    private fun file(
        id: String,
        project: ModProjectRef,
        dependencies: List<ModDependency> = emptyList()
    ) = ModFile(
        ref = ModFileRef(project.platform, id),
        project = project,
        displayName = id,
        fileName = "$id.jar",
        releaseChannel = ReleaseChannel.RELEASE,
        publishedAt = Instant.EPOCH,
        fileSize = 1,
        minecraftVersions = setOf("1.20.1"),
        loaders = setOf(ModLoader.forge),
        expectedDigest = ExpectedDigest(DigestAlgorithm.SHA1, "abc"),
        dependencies = dependencies
    )
}

private object EmptyCacheStore : ModFileCacheStore {
    override suspend fun list(modpackId: UUID) = Result.success(emptyList<ModFileCacheEntry>())
    override suspend fun replace(modpackId: UUID, entries: List<ModFileCacheEntry>) = Result.success(Unit)
    override suspend fun layout(modpackId: UUID) = Result.success<String?>(null)
    override suspend fun saveLayout(modpackId: UUID, layout: String) = Result.success(Unit)
}

private object EmptyUpdateCacheStore : ModUpdateCacheStore {
    override suspend fun list(filter: ModUpdateCacheFilter) = Result.success(emptyList<ModUpdateCacheEntry>())
    override suspend fun upsert(entries: List<ModUpdateCacheEntry>) = Result.success(Unit)
}

private class RecordingUpdateCacheStore : ModUpdateCacheStore {
    private val entries = linkedMapOf<Pair<ModUpdateCacheFilter, Pair<String, String>>, ModUpdateCacheEntry>()

    override suspend fun list(filter: ModUpdateCacheFilter) = Result.success(
        entries.values.filter { it.filter == filter }
    )

    override suspend fun upsert(entries: List<ModUpdateCacheEntry>): Result<Unit> {
        entries.forEach { entry ->
            this.entries[entry.filter to (entry.platform to entry.installedFileId)] = entry
        }
        return Result.success(Unit)
    }
}

private class FixedCacheStore(
    private vararg val entries: ModFileCacheEntry
) : ModFileCacheStore {
    override suspend fun list(modpackId: UUID) = Result.success(entries.filter { it.modpackId == modpackId })
    override suspend fun replace(modpackId: UUID, entries: List<ModFileCacheEntry>) = Result.success(Unit)
    override suspend fun layout(modpackId: UUID) = Result.success<String?>(null)
    override suspend fun saveLayout(modpackId: UUID, layout: String) = Result.success(Unit)
}

private class SingleBriefCatalog(
    private val brief: ModBrief
) : ModBriefCatalog {
    override suspend fun findByMcmodId(mcmodId: Int) = brief.takeIf { it.mcmodId == mcmodId }

    override suspend fun findByProject(platform: ModPlatform, slug: String) = brief.takeIf {
        it.projects.any { project ->
            when (platform) {
                ModPlatform.CURSEFORGE -> project.curseForgeSlug.equals(slug, ignoreCase = true)
                ModPlatform.MODRINTH -> project.modrinthSlug.equals(slug, ignoreCase = true)
            }
        }
    }

    override suspend fun search(query: String, limit: Int) = emptyList<ModBrief>()
    override suspend fun popular(limit: Int) = emptyList<ModBrief>()
}

private class PlanCatalog(
    private val projects: Map<ModProjectRef, ModProject>,
    private val filesByProject: Map<ModProjectRef, List<ModFile>>
) : ModCatalog {
    override suspend fun getProjects(refs: Set<ModProjectRef>) = BatchLookup(
        found = refs.mapNotNull { ref -> projects[ref]?.let { ref to it } }.toMap(),
        missing = refs - projects.keys
    )

    override suspend fun listFiles(project: ModProjectRef, filter: ModFileFilter) = filesByProject[project].orEmpty()
    override suspend fun matchLocalFiles(files: List<Path>) = LocalModMatchResult(
        emptySet(), emptyMap(), emptyList(), files.toSet(), emptyMap()
    )
    override suspend fun getFiles(refs: Set<ModFileRef>) = BatchLookup<ModFileRef, ModFile>(emptyMap(), refs)
    override suspend fun resolveDownload(file: ModFile): ResolvedDownload = error("unused")
    override suspend fun searchMods(request: SearchRequest) = SearchPage<ModProject>(emptyList(), 0, 20, 0)
}

private class RecordingRefreshCatalog(
    val projects: Map<ModProjectRef, ModProject>,
    private val files: Map<ModFileRef, ModFile>,
    private val updates: Map<ModFileRef, ModFile>,
    private val matches: Map<Path, List<ModFile>> = emptyMap(),
    private val projectFailures: Map<ModPlatform, ModCatalogException> = emptyMap(),
    private val updateFailures: Map<ModPlatform, ModCatalogException> = emptyMap()
) : ModCatalog {
    val fileRequests = mutableListOf<Set<ModFileRef>>()
    val projectRequests = mutableListOf<Set<ModProjectRef>>()
    val updateRequests = mutableListOf<Set<ModFileRef>>()

    override suspend fun getProjects(refs: Set<ModProjectRef>): BatchLookup<ModProjectRef, ModProject> {
        projectRequests += refs
        val availableRefs = refs.filterNotTo(linkedSetOf()) { it.platform in projectFailures }
        return BatchLookup(
            availableRefs.mapNotNull { ref -> projects[ref]?.let { ref to it } }.toMap(),
            availableRefs - projects.keys,
            projectFailures
        )
    }

    override suspend fun getFiles(refs: Set<ModFileRef>): BatchLookup<ModFileRef, ModFile> {
        fileRequests += refs
        return BatchLookup(refs.mapNotNull { ref -> files[ref]?.let { ref to it } }.toMap(), refs - files.keys)
    }

    override suspend fun getUpdates(
        files: Set<ModFile>,
        filter: ModFileFilter
    ): BatchLookup<ModFileRef, ModFile> {
        updateRequests += files.mapTo(linkedSetOf(), ModFile::ref)
        return BatchLookup(
            found = files.mapNotNull { file -> updates[file.ref]?.let { file.ref to it } }.toMap(),
            missing = files.mapTo(linkedSetOf(), ModFile::ref) - updates.keys,
            platformFailures = updateFailures
        )
    }

    override suspend fun matchLocalFiles(files: List<Path>) = LocalModMatchResult(
        successfulPlatforms = matches.values.flatten().mapTo(linkedSetOf()) { it.ref.platform },
        platformFailures = emptyMap(),
        matched = files.mapNotNull { path -> matches[path]?.let { LocalFileMatch(path, it) } },
        unmatched = files.filterTo(linkedSetOf()) { it !in matches },
        unreadable = emptyMap()
    )
    override suspend fun listFiles(project: ModProjectRef, filter: ModFileFilter) = error("Per-project lookup was not expected")
    override suspend fun resolveDownload(file: ModFile): ResolvedDownload = error("unused")
    override suspend fun searchMods(request: SearchRequest) = SearchPage<ModProject>(emptyList(), 0, 20, 0)
}
