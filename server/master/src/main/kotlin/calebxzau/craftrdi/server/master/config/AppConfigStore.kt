package calebxzau.craftrdi.server.master.config

import net.peanuuutz.tomlkt.Toml
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

object AppConfigStore {
    private val configPath = Path.of(System.getProperty("user.dir"), "config.toml")
    private val toml = Toml {
        ignoreUnknownKeys = true
    }

    fun loadOrCreate(): AppConfig {
        if (!Files.exists(configPath)) {
            return AppConfig().also(::save)
        }
        return toml.decodeFromString(AppConfig.serializer(), Files.readString(configPath))
    }

    private fun save(config: AppConfig) {
        val temporary = configPath.resolveSibling("${configPath.fileName}.tmp")
        Files.writeString(temporary, toml.encodeToString(AppConfig.serializer(), config))

        try {
            Files.move(
                temporary,
                configPath,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, configPath, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
