package calebxzau.craftrdi.client.modcatalog.brief

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ModBriefMergerTest {
    @Test
    fun mergesPageMetadataPopularityAndProjectOverrides() {
        val result = ModBriefMerger.merge(
            pclPages = listOf(
                PclWikiPage(
                    mcmodId = 1701,
                    popularity = 23_442,
                    aliases = listOf(
                        PclWikiAlias("xaeros-minimap", null, "Xaero的小地图"),
                        PclWikiAlias("xaeros-minimap-fair-play-edition", null, "Xaero的小地图 - 公平竞争版")
                    )
                )
            ),
            mcmodItems = listOf(
                McmodBriefInfo(
                    mcmodId = 1701,
                    logoUrl = "https://example.test/xaero.png",
                    name = "Xaero's Minimap",
                    nameCn = "Xaero的小地图",
                    intro = "小地图模组"
                )
            )
        ).single()

        assertEquals(23_442, result.popularity)
        assertEquals("Xaero's Minimap", result.name)
        assertEquals("Xaero的小地图", result.nameCn)
        assertNull(result.projects[0].nameCnOverride)
        assertEquals("Xaero的小地图 - 公平竞争版", result.projects[1].nameCnOverride)
    }

    @Test
    fun keepsPclOnlyPageAndDerivesEnglishNameFromSlug() {
        val result = ModBriefMerger.merge(
            pclPages = listOf(
                PclWikiPage(
                    mcmodId = 10,
                    popularity = 100,
                    aliases = listOf(
                        PclWikiAlias("example-mod", null, "示例模组"),
                        PclWikiAlias(null, "example-mod-lite", "示例模组 - 轻量版")
                    )
                )
            ),
            mcmodItems = emptyList()
        ).single()

        assertEquals("Example Mod", result.name)
        assertEquals("示例模组", result.nameCn)
        assertEquals("示例模组 - 轻量版", result.projects[1].nameCnOverride)
        assertNull(result.intro)
        assertNull(result.logoUrl)
    }

    @Test
    fun omitsMcmodOnlyPage() {
        val result = ModBriefMerger.merge(
            pclPages = emptyList(),
            mcmodItems = listOf(
                McmodBriefInfo(
                    mcmodId = 20,
                    logoUrl = "https://example.test/mod.png",
                    name = "MC百科模组",
                    nameCn = null,
                    intro = "介绍"
                )
            )
        )

        assertEquals(emptyList(), result)
    }

    @Test
    fun fillsBlankMcmodFieldsDeterministicallyAndRemovesDuplicateProjects() {
        val result = ModBriefMerger.merge(
            pclPages = listOf(
                PclWikiPage(
                    mcmodId = 30,
                    popularity = 200,
                    aliases = listOf(
                        PclWikiAlias("duplicate", null, "重复模组"),
                        PclWikiAlias("DUPLICATE", null, "另一个名称")
                    )
                )
            ),
            mcmodItems = listOf(
                McmodBriefInfo(30, "", "Canonical Name", null, ""),
                McmodBriefInfo(30, "https://example.test/icon.png", "Other Name", "规范名称", "完整介绍")
            )
        ).single()

        assertEquals("Canonical Name", result.name)
        assertEquals("规范名称", result.nameCn)
        assertEquals("完整介绍", result.intro)
        assertEquals("https://example.test/icon.png", result.logoUrl)
        assertEquals(1, result.projects.size)
        assertEquals("重复模组", result.projects.single().nameCnOverride)
    }
}
