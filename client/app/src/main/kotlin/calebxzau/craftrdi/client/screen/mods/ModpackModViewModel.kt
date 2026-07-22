package calebxzau.craftrdi.client.screen.mods

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import calebxzau.craftrdi.client.database.ModFileCacheStore
import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.modcatalog.ModFile
import calebxzau.craftrdi.client.modcatalog.ModFileFilter
import calebxzau.craftrdi.client.modcatalog.ModFileRef
import calebxzau.craftrdi.client.modcatalog.ModSearchSort
import calebxzau.craftrdi.client.modcatalog.ModTarget
import calebxzau.craftrdi.client.modcatalog.ReleaseChannel
import calebxzau.craftrdi.client.modcatalog.UnifiedModCatalog
import calebxzau.craftrdi.client.modcatalog.UnifiedModProject
import calebxzau.craftrdi.client.modcatalog.UnifiedSearchRequest
import calebxzau.craftrdi.client.modpack.ManagedModFile
import calebxzau.craftrdi.client.modpack.ModInstallPlan
import calebxzau.craftrdi.client.modpack.ModImportPlan
import calebxzau.craftrdi.client.modpack.ModRefreshStage
import calebxzau.craftrdi.client.modpack.ModpackModManager
import calebxzau.craftrdi.client.play.PlayCoordinator
import calebxzau.craftrdi.client.task.ClientTaskManager
import calebxzau.craftrdi.client.ui.modcontent.ModViewLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import java.nio.file.Path
import java.util.UUID

enum class ModPageTab { MANAGE, DOWNLOAD }
enum class ModStatusFilter { ALL, ENABLED, DISABLED, UPDATE, UNKNOWN }
enum class LocalModSort { NAME, MODIFIED, SIZE, UPDATE }

data class ModpackModState(
    val modpack: Modpack? = null,
    val selectedTab: ModPageTab = ModPageTab.MANAGE,
    val files: List<ManagedModFile> = emptyList(),
    val localLoading: Boolean = true,
    val onlineRefreshing: Boolean = false,
    val managePartialOnlineData: Boolean = false,
    val downloadPartialOnlineData: Boolean = false,
    val running: Boolean = false,
    val taskActive: Boolean = false,
    val taskProgress: String? = null,
    val layout: ModViewLayout = ModViewLayout.LIST,
    val statusFilter: ModStatusFilter = ModStatusFilter.ALL,
    val localSort: LocalModSort = LocalModSort.NAME,
    val localQuery: String = "",
    val selectedFileNames: Set<String> = emptySet(),
    val detailFileName: String? = null,
    val downloadQuery: String = "",
    val downloadSort: ModSearchSort = ModSearchSort.RELEVANCE,
    val projects: List<UnifiedModProject> = emptyList(),
    val projectLoading: Boolean = false,
    val hasMoreProjects: Boolean = false,
    val selectedProject: UnifiedModProject? = null,
    val selectedVersions: List<ModFile> = emptyList(),
    val selectedChannels: Set<ReleaseChannel> = setOf(ReleaseChannel.RELEASE),
    val detailLoading: Boolean = false,
    val installPlans: List<ModInstallPlan> = emptyList(),
    val importPlan: ModImportPlan? = null,
    val selectedOptional: Set<ModFileRef> = emptySet(),
    val errorMessage: String? = null
) {
    val partialOnlineData: Boolean
        get() = when (selectedTab) {
            ModPageTab.MANAGE -> managePartialOnlineData
            ModPageTab.DOWNLOAD -> downloadPartialOnlineData
        }

    val canModify: Boolean
        get() = !running && !taskActive

    val visibleFiles: List<ManagedModFile>
        get() {
            val query = localQuery.trim().lowercase()
            val filtered = files.asSequence()
                .filter { file ->
                    when (statusFilter) {
                        ModStatusFilter.ALL -> true
                        ModStatusFilter.ENABLED -> file.local.enabled
                        ModStatusFilter.DISABLED -> !file.local.enabled
                        ModStatusFilter.UPDATE -> file.updateAvailable
                        ModStatusFilter.UNKNOWN -> file.installedFile == null
                    }
                }
                .filter { file ->
                    query.isEmpty() || sequence {
                        yield(file.displayName)
                        yield(file.local.fileName)
                        file.project?.projects.orEmpty().forEach { project ->
                            yield(project.name)
                            yield(project.slug)
                        }
                        file.local.metadata.mods.forEach { mod -> yield(mod.id) }
                    }.any { it.lowercase().contains(query) }
                }
            return when (localSort) {
                LocalModSort.NAME -> filtered.sortedBy { it.displayName.lowercase() }
                LocalModSort.MODIFIED -> filtered.sortedByDescending { it.local.modifiedAt }
                LocalModSort.SIZE -> filtered.sortedByDescending { it.local.size }
                LocalModSort.UPDATE -> filtered.sortedWith(
                    compareByDescending<ManagedModFile> { it.updateAvailable }
                        .thenBy { it.displayName.lowercase() }
                )
            }.toList()
        }
}

sealed interface ModpackModEvent {
    data class Message(val text: String) : ModpackModEvent
    data object TaskAdded : ModpackModEvent
}

class ModpackModViewModel(
    private val modpackId: UUID,
    private val modpackStore: ModpackStore,
    private val cacheStore: ModFileCacheStore,
    private val manager: ModpackModManager,
    private val catalog: UnifiedModCatalog,
    private val playCoordinator: PlayCoordinator
) : ViewModel() {
    private val mutableState = MutableStateFlow(ModpackModState())
    private val eventChannel = Channel<ModpackModEvent>(Channel.BUFFERED)
    private var searchJob: Job? = null
    private var nextSearchPage = 0
    private var refreshJob: Job? = null
    private var wasTaskActive = false

    val state: StateFlow<ModpackModState> = mutableState.asStateFlow()
    val events = eventChannel.receiveAsFlow()

    init {
        loadInitial()
        viewModelScope.launch {
            ClientTaskManager.entries.collect { entries ->
                val activeTask = entries.firstOrNull {
                    it.dedupeKey == ModpackModManager.dedupeKey(modpackId) && it.status.isActive
                }
                val active = activeTask != null
                mutableState.value = state.value.copy(
                    taskActive = active,
                    taskProgress = activeTask?.snapshot?.progress?.message ?: activeTask?.task?.title
                )
                if (wasTaskActive && !active) refresh()
                wasTaskActive = active
            }
        }
        viewModelScope.launch {
            playCoordinator.sessions.collect {
                mutableState.value = state.value.copy(running = playCoordinator.activeSession(modpackId) != null)
            }
        }
    }

    fun selectTab(tab: ModPageTab) {
        mutableState.value = state.value.copy(selectedTab = tab)
        if (tab == ModPageTab.DOWNLOAD && state.value.projects.isEmpty()) search(reset = true)
    }

    fun setLayout(layout: ModViewLayout) {
        mutableState.value = state.value.copy(layout = layout)
        viewModelScope.launch {
            cacheStore.saveLayout(modpackId, layout.name).onFailure { showError("保存布局失败", it) }
        }
    }

    fun setStatusFilter(filter: ModStatusFilter) {
        mutableState.value = state.value.copy(statusFilter = filter, selectedFileNames = emptySet())
    }

    fun setLocalSort(sort: LocalModSort) {
        mutableState.value = state.value.copy(localSort = sort)
    }

    fun setLocalQuery(query: String) {
        mutableState.value = state.value.copy(localQuery = query, selectedFileNames = emptySet())
    }

    fun toggleSelected(fileName: String, selected: Boolean) {
        val selectedNames = state.value.selectedFileNames
        mutableState.value = state.value.copy(
            selectedFileNames = if (selected) selectedNames + fileName else selectedNames - fileName
        )
    }

    fun selectOnly(fileName: String) {
        mutableState.value = state.value.copy(selectedFileNames = setOf(fileName))
    }

    fun selectAllVisible(selected: Boolean) {
        mutableState.value = state.value.copy(
            selectedFileNames = if (selected) state.value.visibleFiles.mapTo(linkedSetOf()) { it.local.fileName }
            else emptySet()
        )
    }

    fun openLocalDetails(fileName: String) {
        mutableState.value = state.value.copy(detailFileName = fileName)
    }

    fun closeLocalDetails() {
        mutableState.value = state.value.copy(detailFileName = null)
    }

    fun refresh() {
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            val modpack = state.value.modpack ?: return@launch
            mutableState.value = state.value.copy(localLoading = true, errorMessage = null)
            manager.load(modpack).onSuccess { files ->
                mutableState.value = state.value.copy(
                    files = files,
                    localLoading = false,
                    selectedFileNames = state.value.selectedFileNames.intersect(files.map { it.local.fileName }.toSet())
                )
                refreshOnline(modpack, files)
            }.onFailure {
                mutableState.value = state.value.copy(localLoading = false)
                showError("扫描Mod失败", it)
            }
        }
    }

    fun setSelectedEnabled(enabled: Boolean) {
        val files = selectedFiles()
        if (files.isEmpty()) return
        manager.setEnabled(modpackId, files, enabled).fold(::taskAdded) { showError("无法创建Mod任务", it) }
    }

    fun setFileEnabled(file: ManagedModFile, enabled: Boolean) {
        manager.setEnabled(modpackId, listOf(file), enabled)
            .fold(::taskAdded) { showError("无法创建Mod任务", it) }
    }

    fun deleteSelected() {
        val files = selectedFiles()
        if (files.isEmpty()) return
        manager.delete(modpackId, files).fold(::taskAdded) { showError("无法创建删除任务", it) }
    }

    fun prepareImport(files: List<Path>) {
        if (files.isEmpty()) return
        val modpack = state.value.modpack ?: return
        viewModelScope.launch {
            runCatching { manager.createImportPlan(modpack, files) }
                .onSuccess {
                    mutableState.value = state.value.copy(importPlan = it, selectedOptional = emptySet())
                }
                .onFailure { showError("检查本地Mod失败", it) }
        }
    }

    fun dismissImportPlan() {
        mutableState.value = state.value.copy(importPlan = null, selectedOptional = emptySet())
    }

    fun confirmImport(allowUnknown: Boolean, disableConflicts: Boolean) {
        val modpack = state.value.modpack ?: return
        val plan = state.value.importPlan ?: return
        manager.importFiles(
            modpack = modpack,
            plan = plan,
            allowUnknown = allowUnknown,
            selectedOptional = state.value.selectedOptional,
            disableConflicts = disableConflicts
        ).fold(
            onSuccess = {
                dismissImportPlan()
                taskAdded(it)
            },
            onFailure = { showError("无法创建导入任务", it) }
        )
    }

    fun dependentsOfSelected(): List<ManagedModFile> {
        val all = state.value.files
        return selectedFiles().flatMap { manager.dependentsOf(it, all) }.distinctBy { it.local.fileName }
    }

    fun updateSelected() {
        val modpack = state.value.modpack ?: return
        val selected = selectedFiles().filter { it.latestFile != null && it.updateAvailable }
        if (selected.isEmpty()) return
        viewModelScope.launch {
            val plans = selected.mapNotNull { file ->
                manager.createInstallPlan(modpack, file.latestFile!!, state.value.files)
                    .onFailure { showError("创建更新计划失败", it) }
                    .getOrNull()
            }
            if (plans.size != selected.size) return@launch
            mutableState.value = state.value.copy(installPlans = plans, selectedOptional = emptySet())
        }
    }

    fun setDownloadQuery(query: String) {
        mutableState.value = state.value.copy(downloadQuery = query)
    }

    fun setDownloadSort(sort: ModSearchSort) {
        mutableState.value = state.value.copy(downloadSort = sort)
        search(reset = true)
    }

    fun search(reset: Boolean = true) {
        if (reset) {
            searchJob?.cancel()
            nextSearchPage = 0
        }
        if (!reset && searchJob?.isActive == true) return
        searchJob = viewModelScope.launch {
            val modpack = state.value.modpack ?: return@launch
            val page = if (reset) 0 else nextSearchPage
            mutableState.value = state.value.copy(projectLoading = true, errorMessage = null)
            try {
                val result = catalog.search(
                    UnifiedSearchRequest(
                        query = state.value.downloadQuery,
                        target = ModTarget(modpack.mcVer.mcVer, modpack.loader),
                        sort = state.value.downloadSort,
                        page = page,
                        pageSize = PAGE_SIZE
                    )
                )
                mutableState.value = state.value.copy(
                    projects = if (reset) result.items else (state.value.projects + result.items)
                        .distinctBy(UnifiedModProject::identityKey),
                    projectLoading = false,
                    hasMoreProjects = result.hasNextPage,
                    downloadPartialOnlineData = result.partial
                )
                nextSearchPage = page + 1
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                mutableState.value = state.value.copy(projectLoading = false)
                showError("搜索Mod失败", error)
            }
        }
    }

    fun loadMore() {
        if (state.value.hasMoreProjects && !state.value.projectLoading) search(reset = false)
    }

    fun openProject(project: UnifiedModProject) {
        viewModelScope.launch {
            mutableState.value = state.value.copy(
                selectedProject = project,
                selectedVersions = emptyList(),
                detailLoading = true
            )
            loadProjectVersions(project)
        }
    }

    fun quickInstall(project: UnifiedModProject) {
        val modpack = state.value.modpack ?: return
        viewModelScope.launch {
            runCatching {
                catalog.listFiles(
                    project,
                    ModFileFilter(
                        target = ModTarget(modpack.mcVer.mcVer, modpack.loader),
                        channels = setOf(ReleaseChannel.RELEASE)
                    )
                ).firstOrNull() ?: error("没有兼容稳定版")
            }.onSuccess(::prepareInstall).onFailure { showError("无法选择安装版本", it) }
        }
    }

    fun closeProject() {
        mutableState.value = state.value.copy(
            selectedProject = null,
            selectedVersions = emptyList(),
            detailLoading = false
        )
    }

    fun setChannel(channel: ReleaseChannel, selected: Boolean) {
        val channels = state.value.selectedChannels
        val updated = if (selected) channels + channel else channels - channel
        if (updated.isEmpty()) return
        mutableState.value = state.value.copy(selectedChannels = updated)
        state.value.selectedProject?.let { project ->
            viewModelScope.launch { loadProjectVersions(project) }
        }
    }

    fun prepareInstall(file: ModFile) {
        val modpack = state.value.modpack ?: return
        viewModelScope.launch {
            manager.createInstallPlan(modpack, file, state.value.files).onSuccess { plan ->
                mutableState.value = state.value.copy(
                    installPlans = listOf(plan),
                    selectedOptional = emptySet()
                )
            }.onFailure { showError("创建安装计划失败", it) }
        }
    }

    fun toggleOptional(ref: ModFileRef, selected: Boolean) {
        val current = state.value.selectedOptional
        mutableState.value = state.value.copy(
            selectedOptional = if (selected) current + ref else current - ref
        )
    }

    fun dismissInstallPlan() {
        mutableState.value = state.value.copy(installPlans = emptyList(), selectedOptional = emptySet())
    }

    fun confirmInstall(disableConflicts: Boolean) {
        val modpack = state.value.modpack ?: return
        val plans = state.value.installPlans
        if (plans.isEmpty()) return
        manager.installPlans(modpack, plans, state.value.selectedOptional, disableConflicts).fold(
            onSuccess = {
                dismissInstallPlan()
                closeProject()
                taskAdded(it)
            },
            onFailure = { showError("无法创建安装任务", it) }
        )
    }

    private fun loadInitial() {
        viewModelScope.launch {
            runCatching {
                val modpack = modpackStore.find(modpackId).getOrThrow()
                    ?: error("找不到整合包：$modpackId")
                val layout = cacheStore.layout(modpackId).getOrThrow()
                    ?.let { runCatching { ModViewLayout.valueOf(it) }.getOrNull() }
                    ?: ModViewLayout.LIST
                modpack to layout
            }.onSuccess { (modpack, layout) ->
                mutableState.value = state.value.copy(
                    modpack = modpack,
                    layout = layout,
                    running = playCoordinator.activeSession(modpackId) != null
                )
                refresh()
            }.onFailure {
                mutableState.value = state.value.copy(localLoading = false)
                showError("加载Mod管理页失败", it)
            }
        }
    }

    private suspend fun refreshOnline(modpack: Modpack, files: List<ManagedModFile>) {
        mutableState.value = state.value.copy(onlineRefreshing = true, managePartialOnlineData = false)
        try {
            manager.refreshOnlineStages(modpack, files).collect { result ->
                mutableState.value = state.value.copy(
                    files = result.files,
                    onlineRefreshing = result.stage != ModRefreshStage.UPDATES,
                    managePartialOnlineData = state.value.managePartialOnlineData || result.partial
                )
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            mutableState.value = state.value.copy(onlineRefreshing = false, managePartialOnlineData = true)
            eventChannel.send(ModpackModEvent.Message("部分在线数据暂时不可用，结果可能不完整"))
        }
    }

    private suspend fun loadProjectVersions(project: UnifiedModProject) {
        val modpack = state.value.modpack ?: return
        runCatching {
            catalog.listFiles(
                project,
                ModFileFilter(
                    target = ModTarget(modpack.mcVer.mcVer, modpack.loader),
                    channels = state.value.selectedChannels
                )
            )
        }.onSuccess { versions ->
            mutableState.value = state.value.copy(selectedVersions = versions, detailLoading = false)
        }.onFailure {
            mutableState.value = state.value.copy(detailLoading = false)
            showError("加载Mod版本失败", it)
        }
    }

    private fun selectedFiles(): List<ManagedModFile> =
        state.value.files.filter { it.local.fileName in state.value.selectedFileNames }

    private fun taskAdded(submission: calebxzau.craftrdi.client.task.TaskSubmission) {
        mutableState.value = state.value.copy(selectedFileNames = emptySet())
        eventChannel.trySend(ModpackModEvent.TaskAdded)
        viewModelScope.launch {
            while (ClientTaskManager.entry(submission.runId)?.status?.isActive == true) delay(50)
            while (refreshJob?.isActive == true) delay(50)
            refresh()
        }
    }

    private fun showError(prefix: String, error: Throwable) {
        val message = "$prefix：${error.message ?: error::class.simpleName}"
        mutableState.value = state.value.copy(errorMessage = message)
        eventChannel.trySend(ModpackModEvent.Message(message))
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
