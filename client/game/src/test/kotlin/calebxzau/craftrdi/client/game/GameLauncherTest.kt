package calebxzau.craftrdi.client.game

import calebxzau.craftrdi.shared.model.McVersion
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import java.nio.file.Files
import java.nio.file.Path
import java.util.Comparator

class GameLauncherTest {
    @Test
    fun createsLaunchPlanWithTokensRulesAndLoaderLibraryOverrides() {
        withTempInstall { root ->
            val installation = createInstalledGame(root)
            val request = GameLaunchRequest(
                mcVersion = McVersion.MC20,
                installation = installation,
                account = LaunchAccount(
                    username = "Caleb",
                    uuid = "12345678-1234-1234-1234-123456789abc",
                    accessToken = "token",
                    xuid = "xuid",
                    clientId = "client"
                ),
                platform = LaunchPlatform.WINDOWS_X64,
                osVersion = "10.0",
                windowSize = GameWindowSize(2560, 1440),
                quickPlay = QuickPlayOptions(singleplayer = "world-a")
            )

            val plan = GameLauncher().createLaunchPlan(request).getOrThrow()

            assertEquals("loader.Main", plan.mainClass)
            assertContains(plan.jvmArgs, "-Dwindows=true")
            assertTrue("-Dlinux=true" !in plan.jvmArgs)
            assertContains(plan.jvmArgs, "-Xmx8192M")
            assertContains(plan.gameArgs, "Caleb")
            assertContains(plan.gameArgs, "12345678123412341234123456789abc")
            assertContains(plan.gameArgs.zipWithNext(), "--width" to "2560")
            assertContains(plan.gameArgs.zipWithNext(), "--height" to "1440")
            assertContains(plan.gameArgs, "world-a")
            assertTrue(plan.classpath.any { it.endsWith("gson-2.11.0.jar") })
            assertTrue(plan.classpath.none { it.endsWith("gson-2.10.0.jar") })
            assertContains(
                plan.classpath,
                installation.minecraftDir.resolve("versions/1.20.1/1.20.1.jar")
            )
        }
    }

    @Test
    fun omitsInheritedBaseJarForBootstrapLauncher() {
        withTempInstall { root ->
            val installation = createInstalledGame(root)
            installation.minecraftDir
                .resolve("versions/1.20.1-forge-47.4.20/1.20.1-forge-47.4.20.json")
                .writeText(bootstrapLoaderManifestJson())

            val plan = GameLauncher().createLaunchPlan(
                GameLaunchRequest(
                    mcVersion = McVersion.MC20,
                    installation = installation,
                    account = LaunchAccount("Caleb", "uuid", "token"),
                    versionId = "modpack-instance"
                )
            ).getOrThrow()

            assertTrue(
                installation.minecraftDir.resolve("versions/1.20.1/1.20.1.jar") !in plan.classpath
            )
        }
    }

    @Test
    fun reportsMissingManifestAsStructuredLaunchError() {
        withTempInstall { root ->
            val installation = GameInstallation(
                minecraftDir = root.resolve("mc"),
                instanceDir = root.resolve("instance"),
                javaExecutable = root.resolve("java")
            )
            Files.writeString(installation.javaExecutable, "")

            val result = GameLauncher().createLaunchPlan(
                GameLaunchRequest(
                    mcVersion = McVersion.MC20,
                    installation = installation,
                    account = LaunchAccount("Caleb", "uuid", "token")
                )
            )

            val exception = assertIs<GameLaunchException>(result.exceptionOrNull())
            assertIs<GameLaunchError.MissingManifest>(exception.launchError)
        }
    }

    @Test
    fun appliesRulesForAllSupportedPlatforms() {
        withTempInstall { root ->
            val installation = createInstalledGame(root)
            val expectedArguments = mapOf(
                LaunchPlatform.WINDOWS_X64 to "-Dplatform=windows-x64",
                LaunchPlatform.WINDOWS_ARM64 to "-Dplatform=windows-arm64",
                LaunchPlatform.LINUX_X64 to "-Dplatform=linux-x64",
                LaunchPlatform.LINUX_ARM64 to "-Dplatform=linux-arm64",
                LaunchPlatform.MACOS_X64 to "-Dplatform=macos-x64",
                LaunchPlatform.MACOS_ARM64 to "-Dplatform=macos-arm64"
            )

            expectedArguments.forEach { (platform, expected) ->
                val plan = GameLauncher().createLaunchPlan(
                    GameLaunchRequest(
                        mcVersion = McVersion.MC20,
                        installation = installation,
                        account = LaunchAccount("Caleb", "uuid", "token"),
                        platform = platform,
                        osVersion = "1.0"
                    )
                ).getOrThrow()

                assertContains(plan.jvmArgs, expected)
            }
        }
    }

    @Test
    fun mergesAdditionalClasspathIntoTheSingleClasspathArgument() {
        withTempInstall { root ->
            val installation = createInstalledGame(root)
            val okhttp = root.resolve("okhttp-5.4.0.jar")
            Files.writeString(okhttp, "")

            val plan = GameLauncher().createLaunchPlan(
                GameLaunchRequest(
                    mcVersion = McVersion.MC20,
                    installation = installation,
                    account = LaunchAccount("Caleb", "uuid", "token"),
                    additionalClasspath = listOf(okhttp, okhttp),
                ),
            ).getOrThrow()

            assertEquals(1, plan.jvmArgs.count { it == "-cp" })
            assertEquals(1, plan.classpath.count { it.toAbsolutePath().normalize() == okhttp.toAbsolutePath().normalize() })
        }
    }

    private fun createInstalledGame(root: Path): GameInstallation {
        val minecraftDir = root.resolve("mc")
        val instanceDir = root.resolve("instance")
        val javaExecutable = root.resolve("java")
        val baseVersionDir = minecraftDir.resolve("versions/1.20.1")
        val loaderVersionDir = minecraftDir.resolve("versions/1.20.1-forge-47.4.20")
        val librariesDir = minecraftDir.resolve("libraries")

        Files.writeString(javaExecutable, "")
        instanceDir.resolve("natives").createDirectories()
        Files.writeString(instanceDir.resolve("natives/lwjgl.dll"), "")
        baseVersionDir.createDirectories()
        loaderVersionDir.createDirectories()
        librariesDir.resolve("example/base/1.0").createDirectories()
        librariesDir.resolve("com/google/code/gson/gson/2.11.0").createDirectories()
        Files.writeString(baseVersionDir.resolve("1.20.1.jar"), "")
        Files.writeString(librariesDir.resolve("example/base/1.0/base-1.0.jar"), "")
        Files.writeString(librariesDir.resolve("com/google/code/gson/gson/2.11.0/gson-2.11.0.jar"), "")
        baseVersionDir.resolve("1.20.1.json").writeText(baseManifestJson())
        loaderVersionDir.resolve("1.20.1-forge-47.4.20.json").writeText(loaderManifestJson())

        return GameInstallation(
            minecraftDir = minecraftDir,
            instanceDir = instanceDir,
            javaExecutable = javaExecutable
        )
    }

    private fun baseManifestJson(): String =
        """
        {
          "id": "1.20.1",
          "mainClass": "net.minecraft.client.main.Main",
          "assets": "5",
          "arguments": {
            "game": [
              "--username", "${'$'}{auth_player_name}",
              "--uuid", "${'$'}{auth_uuid}",
              "--accessToken", "${'$'}{auth_access_token}",
              "--clientId", "${'$'}{clientid}",
              "--xuid", "${'$'}{auth_xuid}",
              "--userType", "${'$'}{user_type}",
              "--version", "${'$'}{version_name}",
              "--gameDir", "${'$'}{game_directory}",
              "--assetsDir", "${'$'}{assets_root}",
              "--assetIndex", "${'$'}{assets_index_name}",
              {"rules": [{"action": "allow", "features": {"has_custom_resolution": true}}],
               "value": ["--width", "${'$'}{resolution_width}", "--height", "${'$'}{resolution_height}"]},
              {"rules": [{"action": "allow", "features": {"is_quick_play_singleplayer": true}}],
               "value": ["--quickPlaySingleplayer", "${'$'}{quickPlaySingleplayer}"]}
            ],
            "jvm": [
              {"rules": [{"action": "allow", "os": {"name": "windows"}}], "value": "-Dwindows=true"},
              {"rules": [{"action": "allow", "os": {"name": "linux"}}], "value": "-Dlinux=true"},
              {"rules": [{"action": "allow", "os": {"name": "windows", "arch": "amd64"}}], "value": "-Dplatform=windows-x64"},
              {"rules": [{"action": "allow", "os": {"name": "windows", "arch": "aarch64"}}], "value": "-Dplatform=windows-arm64"},
              {"rules": [{"action": "allow", "os": {"name": "linux", "arch": "amd64"}}], "value": "-Dplatform=linux-x64"},
              {"rules": [{"action": "allow", "os": {"name": "linux", "arch": "aarch64"}}], "value": "-Dplatform=linux-arm64"},
              {"rules": [{"action": "allow", "os": {"name": "osx", "arch": "x86_64"}}], "value": "-Dplatform=macos-x64"},
              {"rules": [{"action": "allow", "os": {"name": "osx", "arch": "aarch64"}}], "value": "-Dplatform=macos-arm64"},
              "-Djava.library.path=${'$'}{natives_directory}",
              "-cp",
              "${'$'}{classpath}"
            ]
          },
          "libraries": [
            {"name": "example:base:1.0", "downloads": {"artifact": {"path": "example/base/1.0/base-1.0.jar"}}},
            {"name": "com.google.code.gson:gson:2.10.0", "downloads": {"artifact": {"path": "com/google/code/gson/gson/2.10.0/gson-2.10.0.jar"}}}
          ]
        }
        """.trimIndent()

    private fun loaderManifestJson(): String =
        """
        {
          "id": "1.20.1-forge-47.4.20",
          "mainClass": "loader.Main",
          "inheritsFrom": "1.20.1",
          "jar": "1.20.1",
          "libraries": [
            {"name": "com.google.code.gson:gson:2.11.0", "downloads": {"artifact": {"path": "com/google/code/gson/gson/2.11.0/gson-2.11.0.jar"}}}
          ]
        }
        """.trimIndent()

    private fun bootstrapLoaderManifestJson(): String =
        """
        {
          "id": "1.20.1-forge-47.4.20",
          "mainClass": "cpw.mods.bootstraplauncher.BootstrapLauncher",
          "inheritsFrom": "1.20.1",
          "arguments": {
            "jvm": ["-p", "module-path", "--add-modules", "ALL-MODULE-PATH"]
          },
          "libraries": [
            {"name": "com.google.code.gson:gson:2.11.0", "downloads": {"artifact": {"path": "com/google/code/gson/gson/2.11.0/gson-2.11.0.jar"}}}
          ]
        }
        """.trimIndent()

    private fun withTempInstall(block: (Path) -> Unit) {
        val root = Files.createTempDirectory("craftrdi-game-test")
        try {
            block(root)
        } finally {
            Files.walk(root).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
            }
        }
    }
}
