package calebxzau.craftrdi.client.modcatalog

import calebxzau.craftrdi.shared.model.ModLoader
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RealPlatformSmokeTest {
    @Test
    fun searchesBothRealPlatformsWhenExplicitlyEnabled() = runTest {
        if (System.getProperty(LIVE_TEST_PROPERTY) != "true") return@runTest
        val client = HttpClient(OkHttp) {
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        explicitNulls = false
                    }
                )
            }
        }
        try {
            val catalog = createModCatalog(client)
            val target = ModTarget("1.20.1", ModLoader.forge)
            val curseForge = catalog.searchMods(
                SearchRequest("jei", ModPlatform.CURSEFORGE, target, pageSize = 5)
            )
            val modrinth = catalog.searchMods(
                SearchRequest("jei", ModPlatform.MODRINTH, target, pageSize = 5)
            )

            assertTrue(curseForge.items.isNotEmpty())
            assertTrue(modrinth.items.isNotEmpty())

            val projects = listOf(curseForge.items.first(), modrinth.items.first())
            val projectLookup = catalog.getProjects(projects.mapTo(linkedSetOf()) { it.ref })
            assertEquals(2, projectLookup.found.size)

            val files = projects.map { project ->
                catalog.listFiles(project.ref, ModFileFilter(target)).first()
            }
            val fileLookup = catalog.getFiles(files.mapTo(linkedSetOf()) { it.ref })
            assertEquals(2, fileLookup.found.size)

            files.forEach { file ->
                assertTrue(catalog.resolveDownload(file).url.startsWith("https://"))
            }
        } finally {
            client.close()
        }
    }

    companion object {
        const val LIVE_TEST_PROPERTY = "craftrdi.modCatalog.live"
    }
}
