package calebxzau.craftrdi.client.play

import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.download.calculateDigest
import calebxzau.craftrdi.client.task.Task
import calebxzau.craftrdi.client.task.TaskContext
import calebxzau.craftrdi.client.task.TaskManager
import calebxzau.craftrdi.shared.model.ModLoader
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LoaderRuntimeProvisionerTest {
    @Test
    fun createsRdi5ResourcesAndRunsHeadlessInstaller() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-provision")
        val loaderVersion = createInstaller(minecraftDir)
        val runner = WritingRunner(minecraftDir, loaderVersion.dirName)
        val provisioner = provisioner(minecraftDir, runner)

        val manifest = withTaskContext { context ->
            provisioner.ensureInstalled(loaderVersion, emptyList(), context) {}
        }

        assertEquals(loaderVersion.dirName, manifest.id)
        assertContains(Files.readString(minecraftDir.resolve("launcher_profiles.json")), "\"selectedProfile\": \"RDI\"")
        val bootstrapper = minecraftDir.resolve("forge-install-bootstrapper.jar")
        assertEquals(BOOTSTRAPPER_SHA1, bootstrapper.calculateDigest(DigestAlgorithm.SHA1))
        ZipFile(bootstrapper.toFile()).use { zip ->
            assertTrue(zip.getEntry("com/bangbang93/ForgeInstaller.class") != null)
        }
        assertEquals(
            buildHeadlessLoaderInstallerCommand(
                javaExecutable = Path.of("java"),
                bootstrapper = bootstrapper,
                installer = installerPath(minecraftDir, loaderVersion),
                minecraftDir = minecraftDir
            ),
            runner.command
        )
    }

    @Test
    fun preservesValidLauncherProfiles() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-profiles-valid")
        val customProfiles = """{"profiles":{"custom":{}},"selectedProfile":"custom"}"""
        Files.writeString(minecraftDir.resolve("launcher_profiles.json"), customProfiles)
        val loaderVersion = createInstaller(minecraftDir)
        val provisioner = provisioner(minecraftDir, WritingRunner(minecraftDir, loaderVersion.dirName))

        withTaskContext { context ->
            provisioner.ensureInstalled(loaderVersion, emptyList(), context) {}
        }

        assertEquals(customProfiles, Files.readString(minecraftDir.resolve("launcher_profiles.json")))
    }

    @Test
    fun replacesInvalidLauncherProfiles() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-profiles-invalid")
        Files.writeString(minecraftDir.resolve("launcher_profiles.json"), "not json")
        val loaderVersion = createInstaller(minecraftDir)
        val provisioner = provisioner(minecraftDir, WritingRunner(minecraftDir, loaderVersion.dirName))

        withTaskContext { context ->
            provisioner.ensureInstalled(loaderVersion, emptyList(), context) {}
        }

        assertContains(Files.readString(minecraftDir.resolve("launcher_profiles.json")), "\"selectedProfile\": \"RDI\"")
    }

    @Test
    fun copiesValidLocalManifestWithoutRunningInstaller() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-local-target")
        val localRoot = Files.createTempDirectory("loader-local-source")
        val loaderVersion = ModLoader.Version(
            loader = ModLoader.forge,
            dirName = "1.20.1-forge-local",
            installerUrl = "https://example.invalid/installer.jar",
            installerSha1 = "unused"
        )
        val localManifest = localRoot.resolve(
            "versions/${loaderVersion.dirName}/${loaderVersion.dirName}.json"
        )
        Files.createDirectories(localManifest.parent)
        Files.writeString(localManifest, validManifest(loaderVersion.dirName))
        val provisioner = provisioner(minecraftDir, FailRunner)

        val manifest = withTaskContext { context ->
            provisioner.ensureInstalled(loaderVersion, listOf(localRoot), context) {}
        }

        assertEquals(loaderVersion.dirName, manifest.id)
        assertTrue(Files.isRegularFile(minecraftDir.resolve(
            "versions/${loaderVersion.dirName}/${loaderVersion.dirName}.json"
        )))
        assertTrue(Files.notExists(minecraftDir.resolve("launcher_profiles.json")))
    }

    @Test
    fun rejectsSuccessfulProcessWithoutLoaderManifest() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-no-manifest")
        val loaderVersion = createInstaller(minecraftDir)
        val provisioner = provisioner(minecraftDir, NoOpRunner)

        val error = assertFailsWith<IllegalStateException> {
            withTaskContext { context ->
                provisioner.ensureInstalled(loaderVersion, emptyList(), context) {}
            }
        }

        assertContains(error.message.orEmpty(), "仍缺少有效manifest")
    }

    @Test
    fun commandUsesPlatformClasspathSeparator() {
        val command = buildHeadlessLoaderInstallerCommand(
            javaExecutable = Path.of("java"),
            bootstrapper = Path.of("bootstrapper.jar"),
            installer = Path.of("installer.jar"),
            minecraftDir = Path.of("mc")
        )

        assertEquals("com.bangbang93.ForgeInstaller", command[3])
        assertTrue(command[2].contains(File.pathSeparator))
    }

    @Test
    fun runnerRejectsNonZeroExitCode() {
        val process = FakeProcess(exitCode = 7, aliveInitially = false, output = "failed\n")
        val runner = HeadlessLoaderInstallerRunner { _, _ -> process }

        val error = assertFailsWith<IllegalStateException> {
            runner.run(listOf("java"), Path.of("."), {}, {})
        }

        assertContains(error.message.orEmpty(), "退出代码7")
    }

    @Test
    fun runnerStopsProcessWhenCancelled() {
        val process = FakeProcess(exitCode = 0, aliveInitially = true)
        val runner = HeadlessLoaderInstallerRunner { _, _ -> process }

        assertFailsWith<TestCancellation> {
            runner.run(listOf("java"), Path.of("."), { throw TestCancellation() }, {})
        }

        assertTrue(process.destroyed)
    }

    private fun provisioner(minecraftDir: Path, runner: LoaderInstallerRunner) = LoaderRuntimeProvisioner(
        minecraftDir = minecraftDir,
        javaExecutable = Path.of("java"),
        transfer = VerifiedFileTransfer(HttpClient(MockEngine { error("network not expected") })),
        preferMirror = { true },
        runner = runner
    )

    private fun createInstaller(minecraftDir: Path): ModLoader.Version {
        val dirName = "1.20.1-forge-test"
        val installer = minecraftDir.resolve("installers/$dirName-installer.jar")
        Files.createDirectories(installer.parent)
        ZipOutputStream(Files.newOutputStream(installer)).use { zip ->
            zip.putNextEntry(ZipEntry("install_profile.json"))
            zip.write("{}".toByteArray())
            zip.closeEntry()
        }
        return ModLoader.Version(
            loader = ModLoader.forge,
            dirName = dirName,
            installerUrl = "https://example.invalid/installer.jar",
            installerSha1 = installer.calculateDigest(DigestAlgorithm.SHA1)
        )
    }

    private fun installerPath(minecraftDir: Path, loaderVersion: ModLoader.Version): Path =
        minecraftDir.resolve("installers/${loaderVersion.dirName}-installer.jar")

    private suspend fun <T> withTaskContext(block: suspend (TaskContext) -> T): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val result = CompletableDeferred<Result<T>>()
        val manager = TaskManager(scope = scope)
        manager.submit(Task.Leaf("test") { context ->
            try {
                result.complete(Result.success(block(context)))
            } catch (error: Throwable) {
                result.complete(Result.failure(error))
                throw error
            }
        })
        return try {
            result.await().getOrThrow()
        } finally {
            scope.cancel()
        }
    }

    private class WritingRunner(
        private val minecraftDir: Path,
        private val loaderId: String
    ) : LoaderInstallerRunner {
        var command: List<String> = emptyList()

        override fun run(
            command: List<String>,
            workingDirectory: Path,
            checkCancelled: () -> Unit,
            log: (String) -> Unit
        ) {
            checkCancelled()
            this.command = command
            val manifest = minecraftDir.resolve("versions/$loaderId/$loaderId.json")
            Files.createDirectories(manifest.parent)
            Files.writeString(manifest, validManifest(loaderId))
        }
    }

    private object NoOpRunner : LoaderInstallerRunner {
        override fun run(
            command: List<String>,
            workingDirectory: Path,
            checkCancelled: () -> Unit,
            log: (String) -> Unit
        ) = Unit
    }

    private object FailRunner : LoaderInstallerRunner {
        override fun run(
            command: List<String>,
            workingDirectory: Path,
            checkCancelled: () -> Unit,
            log: (String) -> Unit
        ) = error("installer must not run")
    }

    private class FakeProcess(
        private val exitCode: Int,
        aliveInitially: Boolean,
        private val output: String = ""
    ) : Process() {
        private var alive = aliveInitially
        var destroyed = false

        override fun getOutputStream() = ByteArrayOutputStream()
        override fun getInputStream() = ByteArrayInputStream(output.toByteArray())
        override fun getErrorStream() = ByteArrayInputStream(ByteArray(0))
        override fun waitFor(): Int {
            alive = false
            return exitCode
        }

        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            alive = false
            return true
        }

        override fun exitValue(): Int {
            if (alive) throw IllegalThreadStateException()
            return exitCode
        }

        override fun destroy() {
            destroyed = true
            alive = false
        }

        override fun destroyForcibly(): Process {
            destroy()
            return this
        }

        override fun isAlive(): Boolean = alive
    }

    private companion object {
        const val BOOTSTRAPPER_SHA1 = "c69ec5c52aa0fa63efd74f593e2f26fc7b78909d"

        fun validManifest(id: String) = """
            {
              "id": "$id",
              "mainClass": "cpw.mods.bootstraplauncher.BootstrapLauncher",
              "libraries": [{"name": "example:loader:1.0"}]
            }
        """.trimIndent()
    }
}

private class TestCancellation : RuntimeException()
