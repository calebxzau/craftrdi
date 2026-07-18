package calebxzau.craftrdi.client.screen.content

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.modcatalog.ContentProjectDetails
import calebxzau.craftrdi.client.modcatalog.ContentProjectSummary
import calebxzau.craftrdi.client.modcatalog.ContentSearchRequest
import calebxzau.craftrdi.client.modcatalog.ContentSearchSort
import calebxzau.craftrdi.client.modcatalog.ContentVersion
import calebxzau.craftrdi.client.modcatalog.ModrinthContentCatalog
import calebxzau.craftrdi.client.modcatalog.ModrinthContentType
import calebxzau.craftrdi.client.modpack.LocalModpackContent
import calebxzau.craftrdi.client.modpack.ModpackContentDownload
import calebxzau.craftrdi.client.modpack.ModpackContentManager
import calebxzau.craftrdi.client.modpack.ModpackContentType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.util.UUID

enum class ContentTab {
    MANAGE,
    DOWNLOAD
}

data class ModpackContentState(
    val modpack: Modpack? = null,
    val selectedTab: ContentTab = ContentTab.MANAGE,
    val localEntries: List<LocalModpackContent> = emptyList(),
    val localLoading: Boolean = true,
    val query: String = "",
    val projects: List<ContentProjectSummary> = emptyList(),
    val projectLoading: Boolean = false,
    val hasMoreProjects: Boolean = false,
    val selectedProject: ContentProjectDetails? = null,
    val selectedVersions: List<ContentVersion> = emptyList(),
    val detailLoading: Boolean = false,
    val errorMessage: String? = null
)

sealed interface ModpackContentEvent {
    data class Message(val text: String) : ModpackContentEvent
    data object DownloadTaskAdded : ModpackContentEvent
}

class ModpackContentViewModel(
    private val modpackId: UUID,
    private val contentType: ModpackContentType,
    private val modpackStore: ModpackStore,
    private val catalog: ModrinthContentCatalog,
    private val contentManager: ModpackContentManager,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {
    private val mutableState = MutableStateFlow(ModpackContentState())
    private val eventChannel = Channel<ModpackContentEvent>(Channel.BUFFERED)
    private var searchJob: Job? = null

    val state: StateFlow<ModpackContentState> = mutableState.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    init {
        refreshInitialState()
    }

    fun selectTab(tab: ContentTab) {
        mutableState.value = state.value.copy(selectedTab = tab)
        if (tab == ContentTab.MANAGE) refreshLocal()
        if (tab == ContentTab.DOWNLOAD && state.value.projects.isEmpty() && !state.value.projectLoading) {
            search()
        }
    }

    fun onQueryChanged(value: String) {
        mutableState.value = state.value.copy(query = value)
    }

    fun search() = loadProjects(reset = true)

    fun loadMore() {
        if (state.value.hasMoreProjects && !state.value.projectLoading) loadProjects(reset = false)
    }

    private fun refreshLocal() {
        viewModelScope.launch(ioDispatcher) {
            val entries = contentManager.list(modpackId, contentType).getOrElse {
                showError("加载${contentType.displayName}失败", it)
                return@launch
            }
            mutableState.value = state.value.copy(localEntries = entries, localLoading = false)
        }
    }

    fun delete(entry: LocalModpackContent) {
        viewModelScope.launch(ioDispatcher) {
            contentManager.delete(modpackId, contentType, entry.name).fold(
                onSuccess = {
                    eventChannel.send(ModpackContentEvent.Message("已删除${entry.name}"))
                    refreshLocal()
                },
                onFailure = { showError("删除${entry.name}失败", it) }
            )
        }
    }

    fun openProject(project: ContentProjectSummary) {
        viewModelScope.launch(ioDispatcher) {
            mutableState.value = state.value.copy(
                selectedProject = ContentProjectDetails(
                    id = project.id,
                    slug = project.slug,
                    name = project.name,
                    summary = project.summary,
                    description = "",
                    iconUrl = project.iconUrl,
                    downloads = project.downloads,
                    followers = project.follows,
                    gallery = emptyList()
                ),
                detailLoading = true,
                errorMessage = null
            )
            runCatching {
                val details = catalog.getProject(project.id)
                val versions = catalog.listVersions(project.id, requireModpack().mcVer.mcVer)
                details to versions
            }.onSuccess { (details, versions) ->
                mutableState.value = state.value.copy(
                    selectedProject = details,
                    selectedVersions = versions,
                    detailLoading = false
                )
            }.onFailure {
                showError("加载项目详情失败", it)
                mutableState.value = state.value.copy(
                    selectedProject = null,
                    selectedVersions = emptyList(),
                    detailLoading = false
                )
            }
        }
    }

    fun closeProject() {
        mutableState.value = state.value.copy(
            selectedProject = null,
            selectedVersions = emptyList(),
            detailLoading = false
        )
    }

    fun install(version: ContentVersion) {
        contentManager.install(
            modpackId = modpackId,
            type = contentType,
            download = ModpackContentDownload(
                fileName = version.file.fileName,
                url = version.file.url,
                size = version.file.size,
                sha1 = version.file.sha1
            )
        ).fold(
            onSuccess = { submission ->
                if (submission.submitted) {
                    eventChannel.trySend(ModpackContentEvent.DownloadTaskAdded)
                } else {
                    eventChannel.trySend(ModpackContentEvent.Message("相同下载任务正在进行"))
                }
            },
            onFailure = { showError("无法创建下载任务", it) }
        )
    }

    private fun refreshInitialState() {
        viewModelScope.launch(ioDispatcher) {
            runCatching {
                val modpack = modpackStore.find(modpackId).getOrThrow()
                    ?: error("找不到整合包：$modpackId")
                val entries = contentManager.list(modpackId, contentType).getOrThrow()
                modpack to entries
            }.onSuccess { (modpack, entries) ->
                val initialTab = if (entries.isEmpty()) ContentTab.DOWNLOAD else ContentTab.MANAGE
                mutableState.value = state.value.copy(
                    modpack = modpack,
                    localEntries = entries,
                    localLoading = false,
                    selectedTab = initialTab,
                    errorMessage = null
                )
                if (initialTab == ContentTab.DOWNLOAD) loadProjects(reset = true)
            }.onFailure {
                showError("加载${contentType.displayName}页面失败", it)
                mutableState.value = state.value.copy(localLoading = false)
            }
        }
    }

    private fun loadProjects(reset: Boolean) {
        if (reset) searchJob?.cancel()
        if (!reset && searchJob?.isActive == true) return
        searchJob = viewModelScope.launch(ioDispatcher) {
            val current = state.value
            val modpack = current.modpack ?: return@launch
            val page = if (reset) 0 else current.projects.size / PAGE_SIZE
            val request = ContentSearchRequest(
                query = current.query,
                type = contentType.toCatalogType(),
                minecraftVersion = modpack.mcVer.mcVer,
                sort = ContentSearchSort.RELEVANCE,
                page = page,
                pageSize = PAGE_SIZE
            )
            mutableState.value = current.copy(projectLoading = true, errorMessage = null)
            try {
                val result = catalog.search(request)
                mutableState.value = state.value.copy(
                    projects = if (reset) result.items else state.value.projects + result.items,
                    projectLoading = false,
                    hasMoreProjects = result.hasNextPage
                )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                showError("加载${contentType.displayName}失败", error)
                mutableState.value = state.value.copy(projectLoading = false)
            }
        }
    }

    private fun requireModpack(): Modpack = state.value.modpack ?: error("整合包尚未加载")

    private fun showError(prefix: String, error: Throwable) {
        val message = "$prefix：${error.message ?: error::class.simpleName}"
        mutableState.value = state.value.copy(errorMessage = message)
        eventChannel.trySend(ModpackContentEvent.Message(message))
    }

    private fun ModpackContentType.toCatalogType() = when (this) {
        ModpackContentType.RESOURCE_PACK -> ModrinthContentType.RESOURCE_PACK
        ModpackContentType.SHADER_PACK -> ModrinthContentType.SHADER_PACK
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
