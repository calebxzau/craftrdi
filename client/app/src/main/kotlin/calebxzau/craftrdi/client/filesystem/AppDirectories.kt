package calebxzau.craftrdi.client.filesystem

import java.nio.file.Files
import java.nio.file.Path

object AppDirectories {
    private const val APP_DIR_NAME = "craftrdi"

    val workingDir: Path = Path.of(System.getProperty("user.dir"))
    val configFile: Path = workingDir.resolve("config.toml")
    val databaseFile: Path = workingDir.resolve("data.db")
    val userDataDir: Path = resolveUserDataDir()
    val downloadsDir: Path = Path.of(System.getProperty("user.home")).resolve("Downloads")
    val minecraftDir: Path = workingDir.resolve("mc")
    val versionsDir: Path = minecraftDir.resolve("versions")
    val librariesDir: Path = minecraftDir.resolve("libraries")
    val assetsDir: Path = minecraftDir.resolve("assets")
    val assetIndexesDir: Path = assetsDir.resolve("indexes")
    val assetObjectsDir: Path = assetsDir.resolve("objects")
    val httpCacheDir: Path = userDataDir.resolve("cache").resolve("http")
    val logDir: Path = userDataDir.resolve("logs")

    fun createRequiredDirectories() {
        Files.createDirectories(versionsDir)
        Files.createDirectories(librariesDir)
        Files.createDirectories(assetIndexesDir)
        Files.createDirectories(assetObjectsDir)
        Files.createDirectories(httpCacheDir)
        Files.createDirectories(logDir)
    }

    private fun resolveUserDataDir(): Path {
        val osName = System.getProperty("os.name").lowercase()
        val userHome = Path.of(System.getProperty("user.home"))

        return when {
            osName.contains("win") -> {
                val localAppData = System.getenv("LOCALAPPDATA")
                if (localAppData.isNullOrBlank()) {
                    userHome.resolve("AppData").resolve("Local").resolve(APP_DIR_NAME)
                } else {
                    Path.of(localAppData).resolve(APP_DIR_NAME)
                }
            }

            osName.contains("mac") -> {
                userHome.resolve("Library").resolve("Application Support").resolve(APP_DIR_NAME)
            }

            else -> {
                val xdgDataHome = System.getenv("XDG_DATA_HOME")
                if (xdgDataHome.isNullOrBlank()) {
                    userHome.resolve(".local").resolve("share").resolve(APP_DIR_NAME)
                } else {
                    Path.of(xdgDataHome).resolve(APP_DIR_NAME)
                }
            }
        }
    }
}
