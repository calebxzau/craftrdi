package calebxzau.craftrdi.client.modcatalog.brief

import calebxzau.craftrdi.client.modcatalog.ModPlatform
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ModBriefCatalogTest {
    @Test
    fun opensBundledDatabaseAndFindsMcmodProject() = runTest {
        val catalog = openBundledModBriefCatalog()

        try {
            val brief = catalog.findByProject(ModPlatform.CURSEFORGE, "kotlin-for-forge")

            assertEquals(2890, brief?.mcmodId)
            assertEquals("为 Minecraft Forge 添加 Kotlin 语言支持。", brief?.intro)
        } finally {
            catalog.close()
        }
    }
}
