package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import calebxzau.craftrdi.client.task.TaskManager
import calebxzau.craftrdi.client.task.TaskStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

@OptIn(ExperimentalCoroutinesApi::class)
class ModpackInstallerValidationTest {
    @Test
    fun rejectsBlankName() = runTest {
        val installer = installer(FakeStore())

        val result = installer.install(request(name = "   "))

        assertTrue(result.isFailure)
    }

    @Test
    fun rejectsExistingNameIgnoringCase() = runTest {
        val existing = Modpack(
            id = Uuid.generateV7().toJavaUuid(),
            name = "RDI5",
            mcVer = McVersion.MC20,
            loader = ModLoader.forge
        )
        val installer = installer(FakeStore(existing))

        val result = installer.install(request(name = "rdi5"))

        assertTrue(result.isFailure)
    }

    @Test
    fun rejectsIconUrlThatDoesNotReturnImage() = runTest {
        val httpClient = HttpClient(MockEngine {
            respond(
                content = "not an image",
                status = HttpStatusCode.OK,
                headers = headersOf(HttpHeaders.ContentType, "text/plain")
            )
        })
        val installer = ModpackInstaller(FakeStore(), httpClient, Path.of("versions"))

        val result = installer.install(request(iconUrl = "https://example.com/icon"))

        assertTrue(result.isFailure)
        assertEquals("无效的图标：https://example.com/icon", result.exceptionOrNull()?.message)
        httpClient.close()
    }

    @Test
    fun copiesPackAndSavesDatabaseRecord() = runTest {
        val root = Files.createTempDirectory("modpack-install")
        val source = root.resolve("source").createDirectories()
        source.resolve("mods").createDirectories().resolve("example.jar").writeText("jar")
        source.resolve("config.txt").writeText("config")
        source.resolve("options.txt").writeText(
            "lang:en_us\r\ndarkMojangStudiosBackground:false\r\nmaxFps:60"
        )
        val targetRoot = root.resolve("versions").createDirectories()
        val store = FakeStore()
        val tasks = TaskManager(scope = backgroundScope)
        val id = UUID.fromString("0190f3a0-7b2c-7000-8000-000000000010")
        val httpClient = HttpClient(MockEngine { error("HTTP request was not expected") })
        try {
            val installer = ModpackInstaller(
                store = store,
                httpClient = httpClient,
                versionsDirectory = targetRoot,
                newId = { id },
                taskQueue = tasks
            )

            val runId = installer.install(request(versionDirectory = source)).getOrThrow()
            val status = awaitTerminalStatus(tasks, runId)

            assertEquals(TaskStatus.DONE, status)
            assertEquals("jar", targetRoot.resolve("$id/mods/example.jar").readText())
            assertEquals(
                "lang:zh_cn\r\ndarkMojangStudiosBackground:true\r\nmaxFps:60\r\nforceUnicodeFont:true",
                targetRoot.resolve("$id/options.txt").readText()
            )
            assertEquals(id, store.saved?.id)
        } finally {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun createsEmptyPackAndSavesDatabaseRecord() = runTest {
        val root = Files.createTempDirectory("modpack-install-empty")
        val targetRoot = root.resolve("versions").createDirectories()
        val store = FakeStore()
        val tasks = TaskManager(scope = backgroundScope)
        val id = UUID.fromString("0190f3a0-7b2c-7000-8000-000000000012")
        val httpClient = HttpClient(MockEngine { error("HTTP request was not expected") })
        try {
            val installer = ModpackInstaller(
                store = store,
                httpClient = httpClient,
                versionsDirectory = targetRoot,
                newId = { id },
                taskQueue = tasks
            )

            val runId = installer.install(request(source = ModpackInstallSource.Empty)).getOrThrow()
            val status = awaitTerminalStatus(tasks, runId)

            assertEquals(TaskStatus.DONE, status)
            assertTrue(Files.isDirectory(targetRoot.resolve("$id/mods")))
            assertEquals(
                "darkMojangStudiosBackground:true\nlang:zh_cn\nforceUnicodeFont:true",
                targetRoot.resolve("$id/options.txt").readText()
            )
            assertEquals(McVersion.MC20, store.saved?.mcVer)
            assertEquals(ModLoader.forge, store.saved?.loader)
        } finally {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun removesCopiedDirectoryWhenDatabaseSaveFails() = runTest {
        val root = Files.createTempDirectory("modpack-install")
        val source = root.resolve("source").createDirectories()
        source.resolve("mods").createDirectories().resolve("example.jar").writeText("jar")
        val targetRoot = root.resolve("versions").createDirectories()
        val store = FakeStore(failSave = true)
        val tasks = TaskManager(scope = backgroundScope)
        val id = UUID.fromString("0190f3a0-7b2c-7000-8000-000000000011")
        val httpClient = HttpClient(MockEngine { error("HTTP request was not expected") })
        try {
            val installer = ModpackInstaller(
                store = store,
                httpClient = httpClient,
                versionsDirectory = targetRoot,
                newId = { id },
                taskQueue = tasks
            )

            val runId = installer.install(request(versionDirectory = source)).getOrThrow()
            val status = awaitTerminalStatus(tasks, runId)

            assertEquals(TaskStatus.FAILED, status)
            assertFalse(targetRoot.resolve(id.toString()).exists())
            assertFalse(targetRoot.resolve("$id.installing").exists())
        } finally {
            httpClient.close()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun removesOnlyStaleInstallingDirectories() {
        val root = Files.createTempDirectory("modpack-install-cleanup")
        try {
            root.resolve("dead.installing").createDirectories().resolve("partial.txt").writeText("partial")
            root.resolve("keep").createDirectories().resolve("pack.txt").writeText("pack")

            ModpackInstaller.deleteStaleInstallDirectories(root)

            assertFalse(root.resolve("dead.installing").exists())
            assertTrue(root.resolve("keep").exists())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    private fun installer(store: ModpackStore) = ModpackInstaller(
        store = store,
        httpClient = HttpClient(MockEngine { error("HTTP request was not expected") }),
        versionsDirectory = Path.of("versions")
    )

    private suspend fun awaitTerminalStatus(tasks: TaskManager, runId: String): TaskStatus =
        tasks.entries.first { entries ->
            entries.firstOrNull { it.runId == runId }?.status?.isTerminal == true
        }.first { it.runId == runId }.status

    private fun request(
        name: String = "RDI5",
        iconUrl: String? = null,
        versionDirectory: Path = Path.of(".minecraft/versions/RDI5"),
        source: ModpackInstallSource = ModpackInstallSource.CopyFrom(versionDirectory)
    ) = ModpackInstallRequest(
        source = source,
        mcVersion = McVersion.MC20,
        loader = ModLoader.forge,
        name = name,
        comment = null,
        iconUrl = iconUrl
    )

    private class FakeStore(
        private val existing: Modpack? = null,
        private val failSave: Boolean = false
    ) : ModpackStore {
        var saved: Modpack? = null
            private set

        override fun observeAll() = flowOf(listOfNotNull(existing))
        override suspend fun list() = Result.success(listOfNotNull(existing))
        override suspend fun find(id: UUID) = Result.success(existing?.takeIf { it.id == id })
        override suspend fun findByName(name: String) =
            Result.success(existing?.takeIf { it.name.equals(name, ignoreCase = true) })

        override suspend fun save(modpack: Modpack): Result<Unit> {
            if (failSave) return Result.failure(IllegalStateException("database failed"))
            saved = modpack
            return Result.success(Unit)
        }
        override suspend fun delete(id: UUID) = Result.success(Unit)
    }
}
