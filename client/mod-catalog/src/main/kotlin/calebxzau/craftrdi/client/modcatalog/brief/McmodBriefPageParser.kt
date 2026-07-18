package calebxzau.craftrdi.client.modcatalog.brief

import kotlinx.serialization.Serializable
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Serializable
internal data class McmodBriefInfo(
    val mcmodId: Int,
    val logoUrl: String,
    val name: String,
    val nameCn: String? = null,
    val intro: String
)

internal data class McmodPageInfo(
    val currentPage: Int,
    val totalPages: Int,
    val totalItems: Int
)

internal data class McmodBriefPage(
    val pageInfo: McmodPageInfo,
    val items: List<McmodBriefInfo>
)

internal object McmodBriefPageParser {
    private val pageInfoRegex = Regex("当前\\s*(\\d+)\\s*/\\s*(\\d+)\\s*页[^0-9]*?(\\d+)\\s*条")
    private val classIdRegex = Regex("/class/(\\d+)\\.html")

    fun parse(html: String, baseUrl: String = "https://www.mcmod.cn/"): McmodBriefPage {
        val document = Jsoup.parse(html, baseUrl)
        return McmodBriefPage(
            pageInfo = parsePageInfo(document),
            items = parseItems(document)
        )
    }

    private fun parsePageInfo(document: Document): McmodPageInfo {
        val match = sequence {
            yieldAll(document.select(".page-info, .common-pagination, .pagination, .page").map(Element::text))
            yield(document.body().text())
        }.firstNotNullOfOrNull(pageInfoRegex::find)
            ?: error("无法解析MC百科分页信息")
        return McmodPageInfo(
            currentPage = match.groupValues[1].toInt(),
            totalPages = match.groupValues[2].toInt(),
            totalItems = match.groupValues[3].toInt()
        )
    }

    private fun parseItems(document: Document): List<McmodBriefInfo> {
        val blocks = document.select(".modlist-block")
        check(blocks.isNotEmpty()) { "MC百科页面没有modlist-block" }
        return blocks.mapNotNull { block ->
            val link = block.selectFirst("a[href^=/class/]") ?: return@mapNotNull null
            val mcmodId = classIdRegex.find(link.attr("href"))
                ?.groupValues
                ?.get(1)
                ?.toIntOrNull()
                ?: return@mapNotNull null
            val logoUrl = block.selectFirst("img")?.let { image: Element ->
                sequenceOf(
                    image.absUrl("data-original"),
                    image.absUrl("data-src"),
                    image.absUrl("src")
                ).firstOrNull { it.isNotBlank() }
            }.orEmpty()
            val intro = block.selectFirst(".intro-content")?.text()?.trim().orEmpty()
            val rawNameCn = block.selectFirst(".title > .name")?.text()?.trim().orEmpty()
            val rawName = block.selectFirst(".title > .ename")?.text()?.trim().orEmpty()
            McmodBriefInfo(
                mcmodId = mcmodId,
                logoUrl = logoUrl,
                name = rawName.ifBlank { rawNameCn.ifBlank { "class-$mcmodId" } },
                nameCn = rawNameCn.takeIf { rawName.isNotBlank() && it.isNotBlank() },
                intro = intro
            )
        }
    }
}
