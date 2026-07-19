package calebxzau.craftrdi.client.modcatalog

import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.ExpectedDigest
import calebxzau.craftrdi.shared.model.ModLoader
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.time.Instant
import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ModCatalogTest {
    @Test
    fun searchesModrinthWithForgeFacetsForCleanroom() = runTest {
        val client = mockClient { request ->
            assertEquals("/v2/search", request.url.encodedPath)
            assertEquals("craftrdi", request.headers[HttpHeaders.UserAgent])
            assertTrue(request.url.parameters["facets"].orEmpty().contains("categories:forge"))
            respondJson(MODRINTH_SEARCH_RESPONSE)
        }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = null,
            modrinthConfig = ModrinthConfig(baseUrl = "https://example.test/v2")
        )

        val page = catalog.searchMods(
            SearchRequest(
                query = "",
                platform = ModPlatform.MODRINTH,
                target = ModTarget("1.12.2", ModLoader.cleanroom),
                sort = ModSearchSort.DOWNLOADS
            )
        )

        assertEquals(1, page.items.size)
        assertEquals("example-mod", page.items.single().slug)
        assertEquals(1L, page.totalCount)
        client.close()
    }

    @Test
    fun curseForgeFallsBackToDerivedCdnUrl() = runTest {
        val client = mockClient { request ->
            assertEquals("/v1/mods/238222/files/4473440/download-url", request.url.encodedPath)
            respondError(HttpStatusCode.Forbidden)
        }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = CurseForgeConfig("test-key", "https://example.test/v1"),
            modrinthConfig = null
        )

        val download = catalog.resolveDownload(
            ModFile(
                ref = ModFileRef(ModPlatform.CURSEFORGE, "4473440"),
                project = ModProjectRef(ModPlatform.CURSEFORGE, "238222"),
                displayName = "Example",
                fileName = "example mod.jar",
                releaseChannel = ReleaseChannel.RELEASE,
                publishedAt = Instant.EPOCH,
                fileSize = 10,
                minecraftVersions = setOf("1.20.1"),
                loaders = setOf(ModLoader.forge),
                expectedDigest = ExpectedDigest(DigestAlgorithm.CURSEFORGE_MURMUR2, "123"),
                dependencies = emptyList()
            )
        )

        assertEquals(
            "https://mediafilez.forgecdn.net/files/4473/440/example%20mod.jar",
            download.url
        )
        client.close()
    }

    @Test
    fun mixedBatchKeepsSuccessfulPlatformAndReportsUnavailablePlatform() = runTest {
        val client = mockClient {
            respondJson(MODRINTH_PROJECT_RESPONSE)
        }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = null,
            modrinthConfig = ModrinthConfig(baseUrl = "https://example.test/v2")
        )
        val modrinthRef = ModProjectRef(ModPlatform.MODRINTH, "project-id")
        val curseForgeRef = ModProjectRef(ModPlatform.CURSEFORGE, "238222")

        val result = catalog.getProjects(setOf(modrinthRef, curseForgeRef))

        assertEquals("Example Mod", result.found.getValue(modrinthRef).name)
        assertIs<ModCatalogException.PlatformUnavailable>(
            result.platformFailures.getValue(ModPlatform.CURSEFORGE)
        )
        client.close()
    }

    @Test
    fun batchWrapsFailureWhenEveryRequestedPlatformFails() = runTest {
        val client = mockClient { error("HTTP request was not expected") }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = null,
            modrinthConfig = ModrinthConfig(baseUrl = "https://example.test/v2")
        )

        val failure = assertIs<ModCatalogException.AllPlatformsFailed>(
            runCatching {
                catalog.getProjects(setOf(ModProjectRef(ModPlatform.CURSEFORGE, "238222")))
            }.exceptionOrNull()
        )

        assertIs<ModCatalogException.PlatformUnavailable>(
            failure.failures.getValue(ModPlatform.CURSEFORGE)
        )
        client.close()
    }

    @Test
    fun curseForgeLoadsEveryPageAndFiltersReleaseChannels() = runTest {
        var requestCount = 0
        val client = mockClient { request ->
            assertEquals("/v1/mods/238222/files", request.url.encodedPath)
            assertEquals(requestCount.toString(), request.url.parameters["index"])
            respondJson(if (requestCount++ == 0) CURSEFORGE_RELEASE_PAGE else CURSEFORGE_BETA_PAGE)
        }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = CurseForgeConfig("test-key", "https://example.test/v1"),
            modrinthConfig = null
        )

        val files = catalog.listFiles(
            project = ModProjectRef(ModPlatform.CURSEFORGE, "238222"),
            filter = ModFileFilter(ModTarget("1.20.1", ModLoader.forge))
        )

        assertEquals(2, requestCount)
        assertEquals(listOf("1"), files.map { it.ref.fileId })
        client.close()
    }

    @Test
    fun modrinthUsesPrimaryArtifactAndReusesItsDirectUrl() = runTest {
        var requestCount = 0
        val client = mockClient {
            requestCount++
            respondJson(MODRINTH_VERSION_RESPONSE)
        }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = null,
            modrinthConfig = ModrinthConfig(baseUrl = "https://example.test/v2")
        )
        val ref = ModFileRef(ModPlatform.MODRINTH, "version-id")

        val file = catalog.getFiles(setOf(ref)).found.getValue(ref)
        val download = catalog.resolveDownload(file)

        assertEquals("example.jar", file.fileName)
        assertEquals("https://cdn.example/example.jar", download.url)
        assertEquals(1, requestCount)
        client.close()
    }

    @Test
    fun matchesLocalFileByModrinthSha1() = runTest {
        val localFile = Files.createTempFile("craftrdi-mod", ".jar")
        localFile.writeText("abc")
        val client = mockClient { request ->
            assertEquals("/v2/version_files", request.url.encodedPath)
            respondJson(MODRINTH_HASH_RESPONSE)
        }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = null,
            modrinthConfig = ModrinthConfig(baseUrl = "https://example.test/v2")
        )

        try {
            val result = catalog.matchLocalFiles(listOf(localFile))

            assertEquals(setOf(ModPlatform.MODRINTH), result.successfulPlatforms)
            assertEquals("version-id", result.matched.single().matches.single().ref.fileId)
            assertTrue(result.unmatched.isEmpty())
        } finally {
            client.close()
            Files.deleteIfExists(localFile)
        }
    }

    @Test
    fun modrinthFindsUpdatesForMultipleInstalledFilesInOneRequest() = runTest {
        var requestCount = 0
        val client = mockClient { request ->
            requestCount++
            assertEquals("/v2/version_files/update", request.url.encodedPath)
            respondJson(MODRINTH_UPDATE_RESPONSE)
        }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = null,
            modrinthConfig = ModrinthConfig(baseUrl = "https://example.test/v2")
        )
        val first = installedModrinthFile("old-a", "project-a", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
        val second = installedModrinthFile("old-b", "project-b", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")

        val updates = catalog.getUpdates(
            setOf(first, second),
            ModFileFilter(ModTarget("1.20.1", ModLoader.forge))
        )

        assertEquals(1, requestCount)
        assertEquals("new-a", updates.found.getValue(first.ref).ref.fileId)
        assertEquals("2.0.0", updates.found.getValue(first.ref).versionNumber)
        assertTrue(second.ref in updates.missing)
        client.close()
    }

    @Test
    fun curseForgeFindsUpdatesForMultipleProjectsInOneRequest() = runTest {
        var requestCount = 0
        val client = mockClient { request ->
            requestCount++
            assertEquals("/v1/mods", request.url.encodedPath)
            respondJson(CURSEFORGE_PROJECT_UPDATE_RESPONSE)
        }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = CurseForgeConfig("test-key", "https://example.test/v1"),
            modrinthConfig = null
        )
        val installed = ModFile(
            ref = ModFileRef(ModPlatform.CURSEFORGE, "1"),
            project = ModProjectRef(ModPlatform.CURSEFORGE, "238222"),
            displayName = "Old",
            fileName = "old.jar",
            releaseChannel = ReleaseChannel.RELEASE,
            publishedAt = Instant.EPOCH,
            fileSize = 1,
            minecraftVersions = setOf("1.20.1"),
            loaders = setOf(ModLoader.forge),
            expectedDigest = ExpectedDigest(DigestAlgorithm.SHA1, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
            dependencies = emptyList()
        )

        val updates = catalog.getUpdates(
            setOf(installed),
            ModFileFilter(ModTarget("1.20.1", ModLoader.forge))
        )

        assertEquals(1, requestCount)
        assertEquals("2", updates.found.getValue(installed.ref).ref.fileId)
        client.close()
    }

    @Test
    fun batchUpdatesKeepSuccessfulPlatformWhenAnotherThrowsOrdinaryException() = runTest {
        val client = mockClient { request ->
            when (request.url.encodedPath) {
                "/v2/version_files/update" -> respondJson(MODRINTH_UPDATE_RESPONSE)
                "/v1/mods" -> error("CurseForge unavailable")
                else -> error("Unexpected request: ${request.url}")
            }
        }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = CurseForgeConfig("test-key", "https://example.test/v1"),
            modrinthConfig = ModrinthConfig(baseUrl = "https://example.test/v2")
        )
        val modrinth = installedModrinthFile(
            "old-a",
            "project-a",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        )
        val curseForge = ModFile(
            ref = ModFileRef(ModPlatform.CURSEFORGE, "1"),
            project = ModProjectRef(ModPlatform.CURSEFORGE, "238222"),
            displayName = "Old",
            fileName = "old.jar",
            releaseChannel = ReleaseChannel.RELEASE,
            publishedAt = Instant.EPOCH,
            fileSize = 1,
            minecraftVersions = setOf("1.20.1"),
            loaders = setOf(ModLoader.forge),
            expectedDigest = ExpectedDigest(DigestAlgorithm.SHA1, "eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee"),
            dependencies = emptyList()
        )

        val result = catalog.getUpdates(
            setOf(modrinth, curseForge),
            ModFileFilter(ModTarget("1.20.1", ModLoader.forge))
        )

        assertEquals("new-a", result.found.getValue(modrinth.ref).ref.fileId)
        assertIs<ModCatalogException.NetworkFailure>(
            result.platformFailures.getValue(ModPlatform.CURSEFORGE)
        )
        client.close()
    }

    @Test
    fun batchUpdatesPropagateCancellation() = runTest {
        val client = mockClient { throw CancellationException("cancelled") }
        val catalog = DefaultModCatalog(
            httpClient = client,
            curseForgeConfig = null,
            modrinthConfig = ModrinthConfig(baseUrl = "https://example.test/v2")
        )
        val installed = installedModrinthFile(
            "old-a",
            "project-a",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        )

        val error = runCatching {
            catalog.getUpdates(
                setOf(installed),
                ModFileFilter(ModTarget("1.20.1", ModLoader.forge))
            )
        }.exceptionOrNull()

        assertIs<CancellationException>(error)
        client.close()
    }

    private fun installedModrinthFile(id: String, projectId: String, sha1: String) = ModFile(
        ref = ModFileRef(ModPlatform.MODRINTH, id),
        project = ModProjectRef(ModPlatform.MODRINTH, projectId),
        displayName = id,
        fileName = "$id.jar",
        releaseChannel = ReleaseChannel.RELEASE,
        publishedAt = Instant.EPOCH,
        fileSize = 1,
        minecraftVersions = setOf("1.20.1"),
        loaders = setOf(ModLoader.forge),
        expectedDigest = ExpectedDigest(DigestAlgorithm.SHA1, sha1),
        dependencies = emptyList()
    )

    private fun mockClient(handler: MockRequestHandler): HttpClient =
        HttpClient(MockEngine(handler)) {
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        explicitNulls = false
                    }
                )
            }
        }

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.respondJson(content: String) = respond(
        content = content,
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
    )

    companion object {
        private const val MODRINTH_SEARCH_RESPONSE = """
            {
              "hits": [
                {
                  "slug": "example-mod",
                  "title": "Example Mod",
                  "description": "Example summary",
                  "project_type": "mod",
                  "downloads": 42,
                  "icon_url": null,
                  "project_id": "project-id",
                  "date_modified": "2026-01-01T00:00:00Z"
                }
              ],
              "total_hits": 1
            }
        """

        private const val MODRINTH_PROJECT_RESPONSE = """
            [
              {
                "id": "project-id",
                "slug": "example-mod",
                "title": "Example Mod",
                "description": "Example summary",
                "project_type": "mod",
                "downloads": 42,
                "icon_url": null,
                "updated": "2026-01-01T00:00:00Z"
              }
            ]
        """

        private const val CURSEFORGE_RELEASE_PAGE = """
            {
              "data": [
                {
                  "id": 1,
                  "modId": 238222,
                  "displayName": "Release",
                  "fileName": "release.jar",
                  "releaseType": 1,
                  "fileDate": "2026-02-01T00:00:00Z",
                  "fileLength": 10,
                  "gameVersions": ["1.20.1", "Forge"],
                  "fileFingerprint": 123,
                  "dependencies": []
                }
              ],
              "pagination": {"index": 0, "pageSize": 1, "resultCount": 1, "totalCount": 2}
            }
        """

        private const val CURSEFORGE_BETA_PAGE = """
            {
              "data": [
                {
                  "id": 2,
                  "modId": 238222,
                  "displayName": "Beta",
                  "fileName": "beta.jar",
                  "releaseType": 2,
                  "fileDate": "2026-03-01T00:00:00Z",
                  "fileLength": 10,
                  "gameVersions": ["1.20.1", "Forge"],
                  "fileFingerprint": 456,
                  "dependencies": []
                }
              ],
              "pagination": {"index": 1, "pageSize": 1, "resultCount": 1, "totalCount": 2}
            }
        """

        private const val MODRINTH_VERSION_RESPONSE = """
            [
              {
                "id": "version-id",
                "name": "Version 1",
                "version_number": "1.0.0",
                "project_id": "project-id",
                "version_type": "release",
                "game_versions": ["1.20.1"],
                "loaders": ["forge"],
                "date_published": "2026-01-01T00:00:00Z",
                "dependencies": [],
                "files": [
                  {
                    "filename": "example-sources.jar",
                    "url": "https://cdn.example/example-sources.jar",
                    "primary": false,
                    "size": 5,
                    "hashes": {"sha1": "1111111111111111111111111111111111111111"}
                  },
                  {
                    "filename": "example.jar",
                    "url": "https://cdn.example/example.jar",
                    "primary": true,
                    "size": 10,
                    "hashes": {"sha1": "2222222222222222222222222222222222222222"}
                  }
                ]
              }
            ]
        """

        private const val MODRINTH_HASH_RESPONSE = """
            {
              "a9993e364706816aba3e25717850c26c9cd0d89d": {
                "id": "version-id",
                "name": "Version 1",
                "version_number": "1.0.0",
                "project_id": "project-id",
                "version_type": "release",
                "game_versions": ["1.20.1"],
                "loaders": ["forge"],
                "date_published": "2026-01-01T00:00:00Z",
                "dependencies": [],
                "files": [
                  {
                    "filename": "example.jar",
                    "url": "https://cdn.example/example.jar",
                    "primary": true,
                    "size": 10,
                    "hashes": {"sha1": "a9993e364706816aba3e25717850c26c9cd0d89d"}
                  }
                ]
              }
            }
        """

        private const val MODRINTH_UPDATE_RESPONSE = """
            {
              "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa": {
                "id": "new-a",
                "name": "New A",
                "version_number": "2.0.0",
                "project_id": "project-a",
                "version_type": "release",
                "game_versions": ["1.20.1"],
                "loaders": ["forge"],
                "date_published": "2026-02-01T00:00:00Z",
                "dependencies": [],
                "files": [{
                  "filename": "new-a.jar",
                  "url": "https://cdn.example/new-a.jar",
                  "primary": true,
                  "size": 10,
                  "hashes": {"sha1": "cccccccccccccccccccccccccccccccccccccccc"}
                }]
              }
            }
        """

        private const val CURSEFORGE_PROJECT_UPDATE_RESPONSE = """
            {
              "data": [{
                "id": 238222,
                "name": "Example",
                "slug": "example",
                "classId": 6,
                "dateModified": "2026-02-01T00:00:00Z",
                "latestFiles": [{
                  "id": 2,
                  "modId": 238222,
                  "displayName": "New",
                  "fileName": "new.jar",
                  "releaseType": 1,
                  "fileDate": "2026-02-01T00:00:00Z",
                  "fileLength": 10,
                  "gameVersions": ["1.20.1", "Forge"],
                  "hashes": [{"value": "dddddddddddddddddddddddddddddddddddddddd", "algo": 1}],
                  "dependencies": []
                }]
              }]
            }
        """
    }
}
