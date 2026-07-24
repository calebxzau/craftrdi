package calebxzau.craftrdi.client.game

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okio.Buffer
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path

object GameBridgeRuntimeClasspath {
    fun resolve(includeKotlinRuntime: Boolean): List<Path> = buildList {
        add("OkHttp" to OkHttpClient::class.java)
        add("Okio" to Buffer::class.java)
        if (includeKotlinRuntime) {
            add("Kotlin stdlib" to Unit::class.java)
            add("Kotlin coroutines" to MutableStateFlow::class.java)
            add("Kotlin serialization core" to KSerializer::class.java)
            add("Kotlin serialization JSON" to Json::class.java)
        }
    }.map { (dependency, type) ->
        val location = runCatching {
            type.protectionDomain.codeSource?.location
        }.getOrNull()
        val path = location?.let { source ->
            runCatching { Path.of(URI(source.toString())).toAbsolutePath().normalize() }.getOrNull()
        }
        if (path == null || !Files.isRegularFile(path) || !path.fileName.toString().endsWith(".jar", ignoreCase = true)) {
            throw GameLaunchException(
                GameLaunchError.MissingGameBridgeDependency(
                    dependency = dependency,
                    location = location?.toString(),
                ),
            )
        }
        path
    }.distinct()
}
