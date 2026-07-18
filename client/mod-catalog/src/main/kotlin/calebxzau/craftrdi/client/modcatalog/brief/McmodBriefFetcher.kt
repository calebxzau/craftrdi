package calebxzau.craftrdi.client.modcatalog.brief

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.isSuccess
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration.Companion.milliseconds

internal data class McmodBriefFetchResult(
    val mcVersion: String,
    val totalPages: Int,
    val totalItems: Int,
    val items: List<McmodBriefInfo>,
    val downloadedPages: Int,
    val jsonCacheHits: Int,
    val htmlCacheHits: Int
)

internal class McmodBriefFetcher(
    private val httpClient: HttpClient,
    private val dataDir: Path = Path.of("mcmod-data"),
    private val requestIntervalMillis: Long = 300,
    private val maxRateLimitRetries: Int = 500,
    maxConcurrentRequests: Int = 3
) {
    private val logger = KotlinLogging.logger {}
    private val json = Json { prettyPrint = true }
    private val downloadSemaphore = Semaphore(maxConcurrentRequests)
    private val requestStartMutex = Mutex()
    private var nextRequestStartMillis = 0L

    suspend fun fetch(mcVersion: String): McmodBriefFetchResult = coroutineScope {
        require(mcVersion.matches(Regex("[A-Za-z0-9._-]+"))) { "Invalid Minecraft version: $mcVersion" }
        Files.createDirectories(dataDir)
        logger.info {
            "开始更新MC百科数据: version=$mcVersion cacheDir=${dataDir.toAbsolutePath().normalize()}"
        }

        logger.info { "刷新MC百科首页: version=$mcVersion page=1" }
        val firstPage = downloadMissingPage(mcVersion, 1)
        val pageInfo = checkNotNull(firstPage.pageInfo) { "MC百科首页缺少分页信息: version=$mcVersion" }
        val itemsById = linkedMapOf<Int, McmodBriefInfo>()
        firstPage.items.forEach { itemsById.putIfAbsent(it.mcmodId, it) }
        val remainingPages = (2..pageInfo.totalPages).map { pageNumber ->
            async { loadPage(mcVersion, pageNumber) }
        }.awaitAll()
        remainingPages.forEach { loaded ->
            loaded.items.forEach { itemsById.putIfAbsent(it.mcmodId, it) }
        }
        val loadedPages = listOf(firstPage) + remainingPages

        val result = McmodBriefFetchResult(
            mcVersion = mcVersion,
            totalPages = pageInfo.totalPages,
            totalItems = pageInfo.totalItems,
            items = itemsById.values.toList(),
            downloadedPages = loadedPages.count { it.source == PageSource.DOWNLOAD },
            jsonCacheHits = loadedPages.count { it.source == PageSource.JSON_CACHE },
            htmlCacheHits = loadedPages.count { it.source == PageSource.HTML_CACHE }
        )
        logger.info {
            "MC百科数据更新完成: version=$mcVersion pages=${result.totalPages} " +
                "items=${result.items.size} downloaded=${result.downloadedPages} " +
                "jsonCache=${result.jsonCacheHits} htmlCache=${result.htmlCacheHits}"
        }
        result
    }

    private suspend fun loadPage(mcVersion: String, pageNumber: Int): LoadedPage {
        val jsonFile = pageFile(mcVersion, pageNumber, "json")
        if (Files.exists(jsonFile)) {
            try {
                json.decodeFromString<List<McmodBriefInfo>>(Files.readString(jsonFile))
            } catch (cause: Exception) {
                logger.warn(cause) { "JSON缓存无效，尝试HTML缓存: ${jsonFile.fileName}" }
                null
            }?.let { items ->
                logger.info { "复用JSON缓存: ${jsonFile.fileName}" }
                return LoadedPage(
                    items = items,
                    pageInfo = null,
                    source = PageSource.JSON_CACHE
                )
            }
        }

        val htmlFile = pageFile(mcVersion, pageNumber, "html")
        if (Files.exists(htmlFile)) {
            try {
                parseAndCacheJson(mcVersion, pageNumber, Files.readString(htmlFile))
            } catch (cause: Exception) {
                logger.warn(cause) { "HTML缓存无效，重新下载: ${htmlFile.fileName}" }
                null
            }?.let { page ->
                logger.info { "复用HTML缓存并生成JSON: ${htmlFile.fileName}" }
                return LoadedPage(page.items, page.pageInfo, PageSource.HTML_CACHE)
            }
        }
        return downloadMissingPage(mcVersion, pageNumber)
    }

    private suspend fun downloadMissingPage(mcVersion: String, pageNumber: Int): LoadedPage =
        downloadSemaphore.withPermit {
            val url = pageUrl(mcVersion, pageNumber)
            logger.info { "下载MC百科页面: version=$mcVersion page=$pageNumber url=$url" }
            val html = downloadPage(mcVersion, pageNumber, url)
            val htmlFile = pageFile(mcVersion, pageNumber, "html")
            writeTextAtomically(htmlFile, html)
            logger.info { "已保存HTML: ${htmlFile.fileName}" }
            val page = try {
                McmodBriefPageParser.parse(html)
            } catch (cause: Exception) {
                logger.error(cause) { "MC百科页面解析失败: version=$mcVersion page=$pageNumber url=$url" }
                throw IOException("MC百科页面解析失败: version=$mcVersion page=$pageNumber url=$url", cause)
            }
            val jsonFile = pageFile(mcVersion, pageNumber, "json")
            writeTextAtomically(jsonFile, json.encodeToString(page.items))
            logger.info { "已保存JSON: ${jsonFile.fileName} items=${page.items.size}" }
            LoadedPage(page.items, page.pageInfo, PageSource.DOWNLOAD)
        }

    private suspend fun awaitRequestStart() {
        requestStartMutex.withLock {
            val waitMillis = nextRequestStartMillis - System.currentTimeMillis()
            if (waitMillis > 0) delay(waitMillis)
            nextRequestStartMillis = System.currentTimeMillis() + requestIntervalMillis
        }
    }

    private fun parseAndCacheJson(mcVersion: String, pageNumber: Int, html: String): McmodBriefPage {
        val page = McmodBriefPageParser.parse(html)
        writeTextAtomically(pageFile(mcVersion, pageNumber, "json"), json.encodeToString(page.items))
        return page
    }

    private suspend fun downloadPage(mcVersion: String, pageNumber: Int, url: String): String {
        var retries = 0
        while (true) {
            awaitRequestStart()
            val response = httpClient.get(url) {
                header(
                    HttpHeaders.UserAgent,
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/138 Safari/537.36"
                )
                header(HttpHeaders.AcceptLanguage, "zh-CN,zh;q=0.9")
                accept(ContentType.Text.Html)
            }
            if (response.status == HttpStatusCode.TooManyRequests) {
                if (retries >= maxRateLimitRetries) {
                    response.bodyAsText()
                    logger.error {
                        "MC百科HTTP 429重试次数已达上限: version=$mcVersion " +
                            "page=$pageNumber retries=$maxRateLimitRetries url=$url"
                    }
                    throw IOException(
                        "MC百科请求失败: version=$mcVersion page=$pageNumber " +
                            "HTTP 429 retries=$maxRateLimitRetries url=$url"
                    )
                }
                retries++
                val retryAfterMillis = response.headers[HttpHeaders.RetryAfter]
                    ?.toLongOrNull()
                    ?.times(1_000)
                    ?: 1000L
                response.bodyAsText()
                logger.warn {
                    "MC百科触发HTTP 429，等待${retryAfterMillis}ms后重试: " +
                        "version=$mcVersion page=$pageNumber retry=$retries/$maxRateLimitRetries"
                }
                delay(retryAfterMillis.milliseconds)
                continue
            }
            if (!response.status.isSuccess()) {
                response.bodyAsText()
                logger.error {
                    "MC百科请求失败: version=$mcVersion page=$pageNumber " +
                        "HTTP=${response.status.value} url=$url"
                }
                throw IOException(
                    "MC百科请求失败: version=$mcVersion page=$pageNumber HTTP ${response.status.value} url=$url"
                )
            }
            return response.bodyAsText().takeIf { it.isNotBlank() }
                ?: throw IOException("MC百科返回空页面: version=$mcVersion page=$pageNumber url=$url")
        }
    }

    private fun pageUrl(mcVersion: String, pageNumber: Int): String =
        URLBuilder("https://www.mcmod.cn/modlist.html").apply {
            parameters.append("mcver", mcVersion)
            parameters.append("platform", "1")
            parameters.append("sort", "createtime")
            if (pageNumber > 1) parameters.append("page", pageNumber.toString())
        }.buildString()

    private fun pageFile(mcVersion: String, pageNumber: Int, extension: String): Path =
        dataDir.resolve("${mcVersion}_${pageNumber}.$extension")

    private data class LoadedPage(
        val items: List<McmodBriefInfo>,
        val pageInfo: McmodPageInfo?,
        val source: PageSource
    )

    private enum class PageSource {
        DOWNLOAD,
        JSON_CACHE,
        HTML_CACHE
    }
}
