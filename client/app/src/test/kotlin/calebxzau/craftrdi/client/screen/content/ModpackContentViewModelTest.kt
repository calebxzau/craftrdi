package calebxzau.craftrdi.client.screen.content

import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.modcatalog.ContentProjectDetails
import calebxzau.craftrdi.client.modcatalog.ContentProjectSummary
import calebxzau.craftrdi.client.modcatalog.ContentSearchRequest
import calebxzau.craftrdi.client.modcatalog.ContentSearchSort
import calebxzau.craftrdi.client.modcatalog.ModrinthContentCatalog
import calebxzau.craftrdi.client.modcatalog.SearchPage
import calebxzau.craftrdi.client.modcatalog.ContentVersion
import calebxzau.craftrdi.client.modpack.ModpackContentManager
import calebxzau.craftrdi.client.modpack.ModpackContentType
import calebxzau.craftrdi.client.task.TaskManager
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import java.nio.file.Files
import java.time.Instant
import java.util.UUID
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ModpackContentViewModelTest {
    @Test
    fun opensDownloadTabWhenNoLocalContentExists() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val fixture = Fixture(dispatcher)
        try {
            val viewModel = fixture.viewModel(ModpackContentType.RESOURCE_PACK)
            advanceUntilIdle()

            assertEquals(ContentTab.DOWNLOAD, viewModel.state.value.selectedTab)
            assertEquals(1, fixture.catalog.searchCount)
            assertEquals(ContentSearchSort.RELEVANCE, fixture.catalog.lastRequest?.sort)
        } finally {
            fixture.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun opensManageTabWhenLocalContentExists() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val fixture = Fixture(dispatcher)
        fixture.contentDirectory(ModpackContentType.SHADER_PACK)
            .resolve("Complementary.zip").writeText("shader")
        try {
            val viewModel = fixture.viewModel(ModpackContentType.SHADER_PACK)
            advanceUntilIdle()

            assertEquals(ContentTab.MANAGE, viewModel.state.value.selectedTab)
            assertEquals(0, fixture.catalog.searchCount)
        } finally {
            fixture.close()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun latestSearchReplacesAnOlderRunningSearch() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        var requestCount = 0
        val catalog = FakeCatalog { request ->
            requestCount++
            if (requestCount == 1) awaitCancellation()
            SearchPage(
                items = listOf(
                    ContentProjectSummary(
                        id = "new-project",
                        slug = "new-project",
                        name = request.query,
                        summary = "",
                        iconUrl = null,
                        bannerUrl = null,
                        downloads = 0,
                        follows = 0,
                        updatedAt = Instant.EPOCH
                    )
                ),
                page = 0,
                pageSize = 20,
                totalCount = 1
            )
        }
        val fixture = Fixture(dispatcher, catalog)
        try {
            val viewModel = fixture.viewModel(ModpackContentType.RESOURCE_PACK)
            viewModel.onQueryChanged("new query")
            viewModel.search()
            advanceUntilIdle()

            assertEquals("new query", viewModel.state.value.projects.single().name)
            assertEquals(2, requestCount)
        } finally {
            fixture.close()
            Dispatchers.resetMain()
        }
    }

    private class Fixture(
        private val dispatcher: TestDispatcher,
        val catalog: FakeCatalog = FakeCatalog()
    ) {
        val modpack = Modpack(
            id = UUID.fromString("0190f3a0-7b2c-7000-8000-000000000021"),
            name = "RDI5",
            mcVer = McVersion.MC20,
            loader = ModLoader.forge
        )
        private val root = Files.createTempDirectory("content-view-model")
        private val httpClient = HttpClient()
        private val manager = ModpackContentManager(
            versionsDirectory = root,
            transfer = VerifiedFileTransfer(httpClient),
            taskQueue = TaskManager()
        )

        fun viewModel(type: ModpackContentType) = ModpackContentViewModel(
            modpackId = modpack.id,
            contentType = type,
            modpackStore = FakeStore(modpack),
            catalog = catalog,
            contentManager = manager,
            ioDispatcher = dispatcher
        )

        fun contentDirectory(type: ModpackContentType) =
            manager.contentDirectory(modpack.id, type).createDirectories()

        fun close() {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    private class FakeCatalog(
        private val searcher: suspend (ContentSearchRequest) -> SearchPage<ContentProjectSummary> = {
            SearchPage(emptyList(), 0, 20, 0)
        }
    ) : ModrinthContentCatalog {
        var searchCount = 0
        var lastRequest: ContentSearchRequest? = null

        override suspend fun search(request: ContentSearchRequest): SearchPage<ContentProjectSummary> {
            searchCount++
            lastRequest = request
            return searcher(request)
        }

        override suspend fun getProject(projectId: String) = ContentProjectDetails(
            projectId, "Project", "", "", null, 0, 0, emptyList()
        )

        override suspend fun listVersions(projectId: String, minecraftVersion: String): List<ContentVersion> =
            emptyList()
    }

    private class FakeStore(private val modpack: Modpack) : ModpackStore {
        override fun observeAll() = flowOf(listOf(modpack))
        override suspend fun list() = Result.success(listOf(modpack))
        override suspend fun find(id: UUID) = Result.success(modpack.takeIf { it.id == id })
        override suspend fun findByName(name: String) = Result.success(null)
        override suspend fun save(modpack: Modpack) = Result.success(Unit)
        override suspend fun delete(id: UUID) = Result.success(Unit)
    }
}
