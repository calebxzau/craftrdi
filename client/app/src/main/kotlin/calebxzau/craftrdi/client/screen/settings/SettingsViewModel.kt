package calebxzau.craftrdi.client.screen.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.config.AppConfig
import calebxzau.craftrdi.client.config.AppConfigRepository
import calebxzau.craftrdi.client.config.GameConfig
import calebxzau.craftrdi.client.config.NetworkConfig
import calebxzau.craftrdi.client.config.ProxyConfig
import calebxzau.craftrdi.client.config.ProxyMode
import calebxzau.craftrdi.client.network.ProxySettingsRuntime
import calebxzau.craftrdi.client.play.CUSTOM_GAME_MEMORY_MIN_MB
import calebxzau.craftrdi.client.play.PhysicalMemoryProvider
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
    val maxMemoryMb: String,
    val preferMcMirror: Boolean,
    val preferModMirror: Boolean,
    val proxyMode: ProxyMode,
    val proxyHost: String,
    val proxyPort: String,
    val proxyUsername: String,
    val proxyPassword: String,
    val maxMemoryError: String? = null,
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
    private val physicalMemoryProvider: PhysicalMemoryProvider = PhysicalMemoryProvider { null },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private var savedConfig = configRepository.current()
    private val mutableState = MutableStateFlow(savedConfig.toState())
    private val eventChannel = Channel<SettingsEvent>(Channel.BUFFERED)

    val state: StateFlow<SettingsState> = mutableState.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    fun onMaxMemoryChanged(value: String) = updateState {
        copy(maxMemoryMb = value, maxMemoryError = null)
    }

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

        val memoryText = current.maxMemoryMb.trim()
        val maxMemoryMb = memoryText.takeIf(String::isNotEmpty)?.toIntOrNull()
        val totalMemoryMb = physicalMemoryProvider.read()?.totalMb
        val maxMemoryError = when {
            memoryText.isEmpty() -> null
            maxMemoryMb == null -> "最大内存格式不正确"
            maxMemoryMb <= CUSTOM_GAME_MEMORY_MIN_MB -> "最大内存必须大于${CUSTOM_GAME_MEMORY_MIN_MB}MB"
            totalMemoryMb != null && maxMemoryMb >= totalMemoryMb ->
                "最大内存必须小于总物理内存${totalMemoryMb}MB"
            else -> null
        }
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
        if (maxMemoryError != null || hostError != null || portError != null) {
            mutableState.update {
                it.copy(
                    maxMemoryError = maxMemoryError,
                    proxyHostError = hostError,
                    proxyPortError = portError,
                )
            }
            return
        }

        val savedProxy = savedConfig.network.proxy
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
            schemaVersion = 3,
            network = network,
            game = GameConfig(maxMemoryMb = maxMemoryMb ?: 0),
        )

        mutableState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val result = withContext(ioDispatcher) { configRepository.save(config) }
            result.onSuccess {
                proxyRuntime.update(network.proxy)
                savedConfig = config
                mutableState.value = config.toState()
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
                updated.copy(isDirty = updated.differsFrom(savedConfig))
            }
        }
    }

    private companion object {
        const val HOST_ERROR = "请输入代理主机"
        const val PORT_ERROR = "代理端口必须在1-65535之间"
        val VALID_PORTS = 1..65535
    }
}

private fun AppConfig.toState(): SettingsState = SettingsState(
    maxMemoryMb = game.maxMemoryMb.takeIf { it > 0 }?.toString().orEmpty(),
    preferMcMirror = network.preferMcMirror,
    preferModMirror = network.preferModMirror,
    proxyMode = network.proxy.mode,
    proxyHost = network.proxy.host,
    proxyPort = network.proxy.port.toString(),
    proxyUsername = network.proxy.username,
    proxyPassword = network.proxy.password,
)

private fun SettingsState.differsFrom(saved: AppConfig): Boolean =
    maxMemoryMb != saved.game.maxMemoryMb.takeIf { it > 0 }?.toString().orEmpty() ||
        preferMcMirror != saved.network.preferMcMirror ||
        preferModMirror != saved.network.preferModMirror ||
        proxyMode != saved.network.proxy.mode ||
        proxyHost != saved.network.proxy.host ||
        proxyPort != saved.network.proxy.port.toString() ||
        proxyUsername != saved.network.proxy.username ||
        proxyPassword != saved.network.proxy.password

private fun String.isValidPort(): Boolean {
    val port = toIntOrNull() ?: return false
    return port in 1..65535
}
