package calebxzau.craftrdi.client.screen.modpackinfo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.database.PlayRecordStore
import calebxzau.craftrdi.client.game.Modpack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class ModpackInfoState(
    val modpack: Modpack? = null,
    val name: String = "",
    val comment: String = "",
    val iconUrl: String = "",
    val playCount: Int = 0,
    val playDurationSeconds: Long = 0,
    val isLoading: Boolean = true,
    val loadError: String? = null,
    val nameError: String? = null,
    val iconUrlError: String? = null,
    val isSaving: Boolean = false,
) {
    val normalizedName: String get() = name.trim()
    val normalizedComment: String? get() = comment.trim().ifEmpty { null }
    val normalizedIconUrl: String? get() = iconUrl.trim().ifEmpty { null }
    val isDirty: Boolean
        get() = modpack?.let {
            normalizedName != it.name ||
                normalizedComment != it.comment ||
                normalizedIconUrl != it.iconUrl
        } == true
    val canSave: Boolean
        get() = isDirty &&
            nameError == null &&
            iconUrlError == null &&
            normalizedName.isNotEmpty() &&
            !isSaving
}

sealed interface ModpackInfoEvent {
    data object NotFound : ModpackInfoEvent
    data class Message(val text: String) : ModpackInfoEvent
}

class ModpackInfoViewModel(
    private val modpackId: UUID,
    private val modpackStore: ModpackStore,
    private val playRecordStore: PlayRecordStore,
    private val updatePlaySessionMetadata: (Modpack) -> Unit,
    private val validateIconUrl: suspend (String) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ModpackInfoState())
    private val eventChannel = Channel<ModpackInfoEvent>(Channel.BUFFERED)
    private var modpacks: List<Modpack> = emptyList()
    private var loadJob: Job? = null

    val state: StateFlow<ModpackInfoState> = mutableState.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    init {
        load()
    }

    fun retry() = load()

    fun updateName(value: String) {
        mutableState.update { it.copy(name = value, nameError = validateName(value)) }
    }

    fun updateComment(value: String) {
        mutableState.update { it.copy(comment = value) }
    }

    fun updateIconUrl(value: String) {
        mutableState.update { it.copy(iconUrl = value, iconUrlError = null) }
    }

    fun save() {
        val current = state.value
        val modpack = current.modpack ?: return
        val nameError = validateName(current.name)
        if (nameError != null) {
            mutableState.update { it.copy(nameError = nameError) }
            return
        }
        if (!current.canSave) return

        val updated = modpack.copy(
            name = current.normalizedName,
            comment = current.normalizedComment,
            iconUrl = current.normalizedIconUrl,
        )
        mutableState.update { it.copy(isSaving = true) }
        viewModelScope.launch(ioDispatcher) {
            val duplicate = modpackStore.findByName(updated.name).getOrElse { error ->
                mutableState.update { it.copy(isSaving = false) }
                eventChannel.send(
                    ModpackInfoEvent.Message(error.message ?: "保存整合包信息失败")
                )
                return@launch
            }
            if (duplicate != null && duplicate.id != modpackId) {
                mutableState.update {
                    it.copy(nameError = "整合包名称已存在", isSaving = false)
                }
                return@launch
            }
            try {
                if (updated.iconUrl != modpack.iconUrl) {
                    updated.iconUrl?.let { validateIconUrl(it) }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        iconUrlError = error.message ?: "无效的图标链接",
                        isSaving = false,
                    )
                }
                return@launch
            }
            modpackStore.save(updated).fold(
                onSuccess = {
                    updatePlaySessionMetadata(updated)
                    mutableState.update {
                        it.copy(
                            modpack = updated,
                            name = updated.name,
                            comment = updated.comment.orEmpty(),
                            iconUrl = updated.iconUrl.orEmpty(),
                            nameError = null,
                            iconUrlError = null,
                            isSaving = false,
                        )
                    }
                    eventChannel.send(ModpackInfoEvent.Message("已保存"))
                },
                onFailure = { error ->
                    mutableState.update { it.copy(isSaving = false) }
                    eventChannel.send(
                        ModpackInfoEvent.Message(error.message ?: "保存整合包信息失败")
                    )
                },
            )
        }
    }

    private fun load() {
        loadJob?.cancel()
        mutableState.update { it.copy(isLoading = true, loadError = null) }
        loadJob = combine(
            modpackStore.observeAll(),
            playRecordStore.observeStats(),
        ) { currentModpacks, stats -> currentModpacks to stats }
            .onEach { (currentModpacks, stats) ->
                modpacks = currentModpacks
                val modpack = currentModpacks.firstOrNull { it.id == modpackId }
                if (modpack == null) {
                    mutableState.update { it.copy(isLoading = false) }
                    eventChannel.send(ModpackInfoEvent.NotFound)
                    return@onEach
                }
                val current = state.value
                val replaceDraft = current.modpack == null || !current.isDirty
                val playStats = stats.firstOrNull { it.modpackId == modpackId }
                mutableState.value = current.copy(
                    modpack = modpack,
                    name = if (replaceDraft) modpack.name else current.name,
                    comment = if (replaceDraft) modpack.comment.orEmpty() else current.comment,
                    iconUrl = if (replaceDraft) modpack.iconUrl.orEmpty() else current.iconUrl,
                    playCount = playStats?.playCount ?: 0,
                    playDurationSeconds = playStats?.playDurationSeconds ?: 0,
                    isLoading = false,
                    loadError = null,
                    nameError = validateName(if (replaceDraft) modpack.name else current.name),
                )
            }
            .catch { error ->
                mutableState.update {
                    it.copy(
                        isLoading = false,
                        loadError = error.message ?: "加载整合包信息失败",
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    private fun validateName(value: String): String? {
        val name = value.trim()
        if (name.isEmpty()) return "名称不能为空"
        if (modpacks.any { it.id != modpackId && it.name.equals(name, ignoreCase = true) }) {
            return "整合包名称已存在"
        }
        return null
    }
}
