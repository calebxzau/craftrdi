package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.game.McInstallation
import calebxzau.craftrdi.client.game.McInstallationStore
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalModpackScannerTest {
    @Test
    fun findsSupportedBootstrapLauncherPack() = runTest {
        val root = Files.createTempDirectory("local-modpack-scan")
        try {
            createCandidate(
                root = root,
                name = "RDI5.5",
                clientVersion = "1.21.1",
                mainClass = "cpw.mods.bootstraplauncher.BootstrapLauncher"
            )

            val result = scanner(root).scan(listOf(installation(root)))

            assertEquals(1, result.size)
            assertEquals(ModLoader.neoforge, result.single().loader)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun treatsBootstrapLauncherBelow121AsForgeWithoutRequiringId() = runTest {
        val root = Files.createTempDirectory("local-modpack-scan")
        try {
            createCandidate(
                root = root,
                name = "ForgePack",
                clientVersion = "1.20.1",
                mainClass = "cpw.mods.bootstraplauncher.BootstrapLauncher",
                includeId = false
            )

            val result = scanner(root).scan(listOf(installation(root)))

            assertEquals(ModLoader.forge, result.single().loader)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun ignoresCandidateWithoutDirectJar() = runTest {
        val root = Files.createTempDirectory("local-modpack-scan")
        try {
            val directory = createCandidate(
                root = root,
                name = "DisabledPack",
                clientVersion = "1.20.1",
                mainClass = "net.minecraft.launchwrapper.Launch",
                jarName = "example.jar.disabled"
            )
            directory.resolve("mods/nested").createDirectories()
            directory.resolve("mods/nested/example.jar").createFile()

            assertTrue(scanner(root).scan(listOf(installation(root))).isEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun ignoresUnsupportedMainClass() = runTest {
        val root = Files.createTempDirectory("local-modpack-scan")
        try {
            createCandidate(root, "Vanilla", "1.20.1", "net.minecraft.client.main.Main")

            assertTrue(scanner(root).scan(listOf(installation(root))).isEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun ignoresLoaderThatIsNotConfiguredForMcVersion() = runTest {
        val root = Files.createTempDirectory("local-modpack-scan")
        try {
            createCandidate(
                root,
                "CleanroomPack",
                "1.20.1",
                "top.outlands.foundation.boot.Foundation"
            )

            assertTrue(scanner(root).scan(listOf(installation(root))).isEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun requiresManifestFileNameToMatchDirectoryExactly() = runTest {
        val root = Files.createTempDirectory("local-modpack-scan")
        try {
            createCandidate(
                root,
                "CasePack",
                "1.20.1",
                "net.minecraft.launchwrapper.Launch",
                manifestFileName = "casepack.json"
            )

            assertTrue(scanner(root).scan(listOf(installation(root))).isEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    private fun scanner(root: Path) = LocalModpackScanner(FakeStore(listOf(installation(root))))

    private fun installation(root: Path) = McInstallation(root, 1, 1)

    private fun createCandidate(
        root: Path,
        name: String,
        clientVersion: String,
        mainClass: String,
        jarName: String = "example.jar",
        includeId: Boolean = true,
        manifestFileName: String = "$name.json"
    ): Path {
        val directory = root.resolve("versions").resolve(name).createDirectories()
        directory.resolve("mods").createDirectories().resolve(jarName).createFile()
        val idField = if (includeId) "\"id\":\"$name\"," else ""
        directory.resolve(manifestFileName).writeText(
            """{$idField"clientVersion":"$clientVersion","mainClass":"$mainClass"}"""
        )
        return directory
    }

    private class FakeStore(installations: List<McInstallation>) : McInstallationStore {
        private val values = MutableStateFlow(installations)
        override fun observeAll(): Flow<List<McInstallation>> = values
        override suspend fun list() = Result.success(values.value)
        override suspend fun save(installation: McInstallation) = Result.success(Unit)
        override suspend fun delete(path: Path) = Result.success(Unit)
        override suspend fun lastFullScanAt() = Result.success<Long?>(null)
        override suspend fun setLastFullScanAt(scannedAt: Long) = Result.success(Unit)
    }
}
