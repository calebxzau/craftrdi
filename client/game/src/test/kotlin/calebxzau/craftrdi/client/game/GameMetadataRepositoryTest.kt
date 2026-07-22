package calebxzau.craftrdi.client.game

import calebxzau.craftrdi.shared.model.McVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GameMetadataRepositoryTest {
    @Test
    fun loadsBundledMetadataForSupportedVersions() {
        val repository = GameMetadataRepository()

        McVersion.entries.forEach { version ->
            val metadata = repository.load(version)
            assertEquals(version.mcVer, metadata.manifest.id)
            assertTrue(metadata.manifest.downloads.client?.sha1?.isNotBlank() == true)
            assertTrue(metadata.manifest.downloads.clientMappings?.sha1?.isNotBlank() == true)
            assertTrue(metadata.assetIndex.objects.isNotEmpty())
        }
    }
}
