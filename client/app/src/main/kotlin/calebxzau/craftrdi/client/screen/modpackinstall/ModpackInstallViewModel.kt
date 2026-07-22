package calebxzau.craftrdi.client.screen.modpackinstall

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.modpack.LocalModpackCandidate
import calebxzau.craftrdi.client.modpack.LocalModpackScanner
import calebxzau.craftrdi.client.modpack.ModpackInstallRequest
import calebxzau.craftrdi.client.modpack.ModpackInstallSource
import calebxzau.craftrdi.client.modpack.ModpackInstaller
import calebxzau.craftrdi.client.modpack.ModpackArchiveReader
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.nio.file.Path

data class ModpackInstallState(
    val scanning: Boolean = true,
    val candidates: List<LocalModpackCandidate> = emptyList(),
    val scanError: String? = null,
    val archiveLoading: Boolean = false,
    val archiveError: String? = null,
    val editor: ModpackInstallEditorState? = null
)

data class ModpackInstallEditorState(
    val source: ModpackInstallSource,
    val mcVersion: McVersion,
    val loader: ModLoader,
    val name: String,
    val comment: String = "",
    val iconUrl: String = "",
    val submitting: Boolean = false,
    val error: String? = null
)

sealed interface ModpackInstallEvent {
    data object CreateStarted : ModpackInstallEvent
    data object ImportStarted : ModpackInstallEvent
}

class ModpackInstallViewModel(
    scanner: LocalModpackScanner,
    private val installer: ModpackInstaller,
    private val archiveReader: ModpackArchiveReader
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
            it.copy(
                editor = ModpackInstallEditorState(
                    source = ModpackInstallSource.CopyFrom(candidate.versionDirectory),
                    mcVersion = candidate.mcVersion,
                    loader = candidate.loader,
                    name = candidate.name
                )
            )
        }
    }

    fun openCreate(mcVersion: McVersion, loader: ModLoader) {
        _state.update {
            it.copy(
                editor = ModpackInstallEditorState(
                    source = ModpackInstallSource.Empty,
                    mcVersion = mcVersion,
                    loader = loader,
                    name = mcVersion.name.lowercase()
                )
            )
        }
    }

    fun openArchive(path: Path) {
        if (state.value.archiveLoading) return
        _state.update { it.copy(archiveLoading = true, archiveError = null) }
        viewModelScope.launch {
            runCatching { archiveReader.inspect(path) }
                .onSuccess { preview ->
                    _state.update {
                        it.copy(
                            archiveLoading = false,
                            editor = ModpackInstallEditorState(
                                source = ModpackInstallSource.Archive(preview, emptySet()),
                                mcVersion = preview.mcVersion,
                                loader = preview.loader,
                                name = preview.name,
                                comment = preview.summary.orEmpty()
                            )
                        )
                    }
                }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    _state.update {
                        it.copy(
                            archiveLoading = false,
                            archiveError = error.message ?: "无法读取整合包安装包"
                        )
                    }
                }
        }
    }

    fun closeEditor() {
        if (state.value.editor?.submitting == true) return
        _state.update { it.copy(editor = null) }
    }

    fun dismissError() {
        _state.update { current ->
            current.copy(
                scanError = null,
                archiveError = null,
                editor = current.editor?.copy(error = null)
            )
        }
    }

    fun updateName(value: String) = updateEditor { copy(name = value, error = null) }

    fun updateComment(value: String) = updateEditor { copy(comment = value, error = null) }

    fun updateIconUrl(value: String) = updateEditor { copy(iconUrl = value, error = null) }

    fun toggleOptionalFile(key: String) = updateEditor {
        val archive = source as? ModpackInstallSource.Archive ?: return@updateEditor this
        val selected = archive.selectedOptionalFiles.toMutableSet()
        if (!selected.add(key)) selected.remove(key)
        copy(source = archive.copy(selectedOptionalFiles = selected), error = null)
    }

    fun selectAllOptionalFiles(selected: Boolean) = updateEditor {
        val archive = source as? ModpackInstallSource.Archive ?: return@updateEditor this
        copy(
            source = archive.copy(
                selectedOptionalFiles = if (selected) {
                    archive.preview.optionalFiles.mapTo(linkedSetOf()) { it.key }
                } else {
                    emptySet()
                }
            ),
            error = null
        )
    }

    fun submitInstall() {
        val editor = state.value.editor ?: return
        if (editor.submitting) return
        _state.update { it.copy(editor = editor.copy(submitting = true, error = null)) }

        viewModelScope.launch {
            installer.install(
                ModpackInstallRequest(
                    source = editor.source,
                    mcVersion = editor.mcVersion,
                    loader = editor.loader,
                    name = editor.name,
                    comment = editor.comment,
                    iconUrl = editor.iconUrl
                )
            ).onSuccess {
                _state.update { it.copy(editor = null) }
                eventChannel.trySend(
                    if (editor.source == ModpackInstallSource.Empty) {
                        ModpackInstallEvent.CreateStarted
                    } else {
                        ModpackInstallEvent.ImportStarted
                    }
                )
            }.onFailure { error ->
                _state.update { current ->
                    current.copy(
                        editor = current.editor?.copy(
                            submitting = false,
                            error = error.message ?: "无法开始安装"
                        )
                    )
                }
            }
        }
    }

    private fun updateEditor(transform: ModpackInstallEditorState.() -> ModpackInstallEditorState) {
        _state.update { current -> current.copy(editor = current.editor?.transform()) }
    }
}
