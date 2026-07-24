package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.task.TaskManager
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import java.nio.file.Files
import java.util.Base64
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

class ModpackContentManagerTest {
    @Test
    fun readsDirectoryResourcePackIconAndDescription() = runTest {
        val root = Files.createTempDirectory("directory-resourcepack-metadata")
        val modpackId = Uuid.generateV7().toJavaUuid()
        val pack = root.resolve("$modpackId/resourcepacks/Folder Pack").createDirectories()
        pack.resolve("pack.png").writeBytes(PNG_BYTES)
        pack.resolve("pack.mcmeta").writeText("""{"pack":{"description":"Classic textures"}}""")
        val httpClient = HttpClient(MockEngine { error("HTTP request was not expected") })
        try {
            val manager = ModpackContentManager(
                versionsDirectory = root,
                transfer = VerifiedFileTransfer(httpClient),
                taskQueue = TaskManager(scope = backgroundScope)
            )

            val entry = manager.list(modpackId, ModpackContentType.RESOURCE_PACK).getOrThrow().single()

            assertEquals("Classic textures", entry.description)
            assertEquals(PNG_BYTES.toList(), entry.iconBytes?.toList())
        } finally {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun readsZipResourcePackIconAndTextComponentDescription() = runTest {
        val root = Files.createTempDirectory("zip-resourcepack-metadata")
        val modpackId = Uuid.generateV7().toJavaUuid()
        val resourcepacks = root.resolve("$modpackId/resourcepacks").createDirectories()
        val zip = resourcepacks.resolve("Faithful.zip")
        ZipOutputStream(Files.newOutputStream(zip)).use { output ->
            output.putNextEntry(ZipEntry("pack.png"))
            output.write(PNG_BYTES)
            output.closeEntry()
            output.putNextEntry(ZipEntry("pack.mcmeta"))
            output.write(
                """{"pack":{"description":{"text":"Hello ","extra":[{"text":"World"},{"text":"!"}]}}}"""
                    .encodeToByteArray()
            )
            output.closeEntry()
        }
        val httpClient = HttpClient(MockEngine { error("HTTP request was not expected") })
        try {
            val manager = ModpackContentManager(
                versionsDirectory = root,
                transfer = VerifiedFileTransfer(httpClient),
                taskQueue = TaskManager(scope = backgroundScope)
            )

            val entry = manager.list(modpackId, ModpackContentType.RESOURCE_PACK).getOrThrow().single()

            assertEquals("Hello World!", entry.description)
            assertEquals(PNG_BYTES.toList(), entry.iconBytes?.toList())
        } finally {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun missingResourcePackMetadataFallsBackWithoutChangingShaderEntries() = runTest {
        val root = Files.createTempDirectory("resourcepack-metadata-fallback")
        val modpackId = Uuid.generateV7().toJavaUuid()
        root.resolve("$modpackId/resourcepacks/No Metadata").createDirectories()
        root.resolve("$modpackId/shaderpacks/Shader Folder").createDirectories()
        val httpClient = HttpClient(MockEngine { error("HTTP request was not expected") })
        try {
            val manager = ModpackContentManager(
                versionsDirectory = root,
                transfer = VerifiedFileTransfer(httpClient),
                taskQueue = TaskManager(scope = backgroundScope)
            )

            val resourcePack = manager.list(modpackId, ModpackContentType.RESOURCE_PACK).getOrThrow().single()
            val shaderPack = manager.list(modpackId, ModpackContentType.SHADER_PACK).getOrThrow().single()

            assertEquals("暂无描述", resourcePack.description)
            assertNull(resourcePack.iconBytes)
            assertNull(shaderPack.description)
            assertNull(shaderPack.iconBytes)
        } finally {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun listsVisibleFilesAndDirectoriesOnly() = runTest {
        val root = Files.createTempDirectory("modpack-content")
        val modpackId = UUID.fromString("0190f3a0-7b2c-7000-8000-000000000020")
        val resourcepacks = root.resolve("$modpackId/resourcepacks").createDirectories()
        resourcepacks.resolve("Faithful.zip").writeText("zip")
        resourcepacks.resolve("Folder Pack").createDirectories().resolve("pack.mcmeta").writeText("meta")
        resourcepacks.resolve(".hidden.zip").writeText("hidden")
        resourcepacks.resolve("download.zip.part").writeText("partial")
        resourcepacks.resolve("notes.txt").writeText("notes")
        val httpClient = HttpClient(MockEngine { error("HTTP request was not expected") })
        try {
            val manager = ModpackContentManager(
                versionsDirectory = root,
                transfer = VerifiedFileTransfer(httpClient),
                taskQueue = TaskManager(scope = backgroundScope)
            )

            val entries = manager.list(modpackId, ModpackContentType.RESOURCE_PACK).getOrThrow()

            assertEquals(listOf("Faithful.zip", "Folder Pack"), entries.map { it.name })
            assertEquals(listOf(false, true), entries.map { it.isDirectory })
        } finally {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun returnsEmptyListWhenContentDirectoryDoesNotExist() = runTest {
        val root = Files.createTempDirectory("modpack-content-empty")
        val httpClient = HttpClient(MockEngine { error("HTTP request was not expected") })
        try {
            val manager = ModpackContentManager(
                versionsDirectory = root,
                transfer = VerifiedFileTransfer(httpClient),
                taskQueue = TaskManager(scope = backgroundScope)
            )

            val entries = manager.list(Uuid.generateV7().toJavaUuid(), ModpackContentType.SHADER_PACK).getOrThrow()

            assertEquals(emptyList(), entries)
        } finally {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun deletesDirectoryRecursively() = runTest {
        val root = Files.createTempDirectory("modpack-content-delete")
        val modpackId = Uuid.generateV7().toJavaUuid()
        val httpClient = HttpClient(MockEngine { error("HTTP request was not expected") })
        try {
            val manager = ModpackContentManager(
                versionsDirectory = root,
                transfer = VerifiedFileTransfer(httpClient),
                taskQueue = TaskManager(scope = backgroundScope)
            )
            val directory = manager.contentDirectory(modpackId, ModpackContentType.RESOURCE_PACK)
                .resolve("Folder Pack").createDirectories()
            directory.resolve("assets/file.txt").also { it.parent.createDirectories() }.writeText("data")

            manager.delete(modpackId, ModpackContentType.RESOURCE_PACK, "Folder Pack").getOrThrow()

            assertFalse(directory.exists())
        } finally {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun downloadsVerifiedFileAndSkipsMatchingExistingFile() = runTest {
        val root = Files.createTempDirectory("modpack-content-download")
        val modpackId = Uuid.generateV7().toJavaUuid()
        var requestCount = 0
        val httpClient = HttpClient(MockEngine {
            requestCount++
            respond(ByteReadChannel("data"), HttpStatusCode.OK)
        })
        val tasks = TaskManager(scope = backgroundScope)
        try {
            val manager = ModpackContentManager(root, VerifiedFileTransfer(httpClient), tasks)
            val download = ModpackContentDownload(
                fileName = "Faithful.zip",
                url = "https://example.test/Faithful.zip",
                size = 4,
                sha1 = "a17c9aaa61e80a1bf71d0d850af4e5baa9800bbd"
            )

            val first = manager.install(modpackId, ModpackContentType.RESOURCE_PACK, download).getOrThrow()
            awaitDone(tasks, first.runId)
            val second = manager.install(modpackId, ModpackContentType.RESOURCE_PACK, download).getOrThrow()
            awaitDone(tasks, second.runId)

            assertEquals("data", manager.contentDirectory(modpackId, ModpackContentType.RESOURCE_PACK)
                .resolve("Faithful.zip").readText())
            assertEquals(1, requestCount)
        } finally {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    private suspend fun awaitDone(tasks: TaskManager, runId: String) {
        tasks.entries.first { entries ->
            entries.firstOrNull { it.runId == runId }?.status?.isTerminal == true
        }
    }

    private companion object {
        val PNG_BYTES: ByteArray = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
        )
    }
}
