package calebxzau.craftrdi.client.modcatalog

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModrinthContentCatalogTest {
    @Test
    fun searchesResourcePacksForTargetMinecraftVersion() = runTest {
        val engine = MockEngine { request ->
            assertEquals("/v2/search", request.url.encodedPath)
            val facets = request.url.parameters["facets"].orEmpty()
            assertTrue(facets.contains("project_type:resourcepack"))
            assertTrue(facets.contains("versions:1.20.1"))
            respondJson(SEARCH_RESPONSE)
        }
        val client = testClient(engine)
        try {
            val catalog = createModrinthContentCatalog(
                client,
                ModrinthConfig(baseUrl = "https://example.test/v2")
            )

            val page = catalog.search(
                ContentSearchRequest(
                    query = "faithful",
                    type = ModrinthContentType.RESOURCE_PACK,
                    minecraftVersion = "1.20.1"
                )
            )

            val project = page.items.single()
            assertEquals("Faithful", project.name)
            assertEquals("https://cdn.example/banner.png", project.bannerUrl)
            assertEquals(1234, project.follows)
            assertEquals(1, page.totalCount)
        } finally {
            client.close()
        }
    }

    @Test
    fun listsCompatibleVersionPrimaryFiles() = runTest {
        val engine = MockEngine { request ->
            assertEquals("/v2/project/project-id/version", request.url.encodedPath)
            assertEquals("[\"1.20.1\"]", request.url.parameters["game_versions"])
            respondJson(VERSION_RESPONSE)
        }
        val client = testClient(engine)
        try {
            val catalog = createModrinthContentCatalog(
                client,
                ModrinthConfig(baseUrl = "https://example.test/v2")
            )

            val versions = catalog.listVersions("project-id", "1.20.1")

            val file = versions.single().file
            assertEquals("Faithful.zip", file.fileName)
            assertEquals("abc123", file.sha1)
            assertEquals(42, file.size)
        } finally {
            client.close()
        }
    }

    private fun io.ktor.client.engine.mock.MockRequestHandleScope.respondJson(content: String) = respond(
        content = content,
        status = HttpStatusCode.OK,
        headers = headersOf(HttpHeaders.ContentType, "application/json")
    )

    private fun testClient(engine: MockEngine) = HttpClient(engine) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
    }

    private companion object {
        const val SEARCH_RESPONSE = """
            {
              "hits": [{
                "project_id": "project-id",
                "slug": "faithful",
                "title": "Faithful",
                "description": "Classic textures",
                "project_type": "resourcepack",
                "downloads": 100,
                "follows": 1234,
                "icon_url": null,
                "gallery": ["https://cdn.example/gallery.png"],
                "featured_gallery": "https://cdn.example/banner.png",
                "date_modified": "2026-01-01T00:00:00Z"
              }],
              "offset": 0,
              "limit": 20,
              "total_hits": 1
            }
        """

        const val VERSION_RESPONSE = """
            [{
              "id": "version-id",
              "name": "Faithful 1.0",
              "version_number": "1.0",
              "date_published": "2026-01-01T00:00:00Z",
              "version_type": "release",
              "changelog": "Initial release",
              "files": [{
                "filename": "Faithful.zip",
                "url": "https://cdn.example/Faithful.zip",
                "size": 42,
                "primary": true,
                "hashes": {"sha1": "abc123"}
              }]
            }]
        """
    }
}
