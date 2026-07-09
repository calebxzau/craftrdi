package calebxzau.craftrdi.client.config

import calebxzau.craftrdi.client.filesystem.AppDirectories
import net.peanuuutz.tomlkt.Toml
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object AppConfigStore {
    private val toml = Toml {
        ignoreUnknownKeys = true
    }

    fun loadOrCreate(): AppConfig {
        val path = AppDirectories.configFile
        if (!Files.exists(path)) {
            return AppConfig().also(::save)
        }
        return toml.decodeFromString(AppConfig.serializer(), Files.readString(path))
    }

    fun save(config: AppConfig) {
        val target = AppDirectories.configFile
        val temporary = target.resolveSibling("${target.fileName}.tmp")
        Files.writeString(temporary, toml.encodeToString(AppConfig.serializer(), config))

        try {
            Files.move(
                temporary,
                target,
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

