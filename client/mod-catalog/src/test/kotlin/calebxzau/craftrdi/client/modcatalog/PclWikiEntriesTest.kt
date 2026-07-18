package calebxzau.craftrdi.client.modcatalog

import calebxzau.craftrdi.client.modcatalog.brief.PclWikiAlias
import calebxzau.craftrdi.client.modcatalog.brief.PclWikiEntries
import calebxzau.craftrdi.client.modcatalog.brief.PclWikiPage
import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals

class PclWikiEntriesTest {
    @Test
    fun readsPopularityPhysicalIdsAndAliases() {
        val pages = PclWikiEntries.parse(
            "\n" +
                "industrial-craft@|工业时代2 (Industrial Craft 2)\n" +
                "\n" +
                "railcraft@railcraft-reborn|铁路*¨railcraft-reborn|铁路 (Railcraft)\n" +
                "forestry@|林业*\n" +
                "3Fd3EC3F5"
        )

        assertEquals(listOf(2, 4, 5), pages.map(PclWikiPage::mcmodId))
        assertEquals(listOf(23_517, 23_404, 23_483), pages.map(PclWikiPage::popularity))
        assertEquals(
            listOf(
                PclWikiAlias("railcraft", "railcraft-reborn", "铁路 (Railcraft)"),
                PclWikiAlias("railcraft-reborn", null, "铁路 (Railcraft)")
            ),
            pages[1].aliases
        )
        assertEquals("林业 (Forestry)", pages[2].aliases.single().nameCn)
    }

    @Test
    fun readsWikiEntriesFromFile() {
        val file = Files.createTempFile("craftrdi-wiki-entries", ".txt")
        try {
            file.writeText("example-mod|示例模组\n001")

            val page = PclWikiEntries.read(file).single()

            assertEquals(1, page.mcmodId)
            assertEquals(1, page.popularity)
            assertEquals("example-mod", page.aliases.single().curseForgeSlug)
        } finally {
            Files.deleteIfExists(file)
        }
    }
}
