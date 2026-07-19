package calebxzau.craftrdi.client.screen.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.database.PlayRecordStore
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.modpack.ModpackDeleter
import calebxzau.craftrdi.client.modpack.ModpackModManager
import calebxzau.craftrdi.client.play.PlayCheckMode
import calebxzau.craftrdi.client.play.PlayCoordinator
import calebxzau.craftrdi.client.play.PlayLaunchResult
import calebxzau.craftrdi.client.task.ClientTaskManager
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow

sealed interface HomeEvent {
    data class Message(val text: String) : HomeEvent
}

class HomeViewModel(
    modpackStore: ModpackStore,
    private val playRecordStore: PlayRecordStore,
    private val modpackDeleter: ModpackDeleter,
    private val modpackModManager: ModpackModManager,
    private val playCoordinator: PlayCoordinator
) : ViewModel() {
    private val mutableState = MutableStateFlow(HomeState())
    private val eventChannel = Channel<HomeEvent>(Channel.BUFFERED)

    val state: StateFlow<HomeState> = mutableState.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    init {
        combine(
            modpackStore.observeAll(),
            playRecordStore.observeStats(),
            ClientTaskManager.entries
        ) { modpacks, stats, tasks ->
            val statsById = stats.associateBy { it.modpackId }
            modpacks.map { modpack ->
                val playStats = statsById[modpack.id]
                val modTask = tasks.firstOrNull {
                    it.dedupeKey == ModpackModManager.dedupeKey(modpack.id) && it.status.isActive
                }
                HomeModpackItem(
                    modpack = modpack,
                    playCount = playStats?.playCount ?: 0,
                    playDurationSeconds = playStats?.playDurationSeconds ?: 0,
                    modTaskActive = modTask != null,
                    modTaskProgress = modTask?.snapshot?.progress?.message ?: modTask?.task?.title
                )
            }
        }
            .onEach { modpacks ->
                mutableState.value = HomeState(
                    modpacks = modpacks,
                    isLoading = false
                )
            }
            .catch { exception ->
                logger.error(exception) { "Failed to load modpacks" }
                mutableState.value = HomeState(
                    isLoading = false,
                    loadFailed = true
                )
            }
            .launchIn(viewModelScope)
    }

    fun deleteModpack(modpack: Modpack): Boolean = modpackDeleter.delete(modpack).fold(
        onSuccess = {
            eventChannel.trySend(HomeEvent.Message("已开始删除整合包"))
            true
        },
        onFailure = { error ->
            eventChannel.trySend(HomeEvent.Message(error.message ?: "无法删除整合包"))
            false
        }
    )

    fun launchModpack(modpack: Modpack, mode: PlayCheckMode): String? =
        when (val result = playCoordinator.launch(modpack, mode)) {
            is PlayLaunchResult.Started -> result.sessionId.toString()
            is PlayLaunchResult.Existing -> result.sessionId.toString()
            is PlayLaunchResult.Rejected -> {
                eventChannel.trySend(HomeEvent.Message(result.message))
                null
            }
        }

    fun canDelete(modpack: Modpack): Boolean {
        if (modpackModManager.active(modpack.id)) {
            eventChannel.trySend(HomeEvent.Message("请先等待Mod任务结束"))
            return false
        }
        if (playCoordinator.activeSession(modpack.id) == null) return true
        eventChannel.trySend(HomeEvent.Message("请先退出正在运行的整合包"))
        return false
    }

    private companion object {
        val logger = KotlinLogging.logger {}
    }
}
