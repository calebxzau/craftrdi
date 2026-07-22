package calebxzau.craftrdi.client.play

import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.download.calculateDigest
import calebxzau.craftrdi.client.game.MojangDownloadArtifact
import calebxzau.craftrdi.client.task.Task
import calebxzau.craftrdi.client.task.TaskContext
import calebxzau.craftrdi.client.task.TaskManager
import calebxzau.craftrdi.shared.model.ModLoader
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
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
import java.security.MessageDigest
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
        val loaderVersion = createInstaller(minecraftDir, dirName = "1.20.1-forge-local")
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
    fun rerunsInstallerWhenManifestExistsButGeneratedFilesAreMissing() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-generated-missing")
        val fixture = generatedFilesFixture()
        val loaderVersion = createInstaller(minecraftDir, fixture.profile)
        writeManifest(minecraftDir, loaderVersion.dirName)
        val runner = WritingRunner(minecraftDir, loaderVersion.dirName, fixture.files)
        val provisioner = provisioner(minecraftDir, runner)

        withTaskContext { context ->
            provisioner.ensureInstalled(loaderVersion, emptyList(), context) {}
        }

        assertEquals(1, runner.runCount)
        fixture.files.forEach { (path, bytes) ->
            assertTrue(Files.readAllBytes(minecraftDir.resolve(path)).contentEquals(bytes))
        }
    }

    @Test
    fun keepsCompleteGeneratedFilesWithoutRunningInstaller() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-generated-complete")
        val fixture = generatedFilesFixture()
        val loaderVersion = createInstaller(minecraftDir, fixture.profile)
        writeManifest(minecraftDir, loaderVersion.dirName)
        writeFiles(minecraftDir, fixture.files)
        val provisioner = provisioner(minecraftDir, FailRunner)

        withTaskContext { context ->
            provisioner.ensureInstalled(loaderVersion, emptyList(), context) {}
        }
    }

    @Test
    fun copiesGeneratedFilesFromLocalInstallationBeforeRunningInstaller() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-generated-target")
        val localRoot = Files.createTempDirectory("loader-generated-source")
        val fixture = generatedFilesFixture()
        val loaderVersion = createInstaller(minecraftDir, fixture.profile)
        writeManifest(minecraftDir, loaderVersion.dirName)
        writeFiles(localRoot, fixture.files)
        val provisioner = provisioner(minecraftDir, FailRunner)

        withTaskContext { context ->
            provisioner.ensureInstalled(loaderVersion, listOf(localRoot), context) {}
        }

        fixture.files.forEach { (path, bytes) ->
            assertTrue(Files.readAllBytes(minecraftDir.resolve(path)).contentEquals(bytes))
        }
    }

    @Test
    fun repairsInstallProfileLibrariesBeforeReturningExistingManifest() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-profile-library-target")
        val localRoot = Files.createTempDirectory("loader-profile-library-source")
        val libraryPath = Path.of(
            "libraries/net/minecraftforge/fmlcore/test/fmlcore-test.jar"
        )
        val library = zipBytes("fmlcore.txt", "fmlcore")
        val profile = """
            {
              "data": {},
              "libraries": [{
                "name": "net.minecraftforge:fmlcore:test",
                "downloads": {"artifact": {
                  "path": "net/minecraftforge/fmlcore/test/fmlcore-test.jar",
                  "url": "https://example.invalid/fmlcore-test.jar",
                  "sha1": "${sha1(library)}",
                  "size": ${library.size}
                }}
              }]
            }
        """.trimIndent()
        val loaderVersion = createInstaller(minecraftDir, profile)
        writeManifest(minecraftDir, loaderVersion.dirName)
        writeFiles(localRoot, mapOf(libraryPath to library))
        val provisioner = provisioner(minecraftDir, FailRunner)

        withTaskContext { context ->
            provisioner.ensureInstalled(loaderVersion, listOf(localRoot), context) {}
        }

        assertTrue(Files.readAllBytes(minecraftDir.resolve(libraryPath)).contentEquals(library))
    }

    @Test
    fun downloadsMojangClientMappingsBeforeRunningInstaller() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-client-mappings")
        val mappings = "client mappings".toByteArray()
        val mappingsPath = Path.of(
            "libraries/net/minecraft/client/1.21.1-20240808.144430/" +
                "client-1.21.1-20240808.144430-mappings.txt"
        )
        val profile = """
            {
              "data": {
                "MOJMAPS": {
                  "client": "[net.minecraft:client:1.21.1-20240808.144430:mappings@txt]"
                }
              }
            }
        """.trimIndent()
        val loaderVersion = createInstaller(minecraftDir, profile, "neoforge-21.1.233")
        val transfer = VerifiedFileTransfer(HttpClient(MockEngine {
            respond(mappings)
        }))
        val runner = object : LoaderInstallerRunner {
            override fun run(
                command: List<String>,
                workingDirectory: Path,
                checkCancelled: () -> Unit,
                log: (String) -> Unit
            ) {
                assertTrue(Files.readAllBytes(minecraftDir.resolve(mappingsPath)).contentEquals(mappings))
                writeManifest(minecraftDir, loaderVersion.dirName)
            }
        }
        val provisioner = provisioner(minecraftDir, runner, transfer)

        withTaskContext { context ->
            provisioner.ensureInstalled(
                loaderVersion = loaderVersion,
                localRoots = emptyList(),
                clientMappings = MojangDownloadArtifact(
                    sha1 = sha1(mappings),
                    size = mappings.size.toLong(),
                    url = "https://piston-data.mojang.com/client.txt"
                ),
                context = context,
                log = {}
            )
        }
    }

    @Test
    fun rerunsInstallerWhenGeneratedFileHashDoesNotMatch() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-generated-corrupt")
        val fixture = generatedFilesFixture()
        val loaderVersion = createInstaller(minecraftDir, fixture.profile)
        writeManifest(minecraftDir, loaderVersion.dirName)
        writeFiles(minecraftDir, fixture.files)
        Files.write(minecraftDir.resolve(fixture.extraPath), zipBytes("wrong.txt", "wrong"))
        val runner = WritingRunner(minecraftDir, loaderVersion.dirName, fixture.files)
        val provisioner = provisioner(minecraftDir, runner)

        withTaskContext { context ->
            provisioner.ensureInstalled(loaderVersion, emptyList(), context) {}
        }

        assertEquals(1, runner.runCount)
        assertEquals(
            sha1(fixture.files.getValue(fixture.extraPath)),
            minecraftDir.resolve(fixture.extraPath).calculateDigest(DigestAlgorithm.SHA1)
        )
    }

    @Test
    fun rejectsInstallerThatLeavesGeneratedFilesMissing() = runTest {
        val minecraftDir = Files.createTempDirectory("loader-generated-still-missing")
        val fixture = generatedFilesFixture()
        val loaderVersion = createInstaller(minecraftDir, fixture.profile)
        writeManifest(minecraftDir, loaderVersion.dirName)
        val provisioner = provisioner(minecraftDir, WritingRunner(minecraftDir, loaderVersion.dirName))

        val error = assertFailsWith<IllegalStateException> {
            withTaskContext { context ->
                provisioner.ensureInstalled(loaderVersion, emptyList(), context) {}
            }
        }

        assertContains(error.message.orEmpty(), "Loader安装后生成文件校验失败")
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

    private fun provisioner(
        minecraftDir: Path,
        runner: LoaderInstallerRunner,
        transfer: VerifiedFileTransfer = VerifiedFileTransfer(
            HttpClient(MockEngine { error("network not expected") })
        )
    ) = LoaderRuntimeProvisioner(
        minecraftDir = minecraftDir,
        javaExecutable = Path.of("java"),
        transfer = transfer,
        preferMirror = { true },
        runner = runner
    )

    private fun createInstaller(
        minecraftDir: Path,
        installProfile: String = "{}",
        dirName: String = "1.20.1-forge-test"
    ): ModLoader.Version {
        val installer = minecraftDir.resolve("installers/$dirName-installer.jar")
        Files.createDirectories(installer.parent)
        ZipOutputStream(Files.newOutputStream(installer)).use { zip ->
            zip.putNextEntry(ZipEntry("install_profile.json"))
            zip.write(installProfile.toByteArray())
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

    private fun writeManifest(minecraftDir: Path, loaderId: String) {
        val manifest = minecraftDir.resolve("versions/$loaderId/$loaderId.json")
        Files.createDirectories(manifest.parent)
        Files.writeString(manifest, validManifest(loaderId))
    }

    private fun writeFiles(root: Path, files: Map<Path, ByteArray>) {
        files.forEach { (path, bytes) ->
            val target = root.resolve(path)
            Files.createDirectories(target.parent)
            Files.write(target, bytes)
        }
    }

    private fun generatedFilesFixture(): GeneratedFilesFixture {
        val extraPath = Path.of("libraries/net/minecraft/client/test/client-test-extra.jar")
        val srgPath = Path.of("libraries/net/minecraft/client/test/client-test-srg.jar")
        val patchedPath = Path.of("libraries/net/minecraftforge/forge/test/forge-test-client.jar")
        val extra = zipBytes("extra.txt", "extra")
        val srg = zipBytes("srg.txt", "srg")
        val patched = zipBytes("patched.txt", "patched")
        val profile = """
            {
              "data": {
                "MC_EXTRA": {"client": "[net.minecraft:client:test:extra]"},
                "MC_EXTRA_SHA": {"client": "'${sha1(extra)}'"},
                "MC_SRG": {"client": "[net.minecraft:client:test:srg]"},
                "PATCHED": {"client": "[net.minecraftforge:forge:test:client]"},
                "PATCHED_SHA": {"client": "'${sha1(patched)}'"}
              }
            }
        """.trimIndent()
        return GeneratedFilesFixture(
            profile = profile,
            files = mapOf(extraPath to extra, srgPath to srg, patchedPath to patched),
            extraPath = extraPath
        )
    }

    private fun zipBytes(name: String, content: String): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray())
            zip.closeEntry()
        }
        return output.toByteArray()
    }

    private fun sha1(bytes: ByteArray): String = MessageDigest.getInstance("SHA-1")
        .digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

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
        private val loaderId: String,
        private val generatedFiles: Map<Path, ByteArray> = emptyMap()
    ) : LoaderInstallerRunner {
        var command: List<String> = emptyList()
        var runCount = 0

        override fun run(
            command: List<String>,
            workingDirectory: Path,
            checkCancelled: () -> Unit,
            log: (String) -> Unit
        ) {
            checkCancelled()
            this.command = command
            runCount++
            val manifest = minecraftDir.resolve("versions/$loaderId/$loaderId.json")
            Files.createDirectories(manifest.parent)
            Files.writeString(manifest, validManifest(loaderId))
            generatedFiles.forEach { (path, bytes) ->
                val target = minecraftDir.resolve(path)
                Files.createDirectories(target.parent)
                Files.write(target, bytes)
            }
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

    private data class GeneratedFilesFixture(
        val profile: String,
        val files: Map<Path, ByteArray>,
        val extraPath: Path
    )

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
