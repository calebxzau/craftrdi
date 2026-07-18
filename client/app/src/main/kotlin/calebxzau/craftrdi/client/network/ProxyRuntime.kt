package calebxzau.craftrdi.client.network

import calebxzau.craftrdi.client.config.ProxyConfig
import calebxzau.craftrdi.client.config.ProxyMode
import okhttp3.Credentials
import okhttp3.Response
import java.io.IOException
import java.net.Authenticator
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

fun interface ProxySettingsRuntime {
    fun update(config: ProxyConfig)
}

class ProxyRuntime(initialConfig: ProxyConfig) : ProxySettingsRuntime {
    @Volatile
    private var currentConfig = initialConfig

    private val systemProxySelector: ProxySelector?
    private val originalAuthenticator: Authenticator?
    val proxySelector: ProxySelector
    val okHttpAuthenticator = okhttp3.Authenticator { _, response -> authenticate(response) }

    init {
        System.setProperty("java.net.useSystemProxies", "true")
        systemProxySelector = ProxySelector.getDefault()
        originalAuthenticator = Authenticator.getDefault()
        proxySelector = DynamicProxySelector(::current, systemProxySelector)
        ProxySelector.setDefault(proxySelector)
        applyJavaAuthenticator(initialConfig)
    }

    override fun update(config: ProxyConfig) {
        currentConfig = config
        applyJavaAuthenticator(config)
    }

    internal fun current(): ProxyConfig = currentConfig

    private fun authenticate(response: Response): okhttp3.Request? {
        val authorization = currentConfig.proxyAuthorization() ?: return null
        if (response.request.header(PROXY_AUTHORIZATION) != null) return null
        return response.request.newBuilder()
            .header(PROXY_AUTHORIZATION, authorization)
            .build()
    }

    private fun applyJavaAuthenticator(config: ProxyConfig) {
        if (config.mode == ProxyMode.CUSTOM && config.username.isNotBlank()) {
            Authenticator.setDefault(DynamicJavaProxyAuthenticator(::current))
        } else {
            Authenticator.setDefault(originalAuthenticator)
        }
    }

    private companion object {
        const val PROXY_AUTHORIZATION = "Proxy-Authorization"
    }
}

internal class DynamicProxySelector(
    private val config: () -> ProxyConfig,
    private val systemProxySelector: ProxySelector?,
) : ProxySelector() {
    override fun select(uri: URI): List<Proxy> {
        if (uri.isLoopbackTarget()) return directConnection

        val current = config()
        return when (current.mode) {
            ProxyMode.NONE -> directConnection
            ProxyMode.SYSTEM -> systemProxySelector
                ?.select(uri)
                ?.takeIf { it.isNotEmpty() }
                ?: directConnection

            ProxyMode.CUSTOM -> listOf(
                Proxy(
                    Proxy.Type.HTTP,
                    InetSocketAddress.createUnresolved(current.host, current.port),
                )
            )
        }
    }

    override fun connectFailed(uri: URI, sa: SocketAddress, ioe: IOException) {
        if (config().mode == ProxyMode.SYSTEM) {
            systemProxySelector?.connectFailed(uri, sa, ioe)
        }
    }

    private companion object {
        val directConnection = listOf(Proxy.NO_PROXY)
    }
}

private class DynamicJavaProxyAuthenticator(
    private val config: () -> ProxyConfig,
) : Authenticator() {
    override fun getPasswordAuthentication(): PasswordAuthentication? {
        val current = config()
        if (
            requestorType != RequestorType.PROXY ||
            current.mode != ProxyMode.CUSTOM ||
            current.username.isBlank()
        ) {
            return null
        }
        return PasswordAuthentication(current.username.trim(), current.password.toCharArray())
    }
}

internal fun ProxyConfig.proxyAuthorization(): String? {
    if (mode != ProxyMode.CUSTOM) return null
    return username.trim().takeIf(String::isNotEmpty)?.let { Credentials.basic(it, password) }
}

internal fun URI.isLoopbackTarget(): Boolean {
    val targetHost = host ?: return false
    if (targetHost.equals("localhost", ignoreCase = true)) return true
    val first = targetHost.firstOrNull() ?: return false
    if (!first.isDigit() && ':' !in targetHost) return false
    return runCatching { InetAddress.getByName(targetHost).isLoopbackAddress }.getOrDefault(false)
}
