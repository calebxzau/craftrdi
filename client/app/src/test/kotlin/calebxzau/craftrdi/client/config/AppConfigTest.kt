package calebxzau.craftrdi.client.config

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class AppConfigTest {
    @Test
    fun defaultsToSystemProxyAndEnabledMirrors() {
        val config = AppConfig()

        assertEquals(3, config.schemaVersion)
        assertEquals(0, config.game.maxMemoryMb)
        assertEquals(true, config.network.preferMcMirror)
        assertEquals(true, config.network.preferModMirror)
        assertEquals(ProxyMode.SYSTEM, config.network.proxy.mode)
        assertEquals("127.0.0.1", config.network.proxy.host)
        assertEquals(10808, config.network.proxy.port)
    }

    @Test
    fun roundTripsNetworkConfigThroughToml() {
        val directory = Files.createTempDirectory("craftrdi-config-test")
        try {
            val file = AppConfigFile(directory.resolve("config.toml"))
            val expected = AppConfig(
                game = GameConfig(maxMemoryMb = 24576),
                network = NetworkConfig(
                    preferMcMirror = false,
                    preferModMirror = true,
                    proxy = ProxyConfig(
                        mode = ProxyMode.CUSTOM,
                        host = "proxy.example.com",
                        port = 3128,
                        username = "player",
                        password = "secret",
                    ),
                )
            )

            file.save(expected)

            assertEquals(expected, file.loadOrCreate())
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun oldConfigWithoutNetworkSectionUsesNewDefaults() {
        val directory = Files.createTempDirectory("craftrdi-old-config-test")
        try {
            val path = directory.resolve("config.toml")
            Files.writeString(path, "schemaVersion = 1\n")

            val config = AppConfigFile(path).loadOrCreate()

            assertEquals(1, config.schemaVersion)
            assertEquals(NetworkConfig(), config.network)
            assertEquals(GameConfig(), config.game)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
