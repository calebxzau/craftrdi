package calebxzau.craftrdi.client.screen.modpackinstall

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.modpack.LocalModpackCandidate
import calebxzau.craftrdi.client.modpack.LocalModpackScanner
import calebxzau.craftrdi.client.modpack.ModpackInstallRequest
import calebxzau.craftrdi.client.modpack.ModpackInstaller
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ModpackInstallState(
    val scanning: Boolean = true,
    val candidates: List<LocalModpackCandidate> = emptyList(),
    val scanError: String? = null,
    val dialog: ModpackInstallDialogState? = null
)

data class ModpackInstallDialogState(
    val candidate: LocalModpackCandidate,
    val name: String,
    val comment: String = "",
    val iconUrl: String = "",
    val submitting: Boolean = false,
    val error: String? = null
)

sealed interface ModpackInstallEvent {
    data object ImportStarted : ModpackInstallEvent
}

class ModpackInstallViewModel(
    scanner: LocalModpackScanner,
    private val installer: ModpackInstaller
) : ViewModel() {
    private val _state = MutableStateFlow(ModpackInstallState())
    private val eventChannel = Channel<ModpackInstallEvent>(Channel.BUFFERED)

    val state: StateFlow<ModpackInstallState> = _state.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    init {
        viewModelScope.launch {
            scanner.observeCandidates()
                .onStart { _state.update { it.copy(scanning = true, scanError = null) } }
                .catch { error ->
                    _state.update {
                        it.copy(scanning = false, scanError = error.message ?: "扫描本地整合包失败")
                    }
                }
                .collect { candidates ->
                    _state.update {
                        it.copy(scanning = false, candidates = candidates, scanError = null)
                    }
                }
        }
    }

    fun openInstall(candidate: LocalModpackCandidate) {
        _state.update {
            it.copy(dialog = ModpackInstallDialogState(candidate = candidate, name = candidate.name))
        }
    }

    fun closeDialog() {
        if (state.value.dialog?.submitting == true) return
        _state.update { it.copy(dialog = null) }
    }

    fun updateName(value: String) = updateDialog { copy(name = value, error = null) }

    fun updateComment(value: String) = updateDialog { copy(comment = value, error = null) }

    fun updateIconUrl(value: String) = updateDialog { copy(iconUrl = value, error = null) }

    fun submitInstall() {
        val dialog = state.value.dialog ?: return
        if (dialog.submitting) return
        _state.update { it.copy(dialog = dialog.copy(submitting = true, error = null)) }

        viewModelScope.launch {
            installer.install(
                ModpackInstallRequest(
                    candidate = dialog.candidate,
                    name = dialog.name,
                    comment = dialog.comment,
                    iconUrl = dialog.iconUrl
                )
            ).onSuccess {
                _state.update { it.copy(dialog = null) }
                eventChannel.trySend(ModpackInstallEvent.ImportStarted)
            }.onFailure { error ->
                _state.update { current ->
                    current.copy(
                        dialog = current.dialog?.copy(
                            submitting = false,
                            error = error.message ?: "无法开始安装"
                        )
                    )
                }
            }
        }
    }

    private fun updateDialog(transform: ModpackInstallDialogState.() -> ModpackInstallDialogState) {
        _state.update { current -> current.copy(dialog = current.dialog?.transform()) }
    }
}
