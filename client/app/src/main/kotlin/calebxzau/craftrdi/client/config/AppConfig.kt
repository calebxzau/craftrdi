package calebxzau.craftrdi.client.config

import kotlinx.serialization.Serializable

@Serializable
data class AppConfig(
    val schemaVersion: Int = 3,
    val network: NetworkConfig = NetworkConfig(),
    val game: GameConfig = GameConfig(),
)

@Serializable
data class GameConfig(
    val maxMemoryMb: Int = 0,
)

@Serializable
data class NetworkConfig(
    val preferMcMirror: Boolean = true,
    val preferModMirror: Boolean = true,
    val proxy: ProxyConfig = ProxyConfig(),
)

@Serializable
data class ProxyConfig(
    val mode: ProxyMode = ProxyMode.SYSTEM,
    val host: String = "127.0.0.1",
    val port: Int = 10808,
    val username: String = "",
    val password: String = "",
)

@Serializable
enum class ProxyMode {
    SYSTEM,
    NONE,
    CUSTOM,
}
