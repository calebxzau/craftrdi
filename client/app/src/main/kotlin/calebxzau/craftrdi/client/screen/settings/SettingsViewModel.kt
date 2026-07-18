package calebxzau.craftrdi.client.screen.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.config.AppConfigRepository
import calebxzau.craftrdi.client.config.NetworkConfig
import calebxzau.craftrdi.client.config.ProxyConfig
import calebxzau.craftrdi.client.config.ProxyMode
import calebxzau.craftrdi.client.network.ProxySettingsRuntime
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsState(
    val preferMcMirror: Boolean,
    val preferModMirror: Boolean,
    val proxyMode: ProxyMode,
    val proxyHost: String,
    val proxyPort: String,
    val proxyUsername: String,
    val proxyPassword: String,
    val proxyHostError: String? = null,
    val proxyPortError: String? = null,
    val isDirty: Boolean = false,
    val isSaving: Boolean = false,
)

sealed interface SettingsEvent {
    data object Saved : SettingsEvent
    data class Message(val text: String) : SettingsEvent
}

class SettingsViewModel(
    private val configRepository: AppConfigRepository,
    private val proxyRuntime: ProxySettingsRuntime,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private var savedNetwork = configRepository.current().network
    private val mutableState = MutableStateFlow(savedNetwork.toState())
    private val eventChannel = Channel<SettingsEvent>(Channel.BUFFERED)

    val state: StateFlow<SettingsState> = mutableState.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    fun onPreferMcMirrorChanged(value: Boolean) = updateState { copy(preferMcMirror = value) }

    fun onPreferModMirrorChanged(value: Boolean) = updateState { copy(preferModMirror = value) }

    fun onProxyModeChanged(value: ProxyMode) = updateState {
        copy(
            proxyMode = value,
            proxyHostError = null,
            proxyPortError = null,
        )
    }

    fun onProxyHostChanged(value: String) = updateState {
        copy(
            proxyHost = value,
            proxyHostError = if (proxyHostError == null || value.isNotBlank()) null else HOST_ERROR,
        )
    }

    fun onProxyPortChanged(value: String) = updateState {
        copy(
            proxyPort = value,
            proxyPortError = if (proxyPortError == null || value.isValidPort()) null else PORT_ERROR,
        )
    }

    fun onProxyUsernameChanged(value: String) = updateState { copy(proxyUsername = value) }

    fun onProxyPasswordChanged(value: String) = updateState { copy(proxyPassword = value) }

    fun save() {
        val current = mutableState.value
        if (!current.isDirty || current.isSaving) return

        val hostError = if (current.proxyMode == ProxyMode.CUSTOM && current.proxyHost.isBlank()) {
            HOST_ERROR
        } else {
            null
        }
        val port = current.proxyPort.toIntOrNull()
        val portError = if (
            current.proxyMode == ProxyMode.CUSTOM &&
            (port == null || port !in VALID_PORTS)
        ) {
            PORT_ERROR
        } else {
            null
        }
        if (hostError != null || portError != null) {
            mutableState.update {
                it.copy(
                    proxyHostError = hostError,
                    proxyPortError = portError,
                )
            }
            return
        }

        val savedProxy = savedNetwork.proxy
        val network = NetworkConfig(
            preferMcMirror = current.preferMcMirror,
            preferModMirror = current.preferModMirror,
            proxy = ProxyConfig(
                mode = current.proxyMode,
                host = current.proxyHost.trim().ifBlank { savedProxy.host },
                port = port?.takeIf { it in VALID_PORTS } ?: savedProxy.port,
                username = current.proxyUsername.trim(),
                password = current.proxyPassword,
            ),
        )
        val config = configRepository.current().copy(
            schemaVersion = 2,
            network = network,
        )

        mutableState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { configRepository.save(config) }
            result.onSuccess {
                proxyRuntime.update(network.proxy)
                savedNetwork = network
                mutableState.value = network.toState()
                eventChannel.send(SettingsEvent.Saved)
            }.onFailure { error ->
                mutableState.update { it.copy(isSaving = false) }
                eventChannel.send(SettingsEvent.Message("保存失败：${error.message ?: "未知错误"}"))
            }
        }
    }

    private fun updateState(transform: SettingsState.() -> SettingsState) {
        mutableState.update { current ->
            current.transform().let { updated ->
                updated.copy(isDirty = updated.differsFrom(savedNetwork))
            }
        }
    }

    private companion object {
        const val HOST_ERROR = "请输入代理主机"
        const val PORT_ERROR = "代理端口必须在1-65535之间"
        val VALID_PORTS = 1..65535
    }
}

private fun NetworkConfig.toState(): SettingsState = SettingsState(
    preferMcMirror = preferMcMirror,
    preferModMirror = preferModMirror,
    proxyMode = proxy.mode,
    proxyHost = proxy.host,
    proxyPort = proxy.port.toString(),
    proxyUsername = proxy.username,
    proxyPassword = proxy.password,
)

private fun SettingsState.differsFrom(saved: NetworkConfig): Boolean =
    preferMcMirror != saved.preferMcMirror ||
        preferModMirror != saved.preferModMirror ||
        proxyMode != saved.proxy.mode ||
        proxyHost != saved.proxy.host ||
        proxyPort != saved.proxy.port.toString() ||
        proxyUsername != saved.proxy.username ||
        proxyPassword != saved.proxy.password

private fun String.isValidPort(): Boolean {
    val port = toIntOrNull() ?: return false
    return port in 1..65535
}
