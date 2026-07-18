package calebxzau.craftrdi.client.modcatalog.brief

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.runBlocking

private val mcVersions = listOf("1.20.1", "1.21.1")

fun main() = runBlocking {
    val httpClient = HttpClient(OkHttp) {
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 30_000
            socketTimeoutMillis = 30_000
        }
    }
    try {
        val fetcher = McmodBriefFetcher(httpClient)
        mcVersions.forEach { mcVersion ->
            val result = fetcher.fetch(mcVersion)
            println("Minecraft版本: ${result.mcVersion}")
            println("总页数: ${result.totalPages}")
            println("MC百科声明条目数: ${result.totalItems}")
            println("实际唯一mcmodId数量: ${result.items.size}")
            println("网络下载页数: ${result.downloadedPages}")
            println("复用JSON缓存页数: ${result.jsonCacheHits}")
            println("复用HTML缓存页数: ${result.htmlCacheHits}")
            println("缓存目录: mcmod-data")
        }
    } finally {
        httpClient.close()
    }
}
