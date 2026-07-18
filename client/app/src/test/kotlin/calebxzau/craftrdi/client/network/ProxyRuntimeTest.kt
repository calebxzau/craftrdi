package calebxzau.craftrdi.client.network

import calebxzau.craftrdi.client.config.ProxyConfig
import calebxzau.craftrdi.client.config.ProxyMode
import okhttp3.Credentials
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class ProxyRuntimeTest {
    @Test
    fun systemModeDelegatesToSystemSelector() {
        val expected = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("system.proxy", 8080))
        val selector = DynamicProxySelector(
            config = { ProxyConfig(mode = ProxyMode.SYSTEM) },
            systemProxySelector = FixedProxySelector(expected),
        )

        assertEquals(listOf(expected), selector.select(URI("https://example.com")))
    }

    @Test
    fun noneModeConnectsDirectly() {
        val selector = DynamicProxySelector(
            config = { ProxyConfig(mode = ProxyMode.NONE) },
            systemProxySelector = FixedProxySelector(
                Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("system.proxy", 8080))
            ),
        )

        assertEquals(listOf(Proxy.NO_PROXY), selector.select(URI("https://example.com")))
    }

    @Test
    fun customModeUsesConfiguredHttpProxy() {
        val selector = DynamicProxySelector(
            config = {
                ProxyConfig(
                    mode = ProxyMode.CUSTOM,
                    host = "custom.proxy",
                    port = 3128,
                )
            },
            systemProxySelector = null,
        )

        val proxy = selector.select(URI("https://example.com")).single()
        val address = assertIs<InetSocketAddress>(proxy.address())
        assertEquals(Proxy.Type.HTTP, proxy.type())
        assertEquals("custom.proxy", address.hostString)
        assertEquals(3128, address.port)
    }

    @Test
    fun loopbackTargetsAlwaysConnectDirectly() {
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("system.proxy", 8080))
        val selector = DynamicProxySelector(
            config = { ProxyConfig(mode = ProxyMode.SYSTEM) },
            systemProxySelector = FixedProxySelector(proxy),
        )

        listOf(
            "http://localhost:65100",
            "http://127.0.0.2:65100",
            "http://[::1]:65100",
        ).forEach { url ->
            assertEquals(listOf(Proxy.NO_PROXY), selector.select(URI(url)))
        }
    }

    @Test
    fun customCredentialsCreateBasicProxyAuthorization() {
        val config = ProxyConfig(
            mode = ProxyMode.CUSTOM,
            username = " player ",
            password = "secret",
        )

        assertEquals(Credentials.basic("player", "secret"), config.proxyAuthorization())
        assertNull(config.copy(username = " ").proxyAuthorization())
    }

    @Test
    fun retainedCredentialsAreIgnoredOutsideCustomMode() {
        val config = ProxyConfig(
            mode = ProxyMode.SYSTEM,
            username = "player",
            password = "secret",
        )

        assertNull(config.proxyAuthorization())
    }

    private class FixedProxySelector(
        private val proxy: Proxy,
    ) : ProxySelector() {
        override fun select(uri: URI): List<Proxy> = listOf(proxy)

        override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) = Unit
    }
}
