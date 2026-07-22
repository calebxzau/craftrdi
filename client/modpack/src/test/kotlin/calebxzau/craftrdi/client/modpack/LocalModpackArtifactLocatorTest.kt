package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.ExpectedDigest
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.game.McInstallation
import calebxzau.craftrdi.client.game.McInstallationStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals

class LocalModpackArtifactLocatorTest {
    @Test
    fun findsRenamedModInRecordedMinecraftInstance() = runBlocking {
        val root = Files.createTempDirectory("recorded-minecraft")
        val mod = root.resolve("versions/example/mods/renamed.jar")
        Files.createDirectories(mod.parent)
        Files.writeString(mod, "data")
        val locator = LocalModpackArtifactLocator(
            versionsDirectory = Files.createTempDirectory("craftrdi-versions"),
            installationStore = FakeInstallationStore(listOf(McInstallation(root, 1, 1))),
            downloadsDirectory = root.resolve("downloads"),
            transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("unused") }))
        )
        val file = ModpackArchiveFile(
            key = "test",
            targetPath = "mods/original.jar",
            displayName = "Test",
            summary = null,
            iconUrls = emptyList(),
            size = 4,
            digest = ExpectedDigest(DigestAlgorithm.SHA1, "a17c9aaa61e80a1bf71d0d850af4e5baa9800bbd"),
            urls = listOf("https://cdn.modrinth.com/test.jar"),
            required = true
        )

        val found = locator.findAll(listOf(file)) {}

        assertEquals(mod, found[file.key])
    }

    private class FakeInstallationStore(
        private val installations: List<McInstallation>
    ) : McInstallationStore {
        override fun observeAll(): Flow<List<McInstallation>> = flowOf(installations)
        override suspend fun list() = Result.success(installations)
        override suspend fun save(installation: McInstallation) = Result.success(Unit)
        override suspend fun delete(path: Path) = Result.success(Unit)
        override suspend fun lastFullScanAt() = Result.success<Long?>(null)
        override suspend fun setLastFullScanAt(scannedAt: Long) = Result.success(Unit)
    }
}
