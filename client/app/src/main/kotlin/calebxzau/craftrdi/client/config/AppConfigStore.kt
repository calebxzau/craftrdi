package calebxzau.craftrdi.client.config

import calebxzau.craftrdi.client.filesystem.AppDirectories
import net.peanuuutz.tomlkt.Toml
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

object AppConfigStore {
    private val file = AppConfigFile(AppDirectories.configFile)

    fun loadOrCreate(): AppConfig = file.loadOrCreate()

    fun save(config: AppConfig) = file.save(config)
}

internal class AppConfigFile(
    private val path: Path,
) {
    private val toml = Toml {
        ignoreUnknownKeys = true
    }

    fun loadOrCreate(): AppConfig {
        if (!Files.exists(path)) {
            return AppConfig().also(::save)
        }
        return toml.decodeFromString(AppConfig.serializer(), Files.readString(path))
    }

    fun save(config: AppConfig) {
        val temporary = path.resolveSibling("${path.fileName}.tmp")
        Files.writeString(temporary, toml.encodeToString(AppConfig.serializer(), config))

        try {
            Files.move(
                temporary,
                path,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

fun interface AppConfigWriter {
    fun save(config: AppConfig)
}

class AppConfigRepository(
    initialConfig: AppConfig,
    private val writer: AppConfigWriter = AppConfigWriter(AppConfigStore::save),
) {
    @Volatile
    private var currentConfig = initialConfig

    fun current(): AppConfig = currentConfig

    fun save(config: AppConfig): Result<Unit> = synchronized(this) {
        runCatching {
            writer.save(config)
            currentConfig = config
        }
    }
}
