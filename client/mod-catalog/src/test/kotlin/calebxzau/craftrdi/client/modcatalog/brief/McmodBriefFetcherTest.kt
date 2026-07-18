package calebxzau.craftrdi.client.modcatalog.brief

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class McmodBriefFetcherTest {
    @Test
    fun parsesMcmodListPage() {
        val page = McmodBriefPageParser.parse(pageHtml(1, 2, 123, "Example Mod", "示例模组"))

        assertEquals(McmodPageInfo(1, 2, 2), page.pageInfo)
        assertEquals(
            McmodBriefInfo(
                mcmodId = 123,
                logoUrl = "https://www.mcmod.cn/images/example.png",
                name = "Example Mod",
                nameCn = "示例模组",
                intro = "示例简介"
            ),
            page.items.single()
        )
    }

    @Test
    fun fetchesMissingPagesAndCachesHtmlAndJson() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine { request ->
            requests++
            val pageNumber = request.url.parameters["page"]?.toInt() ?: 1
            respond(
                content = if (pageNumber == 1) {
                    pageHtml(1, 2, 123, "Example Mod", "示例模组")
                } else {
                    pageHtml(2, 2, 456, "Second Mod", "第二模组")
                },
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
            )
        })
        val dataDir = Files.createTempDirectory("craftrdi-mcmod-data")
        try {
            val result = McmodBriefFetcher(
                httpClient = client,
                dataDir = dataDir,
                requestIntervalMillis = 0
            ).fetch("1.20.1")

            assertEquals(2, requests)
            assertEquals(2, result.totalPages)
            assertEquals(listOf(123, 456), result.items.map(McmodBriefInfo::mcmodId))
            assertEquals(2, result.downloadedPages)
            assertEquals(0, result.jsonCacheHits)
            assertEquals(0, result.htmlCacheHits)
            assertTrue(Files.exists(dataDir.resolve("1.20.1_1.html")))
            assertTrue(Files.exists(dataDir.resolve("1.20.1_1.json")))
            assertTrue(Files.exists(dataDir.resolve("1.20.1_2.html")))
            assertTrue(Files.exists(dataDir.resolve("1.20.1_2.json")))
        } finally {
            client.close()
            dataDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun reusesJsonCacheForRemainingPages() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            respond(
                content = pageHtml(1, 2, 123, "Example Mod", "示例模组"),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
            )
        })
        val dataDir = Files.createTempDirectory("craftrdi-mcmod-json-cache")
        try {
            dataDir.resolve("1.20.1_2.json").writeText(
                Json.encodeToString(listOf(McmodBriefInfo(456, "", "Cached Mod", null, "")))
            )

            val result = McmodBriefFetcher(client, dataDir, requestIntervalMillis = 0).fetch("1.20.1")

            assertEquals(1, requests)
            assertEquals(1, result.downloadedPages)
            assertEquals(1, result.jsonCacheHits)
            assertEquals(0, result.htmlCacheHits)
            assertEquals(listOf(123, 456), result.items.map(McmodBriefInfo::mcmodId))
        } finally {
            client.close()
            dataDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun repairsBrokenJsonFromHtmlCache() = runTest {
        val client = HttpClient(MockEngine {
            respond(
                content = pageHtml(1, 2, 123, "Example Mod", "示例模组"),
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
            )
        })
        val dataDir = Files.createTempDirectory("craftrdi-mcmod-html-cache")
        try {
            dataDir.resolve("1.20.1_2.json").writeText("broken")
            dataDir.resolve("1.20.1_2.html").writeText(pageHtml(2, 2, 456, "Recovered Mod", "恢复模组"))

            val result = McmodBriefFetcher(client, dataDir, requestIntervalMillis = 0).fetch("1.20.1")

            assertEquals(1, result.downloadedPages)
            assertEquals(0, result.jsonCacheHits)
            assertEquals(1, result.htmlCacheHits)
            assertEquals(listOf(123, 456), result.items.map(McmodBriefInfo::mcmodId))
            assertTrue(dataDir.resolve("1.20.1_2.json").toFile().readText().startsWith("["))
        } finally {
            client.close()
            dataDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun redownloadsPageWhenJsonAndHtmlCachesAreBroken() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine { request ->
            requests++
            val pageNumber = request.url.parameters["page"]?.toInt() ?: 1
            respond(
                content = if (pageNumber == 1) {
                    pageHtml(1, 2, 123, "Example Mod", "示例模组")
                } else {
                    pageHtml(2, 2, 456, "Downloaded Mod", "下载模组")
                },
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
            )
        })
        val dataDir = Files.createTempDirectory("craftrdi-mcmod-broken-cache")
        try {
            dataDir.resolve("1.20.1_2.json").writeText("broken")
            dataDir.resolve("1.20.1_2.html").writeText("broken")

            val result = McmodBriefFetcher(client, dataDir, requestIntervalMillis = 0).fetch("1.20.1")

            assertEquals(2, requests)
            assertEquals(2, result.downloadedPages)
            assertEquals(0, result.jsonCacheHits)
            assertEquals(0, result.htmlCacheHits)
            assertEquals(listOf(123, 456), result.items.map(McmodBriefInfo::mcmodId))
        } finally {
            client.close()
            dataDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun retriesAutomaticallyAfterTooManyRequests() = runTest {
        var requests = 0
        val client = HttpClient(MockEngine {
            requests++
            if (requests == 1) {
                respond(
                    content = "rate limited",
                    status = HttpStatusCode.TooManyRequests,
                    headers = headersOf(HttpHeaders.RetryAfter, "0")
                )
            } else {
                respond(
                    content = pageHtml(1, 1, 123, "Example Mod", "示例模组"),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
                )
            }
        })
        val dataDir = Files.createTempDirectory("craftrdi-mcmod-rate-limit")
        try {
            val result = McmodBriefFetcher(client, dataDir, requestIntervalMillis = 0).fetch("1.20.1")

            assertEquals(2, requests)
            assertEquals(listOf(123), result.items.map(McmodBriefInfo::mcmodId))
            assertEquals(1, result.downloadedPages)
        } finally {
            client.close()
            dataDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun keepsSuccessfulPageCacheWhenALaterPageFails() = runTest {
        val client = HttpClient(MockEngine { request ->
            when (request.url.parameters["page"]?.toInt() ?: 1) {
                1 -> respond(
                    content = pageHtml(1, 3, 123, "First Mod", "第一模组"),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
                )

                2 -> respond(
                    content = pageHtml(2, 3, 456, "Second Mod", "第二模组"),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
                )

                else -> respond("failed", HttpStatusCode.InternalServerError)
            }
        })
        val dataDir = Files.createTempDirectory("craftrdi-mcmod-partial-success")
        try {
            assertFailsWith<IOException> {
                McmodBriefFetcher(
                    httpClient = client,
                    dataDir = dataDir,
                    requestIntervalMillis = 0,
                    maxConcurrentRequests = 1
                ).fetch("1.20.1")
            }

            assertTrue(Files.exists(dataDir.resolve("1.20.1_1.html")))
            assertTrue(Files.exists(dataDir.resolve("1.20.1_1.json")))
            assertTrue(Files.exists(dataDir.resolve("1.20.1_2.html")))
            assertTrue(Files.exists(dataDir.resolve("1.20.1_2.json")))
        } finally {
            client.close()
            dataDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun savesDownloadedHtmlBeforeParsingIt() = runTest {
        val client = HttpClient(MockEngine {
            respond(
                content = "not an MC百科 list page",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Text.Html.toString())
            )
        })
        val dataDir = Files.createTempDirectory("craftrdi-mcmod-parse-failure")
        try {
            assertFailsWith<IOException> {
                McmodBriefFetcher(client, dataDir, requestIntervalMillis = 0).fetch("1.20.1")
            }

            assertEquals(
                "not an MC百科 list page",
                dataDir.resolve("1.20.1_1.html").toFile().readText()
            )
            assertTrue(Files.notExists(dataDir.resolve("1.20.1_1.json")))
        } finally {
            client.close()
            dataDir.toFile().deleteRecursively()
        }
    }

    private fun pageHtml(
        currentPage: Int,
        totalPages: Int,
        mcmodId: Int,
        name: String,
        nameCn: String
    ): String = """
        <html>
        <body>
          <div class="common-pagination">当前 $currentPage / $totalPages 页，共计 2 条。</div>
          <div class="modlist-block">
            <a href="/class/$mcmodId.html"><img data-original="/images/example.png"></a>
            <div class="title"><span class="name">$nameCn</span><span class="ename">$name</span></div>
            <div class="intro-content"> 示例简介 </div>
          </div>
        </body>
        </html>
    """.trimIndent()
}
