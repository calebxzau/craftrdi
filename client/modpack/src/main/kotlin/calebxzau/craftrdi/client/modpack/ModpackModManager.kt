package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.database.ModFileCacheEntry
import calebxzau.craftrdi.client.database.ModFileCacheStore
import calebxzau.craftrdi.client.database.ModUpdateCacheEntry
import calebxzau.craftrdi.client.database.ModUpdateCacheFilter
import calebxzau.craftrdi.client.database.ModUpdateCacheStore
import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.FileExpectation
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.download.calculateDigest
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.modcatalog.DependencyRequirement
import calebxzau.craftrdi.client.modcatalog.ModDependency
import calebxzau.craftrdi.client.modcatalog.ModDependencyTarget
import calebxzau.craftrdi.client.modcatalog.ModFile
import calebxzau.craftrdi.client.modcatalog.ModFileFilter
import calebxzau.craftrdi.client.modcatalog.ModFileRef
import calebxzau.craftrdi.client.modcatalog.ModPlatform
import calebxzau.craftrdi.client.modcatalog.ModProject
import calebxzau.craftrdi.client.modcatalog.ModProjectRef
import calebxzau.craftrdi.client.modcatalog.ModTarget
import calebxzau.craftrdi.client.modcatalog.ReleaseChannel
import calebxzau.craftrdi.client.modcatalog.UnifiedModCatalog
import calebxzau.craftrdi.client.modcatalog.UnifiedModProject
import calebxzau.craftrdi.client.task.ClientTaskManager
import calebxzau.craftrdi.client.task.Task
import calebxzau.craftrdi.client.task.TaskCancelledException
import calebxzau.craftrdi.client.task.TaskProgress
import calebxzau.craftrdi.client.task.TaskQueue
import calebxzau.craftrdi.client.task.TaskSubmission
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlin.uuid.Uuid

data class ManagedModFile(
    val local: LocalModFile,
    val installedFile: ModFile? = null,
    val platformFiles: List<ModFile> = emptyList(),
    val project: UnifiedModProject? = null,
    val latestFile: ModFile? = null,
    val cachedSummary: String? = null,
    val cachedIconUrl: String? = null,
    val cachedSha1: String? = null,
    val cachedMurmur2: Long? = null
) {
    val valid: Boolean
        get() = local.readable && (local.metadata.locallyRecognized || installedFile != null)

    val displayName: String
        get() = project?.name ?: local.displayName

    val version: String?
        get() = local.metadata.mods.firstOrNull()?.version ?: installedFile?.displayName

    val latestVersionLabel: String?
        get() {
            val latest = latestFile ?: return null
            val installed = installedFile
            latest.versionNumber?.let { return it }
            if (
                installed?.ref?.platform == ModPlatform.CURSEFORGE &&
                latest.ref.platform == ModPlatform.CURSEFORGE
            ) {
                simplifyCurseForgeVersions(installed.displayName, latest.displayName)
                    ?.let { return it.latest }
            }
            return latest.displayName
        }

    val updateAvailable: Boolean
        get() = installedFile != null && latestFile != null && latestFile.publishedAt.isAfter(installedFile.publishedAt)

    val downgradeAvailable: Boolean
        get() = installedFile != null && latestFile != null && installedFile.publishedAt.isAfter(latestFile.publishedAt)
}

internal data class SimplifiedModVersions(
    val current: String,
    val latest: String
)

internal fun simplifyCurseForgeVersions(currentName: String, latestName: String): SimplifiedModVersions? {
    val currentParts = currentName.replace(".jar", "")
        .split(VERSION_NAME_SEPARATOR)
        .filter(String::isNotBlank)
        .toMutableList()
    val latestParts = latestName.replace(".jar", "")
        .split(VERSION_NAME_SEPARATOR)
        .filter(String::isNotBlank)
        .toMutableList()
    var shortened = false

    currentParts.toList().forEach { part ->
        if (latestParts.remove(part)) {
            currentParts.remove(part)
            shortened = true
        }
    }

    if (!shortened || currentParts.isEmpty() || latestParts.isEmpty()) return null
    return SimplifiedModVersions(
        current = currentParts.joinToString("-"),
        latest = latestParts.joinToString("-")
    )
}

private val VERSION_NAME_SEPARATOR = Regex("""[-_+\s]+""")
private const val UPDATE_CACHE_TTL_MILLIS = 24L * 60 * 60 * 1_000

private data class CachedUpdate(
    val checkedAt: Long,
    val latest: ModFile?
)

private data class UpdateRefresh(
    val found: Map<ModFileRef, ModFile>,
    val partial: Boolean
)

private fun ModUpdateCacheEntry.decode(): CachedUpdate? = runCatching {
    CachedUpdate(
        checkedAt = checkedAt,
        latest = latestFileJson?.let(::decodeCachedModFile)
    )
}.getOrNull()

private fun ModUpdateCacheEntry.ref(): ModFileRef? = runCatching {
    ModFileRef(
        platform = ModPlatform.valueOf(platform),
        fileId = installedFileId
    )
}.getOrNull()

private fun ModFileFilter.toUpdateCacheFilter() = ModUpdateCacheFilter(
    minecraftVersion = target.minecraftVersion.trim(),
    loader = target.loader.name,
    channels = channels.map { it.name }.sorted().joinToString(",")
)

data class ModRefreshResult(
    val files: List<ManagedModFile>,
    val partial: Boolean,
    val stage: ModRefreshStage
)

enum class ModRefreshStage {
    PROJECTS,
    UPDATES
}

data class ModInstallPlan(
    val target: ModFile,
    val required: List<ModFile>,
    val optional: List<ModFile>,
    val tools: List<ModFile>,
    val reenableDependencies: List<ManagedModFile>,
    val dependencyReplacements: Map<ModFileRef, List<ManagedModFile>>,
    val conflicts: List<ManagedModFile>,
    val replacements: List<ManagedModFile>,
    val unresolvedRequired: List<ModDependency>
) {
    val installable: Boolean
        get() = unresolvedRequired.isEmpty()
}

enum class ModImportStatus {
    COMPATIBLE,
    UNKNOWN,
    INCOMPATIBLE,
    INVALID,
    CONFLICT
}

data class ModImportCandidate(
    val path: Path,
    val status: ModImportStatus,
    val message: String,
    val matchedFile: ModFile? = null,
    val replacements: List<ManagedModFile> = emptyList()
) {
    val targetFileName: String
        get() = if (replacements.isNotEmpty() && replacements.none { it.local.enabled }) {
            "${path.fileName}.disabled"
        } else {
            path.fileName.toString()
        }
}

data class ModImportPlan(
    val candidates: List<ModImportCandidate>,
    val required: List<ModFile> = emptyList(),
    val optional: List<ModFile> = emptyList(),
    val tools: List<ModFile> = emptyList(),
    val reenableDependencies: List<ManagedModFile> = emptyList(),
    val conflicts: List<ManagedModFile> = emptyList(),
    val dependencyReplacements: Map<ModFileRef, List<ManagedModFile>> = emptyMap(),
    val unresolvedRequired: List<ModDependency> = emptyList()
) {
    val importable: List<ModImportCandidate>
        get() = candidates.filter { it.status == ModImportStatus.COMPATIBLE || it.status == ModImportStatus.UNKNOWN }

    val hasUnknown: Boolean
        get() = candidates.any { it.status == ModImportStatus.UNKNOWN }

    val installable: Boolean
        get() = unresolvedRequired.isEmpty()
}

class ModpackModManager(
    private val fileService: ModpackModFileService,
    private val cacheStore: ModFileCacheStore,
    private val updateCacheStore: ModUpdateCacheStore,
    private val catalog: UnifiedModCatalog,
    private val transfer: VerifiedFileTransfer,
    private val taskQueue: TaskQueue = ClientTaskManager,
    private val isActive: (UUID) -> Boolean = { false },
    private val now: () -> Long = System::currentTimeMillis
) {
    suspend fun load(modpack: Modpack): Result<List<ManagedModFile>> = modResult {
        val local = fileService.scan(modpack.id).getOrThrow()
        val cacheByName = cacheStore.list(modpack.id).getOrThrow().associateBy(ModFileCacheEntry::fileName)
        local.map { file ->
            val cache = cacheByName[file.fileName]
                ?.takeIf { it.fileSize == file.size && it.modifiedAt == file.modifiedAt }
            val cachedFiles = cache?.toModFiles().orEmpty()
            ManagedModFile(
                local = file,
                installedFile = cachedFiles.preferredFile(),
                platformFiles = cachedFiles,
                project = cache?.let { localizeCachedProject(it) },
                cachedSummary = cache?.summary,
                cachedIconUrl = cache?.iconUrl,
                cachedSha1 = cache?.sha1,
                cachedMurmur2 = cache?.murmur2
            )
        }
    }

    private suspend fun localizeCachedProject(cache: ModFileCacheEntry): UnifiedModProject? {
        val cachedProject = cache.toUnifiedProject() ?: return null
        val localized = catalog.unify(cachedProject.projects)
        return localized.copy(
            nameOverride = localized.nameOverride ?: cachedProject.nameOverride,
            summaryOverride = localized.summaryOverride ?: cachedProject.summaryOverride,
            iconUrlOverride = localized.iconUrlOverride ?: cachedProject.iconUrlOverride
        )
    }

    fun refreshOnlineStages(modpack: Modpack, current: List<ManagedModFile>): Flow<ModRefreshResult> = flow {
        val needsMatch = current.filter { it.local.readable && it.installedFile == null }.map { it.local.path }
        val matches = if (needsMatch.isEmpty()) null else catalog.matchLocalFiles(needsMatch)
        var partial = matches?.platformFailures?.isNotEmpty() == true
        val matchedByPath = matches?.matched.orEmpty().associateBy { it.path }
        val cachedRefs = current.flatMapTo(linkedSetOf()) { managed ->
            if (matchedByPath[managed.local.path] != null) emptyList()
            else managed.platformFiles.ifEmpty { listOfNotNull(managed.installedFile) }.map(ModFile::ref)
        }
        val refreshedCachedFiles = mutableMapOf<ModFileRef, ModFile>()
        if (cachedRefs.isNotEmpty()) {
            try {
                val lookup = catalog.getFiles(cachedRefs)
                refreshedCachedFiles += lookup.found
                partial = partial || lookup.platformFailures.isNotEmpty()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                partial = true
            }
        }
        val installedCandidatesByName = current.associate { managed ->
            val matched = matchedByPath[managed.local.path]?.matches.orEmpty()
            managed.local.fileName to if (matched.isNotEmpty()) {
                matched
            } else {
                managed.platformFiles.ifEmpty { listOfNotNull(managed.installedFile) }
                    .map { refreshedCachedFiles[it.ref] ?: it }
            }
        }
        val installedByName = installedCandidatesByName.mapValues { (_, files) -> files.preferredFile() }
        val projectRefsByName = current.associate { managed ->
            val candidateRefs = installedCandidatesByName.getValue(managed.local.fileName).map(ModFile::project)
            val cachedRefs = managed.project?.projects.orEmpty().map(ModProject::ref)
            managed.local.fileName to (candidateRefs + cachedRefs).toSet()
        }
        val projectRefs = projectRefsByName.values.flatten().toSet()
        val refreshedProjects = mutableMapOf<ModProjectRef, ModProject>()
        if (projectRefs.isNotEmpty()) {
            try {
                val lookup = catalog.getProjects(projectRefs)
                refreshedProjects += lookup.found
                partial = partial || lookup.platformFailures.isNotEmpty()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                partial = true
            }
        }
        val projectsByName = current.associate { managed ->
            val projects = managed.project?.projects.orEmpty().associateBy(ModProject::ref).toMutableMap()
            projectRefsByName.getValue(managed.local.fileName).forEach { ref ->
                refreshedProjects[ref]?.let { projects[ref] = it }
            }
            managed.local.fileName to if (projects.isEmpty()) null else catalog.unify(projects.values.toList())
        }
        val projectsRefreshed = current.map { managed ->
            if (!managed.local.readable) return@map managed
            val installed = installedByName[managed.local.fileName]
            val project = projectsByName[managed.local.fileName]
            managed.copy(
                installedFile = installed,
                platformFiles = installedCandidatesByName.getValue(managed.local.fileName),
                project = project,
                latestFile = null,
                cachedSummary = project?.summary ?: managed.cachedSummary,
                cachedIconUrl = project?.platformIconUrls?.firstOrNull() ?: managed.cachedIconUrl
            )
        }
        saveCache(modpack.id, projectsRefreshed)
        emit(
            ModRefreshResult(
                files = projectsRefreshed,
                partial = partial,
                stage = ModRefreshStage.PROJECTS
            )
        )

        val updateFilter = ModFileFilter(
            target = ModTarget(modpack.mcVer.mcVer, modpack.loader),
            channels = setOf(ReleaseChannel.RELEASE)
        )
        val installedFiles = installedCandidatesByName.values.flatten().toSet()
        val updateRefresh = refreshUpdates(installedFiles, updateFilter)
        val updates = updateRefresh.found
        partial = partial || updateRefresh.partial
        val updated = projectsRefreshed.map { managed ->
            if (!managed.local.readable) return@map managed
            val latest = installedCandidatesByName.getValue(managed.local.fileName)
                .mapNotNull { updates[it.ref] }
                .preferredFile()
            managed.copy(latestFile = latest)
        }
        emit(
            ModRefreshResult(
                files = updated,
                partial = partial,
                stage = ModRefreshStage.UPDATES
            )
        )
    }

    private suspend fun refreshUpdates(
        installedFiles: Set<ModFile>,
        filter: ModFileFilter
    ): UpdateRefresh {
        if (installedFiles.isEmpty()) return UpdateRefresh(emptyMap(), partial = false)
        val cacheFilter = filter.toUpdateCacheFilter()
        val refreshTime = now()
        val installedByRef = installedFiles.associateBy(ModFile::ref)
        val cached = updateCacheStore.list(cacheFilter).getOrDefault(emptyList())
            .mapNotNull { entry -> entry.ref()?.let { ref -> entry.decode()?.let { ref to it } } }
            .filter { (ref) -> ref in installedByRef }
            .toMap()
        val fresh = cached.filterValues { it.checkedAt >= refreshTime - UPDATE_CACHE_TTL_MILLIS }
        val found = linkedMapOf<ModFileRef, ModFile>()
        fresh.forEach { (ref, value) -> value.latest?.let { found[ref] = it } }
        val remoteFiles = installedFiles.filterTo(linkedSetOf()) { it.ref !in fresh }
        if (remoteFiles.isEmpty()) return UpdateRefresh(found, partial = false)

        try {
            val lookup = catalog.getUpdates(remoteFiles, filter)
            found += lookup.found
            val failedPlatforms = lookup.platformFailures.keys
            remoteFiles.filter { it.ref.platform in failedPlatforms }.forEach { installed ->
                cached[installed.ref]?.latest?.let { found[installed.ref] = it }
            }
            val entries = remoteFiles.filter { it.ref.platform !in failedPlatforms }.map { installed ->
                ModUpdateCacheEntry(
                    platform = installed.ref.platform.name,
                    installedFileId = installed.ref.fileId,
                    filter = cacheFilter,
                    latestFileJson = lookup.found[installed.ref]?.let(::encodeCachedModFile),
                    checkedAt = refreshTime
                )
            }
            updateCacheStore.upsert(entries)
            return UpdateRefresh(found, partial = failedPlatforms.isNotEmpty())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            remoteFiles.forEach { installed ->
                cached[installed.ref]?.latest?.let { found[installed.ref] = it }
            }
            return UpdateRefresh(found, partial = true)
        }
    }

    suspend fun createInstallPlan(
        modpack: Modpack,
        target: ModFile,
        installed: List<ManagedModFile>
    ): Result<ModInstallPlan> = modResult {
        val required = linkedMapOf<ModFileRef, ModFile>()
        val optional = linkedMapOf<ModFileRef, ModFile>()
        val tools = linkedMapOf<ModFileRef, ModFile>()
        val unresolved = mutableListOf<ModDependency>()
        val visited = hashSetOf(target.ref)

        suspend fun resolve(file: ModFile) {
            file.dependencies.forEach { dependency ->
                when (dependency.requirement) {
                    DependencyRequirement.REQUIRED -> {
                        val resolved = resolveDependency(dependency, modpack)
                        if (resolved == null) {
                            unresolved += dependency
                        } else if (visited.add(resolved.ref)) {
                            required[resolved.ref] = resolved
                            resolve(resolved)
                        }
                    }
                    DependencyRequirement.OPTIONAL -> resolveDependency(dependency, modpack)?.let {
                        optional[it.ref] = it
                    }
                    DependencyRequirement.TOOL -> resolveDependency(dependency, modpack)?.let {
                        tools[it.ref] = it
                    }
                    DependencyRequirement.INCOMPATIBLE,
                    DependencyRequirement.EMBEDDED,
                    DependencyRequirement.INCLUDED -> Unit
                }
            }
        }
        resolve(target)
        val installedRefs = installed.mapNotNull { it.installedFile?.ref }.toSet()
        val installedProjects = installed.mapNotNull { it.installedFile?.project }.toSet()
        val identities = mutableMapOf<ModProjectRef, String?>()
        suspend fun identity(projectRef: ModProjectRef): String? {
            if (projectRef in identities) return identities[projectRef]
            val value = catalog.getProject(projectRef)?.let { catalog.identityKey(it) }
            identities[projectRef] = value
            return value
        }
        val installedIdentities = mutableMapOf<String, String>()
        installed.forEach { managed ->
            managed.installedFile?.project?.let { projectRef ->
                identity(projectRef)?.let { value -> installedIdentities[managed.local.fileName] = value }
            }
        }
        suspend fun sameMod(managed: ManagedModFile, file: ModFile): Boolean {
            val installedFile = managed.installedFile ?: return false
            if (installedFile.project == file.project) return true
            val installedIdentity = installedIdentities[managed.local.fileName] ?: return false
            return installedIdentity == identity(file.project)
        }
        val reenableDependencies = required.values.flatMap { dependency ->
            installed.filter { managed ->
                !managed.local.enabled && (
                    managed.installedFile?.ref == dependency.ref || sameMod(managed, dependency)
                )
            }
        }.distinctBy { it.local.fileName }
        val dependencyReplacements = linkedMapOf<ModFileRef, List<ManagedModFile>>()
        (required.values + optional.values).forEach { dependency ->
            installed.filter { managed ->
                managed.installedFile?.ref != dependency.ref && sameMod(managed, dependency)
            }.takeIf { it.isNotEmpty() }?.let { replacements ->
                dependencyReplacements[dependency.ref] = replacements
            }
        }
        val conflicts = mutableListOf<ManagedModFile>()
        (listOf(target) + required.values).flatMap(ModFile::dependencies)
            .filter { it.requirement == DependencyRequirement.INCOMPATIBLE }
            .forEach { dependency ->
                val dependencyIdentity = when (val dependencyTarget = dependency.target) {
                    is ModDependencyTarget.File -> catalog.getFile(dependencyTarget.ref)?.project?.let { identity(it) }
                    is ModDependencyTarget.Project -> identity(dependencyTarget.ref)
                }
                installed.filterTo(conflicts) { managed ->
                    val exactMatch = when (val dependencyTarget = dependency.target) {
                        is ModDependencyTarget.File -> dependencyTarget.ref in installedRefs &&
                            managed.installedFile?.ref == dependencyTarget.ref
                        is ModDependencyTarget.Project -> dependencyTarget.ref in installedProjects &&
                            managed.installedFile?.project == dependencyTarget.ref
                    }
                    exactMatch || dependencyIdentity != null &&
                        installedIdentities[managed.local.fileName] == dependencyIdentity
                }
            }
        val replacements = installed.filter { managed ->
            managed.installedFile?.ref != target.ref && sameMod(managed, target)
        }
        ModInstallPlan(
            target = target,
            required = required.values.filterNot { dependency ->
                dependency.ref in installedRefs || installed.any { sameMod(it, dependency) }
            },
            optional = optional.values.filterNot { dependency ->
                dependency.ref in installedRefs || installed.any { sameMod(it, dependency) }
            },
            tools = tools.values.toList(),
            reenableDependencies = reenableDependencies,
            dependencyReplacements = dependencyReplacements,
            conflicts = conflicts.distinctBy { it.local.fileName },
            replacements = replacements,
            unresolvedRequired = unresolved
        )
    }

    fun setEnabled(modpackId: UUID, files: List<ManagedModFile>, enabled: Boolean): Result<TaskSubmission> =
        submitMutation(modpackId, if (enabled) "启用Mod" else "停用Mod") { context ->
            if (enabled) {
                val selectedNames = files.mapTo(hashSetOf()) { it.local.fileName }
                val existingIds = fileService.scan(modpackId).getOrThrow()
                    .filter { it.enabled && it.fileName !in selectedNames }
                    .flatMapTo(hashSetOf()) { it.metadata.mods.map(DeclaredMod::id) }
                val selectedIds = hashSetOf<String>()
                files.forEach { file ->
                    file.local.metadata.mods.forEach { mod ->
                        require(mod.id !in existingIds && selectedIds.add(mod.id)) {
                            "Mod ID冲突：${mod.id}"
                        }
                    }
                }
            }
            runBatch(files, context) { file ->
                require(file.valid || !enabled) { "无效JAR不能启用：${file.local.fileName}" }
                fileService.setEnabled(modpackId, file.local.fileName, enabled).getOrThrow()
            }
        }

    fun delete(modpackId: UUID, files: List<ManagedModFile>): Result<TaskSubmission> =
        submitMutation(modpackId, "删除Mod") { context ->
            runBatch(files, context) { file ->
                fileService.delete(modpackId, file.local.fileName).getOrThrow()
            }
        }

    suspend fun createImportPlan(modpack: Modpack, files: List<Path>): ModImportPlan {
        val existing = fileService.scan(modpack.id).getOrDefault(emptyList())
        val installed = load(modpack).getOrDefault(emptyList())
        val existingNames = existing.mapTo(hashSetOf()) { it.localFileName() }
        val metadata = files.associateWith { path -> runCatching { fileService.readMetadata(path) } }
        val readable = metadata.filter { (path, result) ->
            Files.isRegularFile(path) && path.fileName.toString().endsWith(".jar", ignoreCase = true) && result.isSuccess
        }.keys.toList()
        val matches = try {
            catalog.matchLocalFiles(readable)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            null
        }
        val matchedByPath = matches?.matched.orEmpty().associateBy { it.path }
        val importedIds = hashSetOf<String>()
        val installedIdentity = installed.mapNotNull { managed ->
            managed.project?.preferred?.let { project -> catalog.identityKey(project) }?.let { it to managed }
        }.groupBy({ it.first }, { it.second })

        val candidates = files.map { path ->
                val fileName = path.fileName.toString()
                val parsed = metadata.getValue(path)
                val parsedMetadata = parsed.getOrNull()
                val modIds = parsedMetadata?.mods.orEmpty().map(DeclaredMod::id).toSet()
                val matchedFiles = matchedByPath[path]?.matches.orEmpty()
                val matched = matchedFiles
                    .filter { it.compatibleWith(modpack) }
                    .preferredFile()
                    ?: matchedFiles.preferredFile()
                val matchedProject = matched?.let { file ->
                    try {
                        catalog.getProject(file.project)
                    } catch (cancellation: CancellationException) {
                        throw cancellation
                    } catch (_: Exception) {
                        null
                    }
                }
                val matchedIdentity = matchedProject?.let { catalog.identityKey(it) }
                val replacements = matched?.let { file ->
                    (installed.filter { managed -> managed.installedFile?.project == file.project } +
                        matchedIdentity?.let { installedIdentity[it] }.orEmpty()).distinctBy { it.local.fileName }
                }.orEmpty()
                val conflictingEnabledIds = installed.any { managed ->
                    managed.local.enabled && managed !in replacements &&
                        managed.local.metadata.mods.any { it.id in modIds }
                }
                when {
                    !Files.isRegularFile(path) || !fileName.endsWith(".jar", ignoreCase = true) ->
                        ModImportCandidate(path, ModImportStatus.INVALID, "不是JAR文件")
                    parsed.isFailure ->
                        ModImportCandidate(path, ModImportStatus.INVALID, "无法读取JAR")
                    parsedMetadata?.locallyRecognized != true && matched == null ->
                        ModImportCandidate(path, ModImportStatus.INVALID, "无法识别为Mod或FML组件")
                    parsedMetadata != null && parsedMetadata.loaders.isNotEmpty() &&
                        modpack.loader !in parsedMetadata.loaders ->
                        ModImportCandidate(
                            path,
                            ModImportStatus.INCOMPATIBLE,
                            "JAR元数据不支持${modpack.loader.name}",
                            matched,
                            replacements
                        )
                    parsedMetadata?.supportsMinecraft(modpack.mcVer.mcVer) == false ->
                        ModImportCandidate(
                            path,
                            ModImportStatus.INCOMPATIBLE,
                            "JAR元数据不支持Minecraft ${modpack.mcVer.mcVer}",
                            matched,
                            replacements
                        )
                    fileName.lowercase() in existingNames &&
                        replacements.none { it.local.fileName.equals(fileName, ignoreCase = true) } ->
                        ModImportCandidate(path, ModImportStatus.CONFLICT, "同名文件已存在")
                    conflictingEnabledIds || modIds.any { it in importedIds } ->
                        ModImportCandidate(path, ModImportStatus.CONFLICT, "与已启用或本批次JAR存在重复Mod ID")
                    else -> {
                        importedIds += modIds
                        when {
                            matched == null -> ModImportCandidate(path, ModImportStatus.UNKNOWN, "无法确认兼容性")
                            matched.minecraftVersions.isNotEmpty() && modpack.mcVer.mcVer !in matched.minecraftVersions ->
                                ModImportCandidate(
                                    path,
                                    ModImportStatus.INCOMPATIBLE,
                                    "不支持Minecraft ${modpack.mcVer.mcVer}",
                                    matched,
                                    replacements
                                )
                            matched.loaders.isNotEmpty() && modpack.loader !in matched.loaders ->
                                ModImportCandidate(
                                    path,
                                    ModImportStatus.INCOMPATIBLE,
                                    "不支持${modpack.loader.name}",
                                    matched,
                                    replacements
                                )
                            else -> ModImportCandidate(path, ModImportStatus.COMPATIBLE, "兼容", matched, replacements)
                        }
                    }
                }
            }
        val dependencyPlans = candidates.mapNotNull { candidate ->
            candidate.matchedFile
                ?.takeIf { candidate.status == ModImportStatus.COMPATIBLE }
                ?.let { createInstallPlan(modpack, it, installed).getOrThrow() }
        }
        return ModImportPlan(
            candidates = candidates,
            required = dependencyPlans.flatMap(ModInstallPlan::required).distinctBy(ModFile::ref),
            optional = dependencyPlans.flatMap(ModInstallPlan::optional).distinctBy(ModFile::ref),
            tools = dependencyPlans.flatMap(ModInstallPlan::tools).distinctBy(ModFile::ref),
            reenableDependencies = dependencyPlans.flatMap(ModInstallPlan::reenableDependencies)
                .distinctBy { it.local.fileName },
            conflicts = dependencyPlans.flatMap(ModInstallPlan::conflicts).distinctBy { it.local.fileName },
            dependencyReplacements = dependencyPlans.flatMap { it.dependencyReplacements.entries }
                .groupBy({ it.key }, { it.value })
                .mapValues { (_, values) -> values.flatten().distinctBy { it.local.fileName } },
            unresolvedRequired = dependencyPlans.flatMap(ModInstallPlan::unresolvedRequired)
        )
    }

    fun importFiles(
        modpack: Modpack,
        plan: ModImportPlan,
        allowUnknown: Boolean,
        selectedOptional: Set<ModFileRef>,
        disableConflicts: Boolean
    ): Result<TaskSubmission> = submitMutation(modpack.id, "导入Mod") { context ->
        require(plan.installable) { "存在无法解析的必需依赖" }
        val files = plan.candidates.filter { candidate ->
            candidate.status == ModImportStatus.COMPATIBLE ||
                allowUnknown && candidate.status == ModImportStatus.UNKNOWN
        }.map(ModImportCandidate::path)
        require(files.isNotEmpty()) { "没有可导入的Mod" }
        val disabledConflicts = mutableListOf<ManagedModFile>()
        var importedAny = false
        try {
            if (disableConflicts) {
                plan.conflicts.filter { it.local.enabled }.forEach { conflict ->
                    fileService.setEnabled(modpack.id, conflict.local.fileName, false).getOrThrow()
                    disabledConflicts += conflict
                }
            } else {
                require(plan.conflicts.none { it.local.enabled }) { "存在冲突Mod" }
            }
            plan.reenableDependencies.forEach { dependency ->
                fileService.setEnabled(modpack.id, dependency.local.fileName, true).getOrThrow()
            }
            val dependencies = (plan.required + plan.optional.filter { it.ref in selectedOptional })
                .distinctBy(ModFile::ref)
            dependencies.forEachIndexed { index, dependency ->
                val replacements = plan.dependencyReplacements[dependency.ref].orEmpty()
                val installedName = installFile(
                    modpack.id,
                    dependency,
                    enabled = true,
                    replaceableFileNames = replacements.mapTo(hashSetOf()) { it.local.fileName },
                    context = context,
                    index = index,
                    total = dependencies.size + files.size
                )
                replacements.forEach { old ->
                    if (!old.local.fileName.equals(installedName, ignoreCase = true)) {
                        fileService.delete(modpack.id, old.local.fileName).getOrThrow()
                    }
                }
            }
            val replaceableFileNames = plan.candidates.filter { it.path in files }
                .flatMap(ModImportCandidate::replacements)
                .mapTo(hashSetOf()) { it.local.fileName }
            val targetFileNames = plan.candidates.filter { it.path in files }
                .associate { it.path to it.targetFileName }
            val selectedCandidates = plan.candidates.filter { it.path in files }.associateBy(ModImportCandidate::path)
            val results = fileService.importFiles(
                modpack.id,
                files,
                replaceableFileNames,
                targetFileNames,
                context::ensureActive
            )
            val successes = mutableListOf<String>()
            val failures = mutableListOf<String>()
            results.forEachIndexed { index, result ->
                val candidate = selectedCandidates.getValue(files[index])
                context.emit(
                    TaskProgress(
                        message = "正在导入",
                        stage = "导入",
                        currentItem = files[index].fileName.toString(),
                        completedUnits = (dependencies.size + index + 1).toLong(),
                        totalUnits = (dependencies.size + files.size).toLong()
                    )
                )
                result.exceptionOrNull()?.let { error ->
                    failures += "${files[index].fileName}: ${error.message}"
                    return@forEachIndexed
                }
                val importedName = candidate.targetFileName
                try {
                    candidate.replacements.forEach { old ->
                        if (!old.local.fileName.equals(importedName, ignoreCase = true)) {
                            fileService.delete(modpack.id, old.local.fileName).getOrThrow()
                        }
                    }
                } catch (error: Exception) {
                    if (candidate.replacements.none { it.local.fileName.equals(importedName, ignoreCase = true) }) {
                        fileService.delete(modpack.id, importedName)
                    }
                    failures += "${files[index].fileName}: ${error.message ?: "替换旧版本失败"}"
                    return@forEachIndexed
                }
                importedAny = true
                successes += files[index].fileName.toString()
            }
            if (failures.isNotEmpty()) {
                error("成功：${successes.joinToString().ifEmpty { "无" }}\n失败：${failures.joinToString("；")}")
            }
        } catch (error: Exception) {
            if (!importedAny) restoreConflicts(modpack.id, disabledConflicts)
            throw error
        }
    }

    fun install(
        modpack: Modpack,
        plan: ModInstallPlan,
        selectedOptional: Set<ModFileRef>,
        disableConflicts: Boolean
    ): Result<TaskSubmission> = installPlans(
        modpack = modpack,
        plans = listOf(plan),
        selectedOptional = selectedOptional,
        disableConflicts = disableConflicts
    )

    fun installPlans(
        modpack: Modpack,
        plans: List<ModInstallPlan>,
        selectedOptional: Set<ModFileRef> = emptySet(),
        disableConflicts: Boolean = false
    ): Result<TaskSubmission> = submitMutation(modpack.id, if (plans.size == 1) "安装Mod" else "批量更新Mod") { context ->
        require(plans.isNotEmpty()) { "没有要安装的Mod" }
        require(plans.all(ModInstallPlan::installable)) { "存在无法解析的必需依赖" }
        val successes = mutableListOf<String>()
        val failures = mutableListOf<String>()
        val completedFiles = hashSetOf<ModFileRef>()
        val disabledConflictNames = hashSetOf<String>()
        plans.forEachIndexed { index, plan ->
            context.ensureActive()
            try {
                executeInstallPlan(
                    modpack = modpack,
                    plan = plan,
                    selectedOptional = selectedOptional,
                    disableConflicts = disableConflicts,
                    context = context,
                    planIndex = index,
                    planCount = plans.size,
                    completedFiles = completedFiles,
                    disabledConflictNames = disabledConflictNames
                )
                successes += plan.target.displayName
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (cancellation: TaskCancelledException) {
                throw cancellation
            } catch (error: Exception) {
                failures += "${plan.target.displayName}: ${error.message ?: "失败"}"
            }
        }
        if (failures.isNotEmpty()) {
            error("成功：${successes.joinToString().ifEmpty { "无" }}\n失败：${failures.joinToString("；")}")
        }
    }

    fun active(modpackId: UUID): Boolean = taskQueue.activeEntry(dedupeKey(modpackId)) != null

    fun dependentsOf(target: ManagedModFile, installed: List<ManagedModFile>): List<ManagedModFile> {
        val installedFile = target.installedFile ?: return emptyList()
        val ref = installedFile.ref
        val project = installedFile.project
        return installed.filter { candidate ->
            candidate.local.enabled && candidate.local.fileName != target.local.fileName &&
                candidate.installedFile?.dependencies.orEmpty().any { dependency ->
                    dependency.requirement == DependencyRequirement.REQUIRED && when (val value = dependency.target) {
                        is ModDependencyTarget.File -> value.ref == ref
                        is ModDependencyTarget.Project -> value.ref == project
                    }
                }
        }
    }

    private suspend fun resolveDependency(dependency: ModDependency, modpack: Modpack): ModFile? =
        when (val target = dependency.target) {
            is ModDependencyTarget.File -> catalog.getFile(target.ref)
            is ModDependencyTarget.Project -> {
                val modTarget = ModTarget(modpack.mcVer.mcVer, modpack.loader)
                val project = catalog.resolveProject(target.ref, modTarget) ?: return null
                catalog.listFiles(
                    project,
                    ModFileFilter(modTarget)
                ).firstOrNull()
            }
        }

    private suspend fun installFile(
        modpackId: UUID,
        file: ModFile,
        enabled: Boolean,
        replaceableFileNames: Set<String>,
        context: calebxzau.craftrdi.client.task.TaskContext,
        index: Int,
        total: Int
    ): String {
        val download = catalog.resolveDownload(file)
        val fileName = if (enabled) download.fileName else "${download.fileName}.disabled"
        val target = fileService.modsDirectory(modpackId).resolve(fileName)
        val staging = target.resolveSibling(".${target.fileName}.${Uuid.generateV7()}.installing")
        require(Files.notExists(target) || fileName in replaceableFileNames) {
            "文件名冲突：$fileName"
        }
        context.emit(
            TaskProgress(
                message = "正在下载${file.displayName}",
                stage = "下载",
                currentItem = file.fileName,
                completedUnits = index.toLong(),
                totalUnits = total.toLong()
            )
        )
        try {
            transfer.downloadVerified(
                urls = listOf(download.url),
                target = staging,
                expectation = FileExpectation(
                    size = file.fileSize,
                    digest = download.expectedDigest,
                    zip = true
                ),
                checkCancelled = context::ensureActive,
                onProgress = { progress ->
                    context.emit(
                        TaskProgress(
                            message = "正在下载${file.displayName}",
                            stage = "下载",
                            currentItem = file.fileName,
                            completedUnits = progress.transferredBytes,
                            totalUnits = progress.totalBytes
                        )
                    )
                }
            )
            val metadata = fileService.readMetadata(staging)
            if (enabled) {
                val existingIds = fileService.scan(modpackId).getOrThrow()
                    .filter { it.enabled && it.fileName !in replaceableFileNames }
                    .flatMapTo(hashSetOf()) { it.metadata.mods.map(DeclaredMod::id) }
                metadata.mods.firstOrNull { it.id in existingIds }?.let { duplicate ->
                    error("Mod ID冲突：${duplicate.id}")
                }
            }
            moveReplacing(staging, target)
        } finally {
            Files.deleteIfExists(staging)
        }
        return fileName
    }

    private suspend fun executeInstallPlan(
        modpack: Modpack,
        plan: ModInstallPlan,
        selectedOptional: Set<ModFileRef>,
        disableConflicts: Boolean,
        context: calebxzau.craftrdi.client.task.TaskContext,
        planIndex: Int,
        planCount: Int,
        completedFiles: MutableSet<ModFileRef>,
        disabledConflictNames: MutableSet<String>
    ) {
        val disabledConflicts = mutableListOf<ManagedModFile>()
        try {
            if (disableConflicts) {
                plan.conflicts.filter {
                    it.local.enabled && it.local.fileName !in disabledConflictNames
                }.forEach { conflict ->
                    fileService.setEnabled(modpack.id, conflict.local.fileName, false).getOrThrow()
                    disabledConflicts += conflict
                    disabledConflictNames += conflict.local.fileName
                }
            } else {
                require(plan.conflicts.none { it.local.enabled }) { "存在冲突Mod" }
            }
            plan.reenableDependencies.forEach { dependency ->
                fileService.setEnabled(modpack.id, dependency.local.fileName, true).getOrThrow()
            }
            val dependencies = (plan.required + plan.optional.filter { it.ref in selectedOptional })
                .distinctBy(ModFile::ref)
            val operations = dependencies.map { dependency ->
                InstallOperation(
                    file = dependency,
                    enabled = true,
                    replacements = plan.dependencyReplacements[dependency.ref].orEmpty()
                )
            } + InstallOperation(
                file = plan.target,
                enabled = plan.replacements.isEmpty() || plan.replacements.any { it.local.enabled },
                replacements = plan.replacements
            )
            operations.distinctBy { it.file.ref }.filterNot { it.file.ref in completedFiles }
                .forEachIndexed { operationIndex, operation ->
                context.ensureActive()
                val installedName = installFile(
                    modpackId = modpack.id,
                    file = operation.file,
                    enabled = operation.enabled,
                    replaceableFileNames = operation.replacements.mapTo(hashSetOf()) { it.local.fileName },
                    context = context,
                    index = planIndex * operations.size + operationIndex,
                    total = planCount * operations.size
                )
                try {
                    operation.replacements.forEach { old ->
                        if (!old.local.fileName.equals(installedName, ignoreCase = true)) {
                            fileService.delete(modpack.id, old.local.fileName).getOrThrow()
                        }
                    }
                } catch (error: Exception) {
                    if (operation.replacements.none { it.local.fileName.equals(installedName, ignoreCase = true) }) {
                        fileService.delete(modpack.id, installedName)
                    }
                    throw error
                }
                completedFiles += operation.file.ref
            }
        } catch (cancellation: CancellationException) {
            restoreConflicts(modpack.id, disabledConflicts)
            disabledConflictNames -= disabledConflicts.map { it.local.fileName }.toSet()
            throw cancellation
        } catch (cancellation: TaskCancelledException) {
            restoreConflicts(modpack.id, disabledConflicts)
            disabledConflictNames -= disabledConflicts.map { it.local.fileName }.toSet()
            throw cancellation
        } catch (error: Exception) {
            restoreConflicts(modpack.id, disabledConflicts)
            disabledConflictNames -= disabledConflicts.map { it.local.fileName }.toSet()
            throw error
        }
    }

    private fun moveReplacing(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun submitMutation(
        modpackId: UUID,
        title: String,
        action: suspend (calebxzau.craftrdi.client.task.TaskContext) -> Unit
    ): Result<TaskSubmission> = runCatching {
        check(!isActive(modpackId)) { "整合包正在运行，无法修改Mod" }
        check(taskQueue.activeEntry(ModpackDeleter.deletionDedupeKey(modpackId)) == null) {
            "整合包正在删除，无法修改Mod"
        }
        val submission = taskQueue.submit(Task.Leaf(title, action = action), dedupeKey(modpackId))
        check(submission.submitted) { "该整合包已有Mod任务正在执行" }
        submission
    }

    private suspend fun runBatch(
        files: List<ManagedModFile>,
        context: calebxzau.craftrdi.client.task.TaskContext,
        action: (ManagedModFile) -> Unit
    ) {
        val failures = mutableListOf<String>()
        val successes = mutableListOf<String>()
        files.forEachIndexed { index, file ->
            context.ensureActive()
            runCatching { action(file) }
                .onSuccess { successes += file.local.fileName }
                .onFailure { error -> failures += "${file.local.fileName}: ${error.message ?: "失败"}" }
            context.emit(
                TaskProgress(
                    message = "已处理${index + 1}/${files.size}",
                    stage = "处理",
                    currentItem = file.local.fileName,
                    completedUnits = (index + 1).toLong(),
                    totalUnits = files.size.toLong()
                )
            )
        }
        if (failures.isNotEmpty()) {
            error("成功：${successes.joinToString().ifEmpty { "无" }}\n失败：${failures.joinToString("；")}")
        }
    }

    private fun restoreConflicts(modpackId: UUID, conflicts: List<ManagedModFile>) {
        conflicts.forEach { conflict ->
            val disabledName = "${conflict.local.fileName}.disabled"
            fileService.setEnabled(modpackId, disabledName, true)
        }
    }

    private suspend fun saveCache(modpackId: UUID, files: List<ManagedModFile>) {
        val entries = files.map { file ->
            val installed = file.installedFile
            val alternate = file.platformFiles.firstOrNull { it.ref != installed?.ref }
            val project = file.project
            ModFileCacheEntry(
                modpackId = modpackId,
                fileName = file.local.fileName,
                fileSize = file.local.size,
                modifiedAt = file.local.modifiedAt,
                sha1 = file.cachedSha1 ?: file.local.path.calculateDigest(DigestAlgorithm.SHA1),
                murmur2 = file.cachedMurmur2
                    ?: file.local.path.calculateDigest(DigestAlgorithm.CURSEFORGE_MURMUR2).toLong(),
                displayName = file.displayName,
                version = file.version,
                summary = project?.summary ?: file.cachedSummary,
                iconUrl = project?.platformIconUrls?.firstOrNull() ?: file.cachedIconUrl,
                platform = installed?.ref?.platform?.name,
                projectId = installed?.project?.projectId,
                projectSlug = project?.preferred?.slug,
                projectName = project?.preferred?.name,
                fileId = installed?.ref?.fileId,
                checkedAt = now(),
                alternatePlatform = alternate?.ref?.platform?.name,
                alternateProjectId = alternate?.project?.projectId,
                alternateFileId = alternate?.ref?.fileId
            )
        }
        cacheStore.replace(modpackId, entries).getOrThrow()
    }

    private fun ModFileCacheEntry.toModFiles(): List<ModFile> = listOfNotNull(
        toModFile(platform, projectId, fileId),
        toModFile(alternatePlatform, alternateProjectId, alternateFileId)
    )

    private fun ModFileCacheEntry.toModFile(
        platformName: String?,
        projectId: String?,
        fileId: String?
    ): ModFile? {
        val platform = platformName?.let(ModPlatform::valueOf) ?: return null
        projectId ?: return null
        fileId ?: return null
        return ModFile(
            ref = ModFileRef(platform, fileId),
            project = ModProjectRef(platform, projectId),
            displayName = version ?: displayName,
            fileName = fileName.removeSuffix(".disabled"),
            releaseChannel = ReleaseChannel.RELEASE,
            publishedAt = java.time.Instant.ofEpochMilli(checkedAt),
            fileSize = fileSize,
            minecraftVersions = emptySet(),
            loaders = emptySet(),
            expectedDigest = calebxzau.craftrdi.client.download.ExpectedDigest(DigestAlgorithm.SHA1, sha1),
            dependencies = emptyList()
        )
    }

    private fun ModFileCacheEntry.toUnifiedProject(): UnifiedModProject? {
        val platform = platform?.let(ModPlatform::valueOf) ?: return null
        val projectId = projectId ?: return null
        val slug = projectSlug ?: return null
        val project = ModProject(
            ref = ModProjectRef(platform, projectId),
            slug = slug,
            name = projectName ?: displayName,
            summary = summary.orEmpty(),
            iconUrl = iconUrl,
            downloadCount = 0,
            updatedAt = java.time.Instant.ofEpochMilli(checkedAt)
        )
        return UnifiedModProject(
            preferred = project,
            projects = listOf(project),
            nameOverride = displayName.takeIf { it != project.name }
        )
    }

    private fun List<ModFile>.preferredFile(): ModFile? =
        firstOrNull { it.ref.platform == ModPlatform.MODRINTH } ?: firstOrNull()

    private fun ModFile.compatibleWith(modpack: Modpack): Boolean =
        (minecraftVersions.isEmpty() || modpack.mcVer.mcVer in minecraftVersions) &&
            (loaders.isEmpty() || modpack.loader in loaders)

    private fun LocalModFile.localFileName(): String = fileName.lowercase()

    private data class InstallOperation(
        val file: ModFile,
        val enabled: Boolean,
        val replacements: List<ManagedModFile>
    )

    companion object {
        fun dedupeKey(modpackId: UUID): String = "modpack-mod:$modpackId"
    }
}

private inline fun <T> modResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancellation: CancellationException) {
    throw cancellation
} catch (error: Exception) {
    Result.failure(error)
}
