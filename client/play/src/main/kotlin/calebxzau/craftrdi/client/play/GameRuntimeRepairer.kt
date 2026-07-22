package calebxzau.craftrdi.client.play

import calebxzau.craftrdi.client.download.FileExpectation
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.game.CpuArch
import calebxzau.craftrdi.client.game.GameMetadataRepository
import calebxzau.craftrdi.client.game.GameRuntimeMetadata
import calebxzau.craftrdi.client.game.LaunchPlatform
import calebxzau.craftrdi.client.game.MojangDownloadArtifact
import calebxzau.craftrdi.client.game.MojangLibrary
import calebxzau.craftrdi.client.game.MojangRule
import calebxzau.craftrdi.client.game.MojangRuleAction
import calebxzau.craftrdi.client.game.MojangVersionManifest
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.client.game.McInstallationStore
import calebxzau.craftrdi.client.task.TaskContext
import calebxzau.craftrdi.client.task.TaskProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile

data class PreparedRuntime(
    val javaExecutable: Path,
    val metadata: GameRuntimeMetadata,
    val loaderManifest: MojangVersionManifest
)

fun interface RuntimePreparer {
    suspend fun prepare(
        modpack: Modpack,
        context: TaskContext,
        log: (String) -> Unit
    ): PreparedRuntime
}

class GameRuntimeRepairer(
    private val minecraftDir: Path,
    private val javaExecutable: Path,
    private val installationStore: McInstallationStore,
    private val metadataRepository: GameMetadataRepository,
    private val transfer: VerifiedFileTransfer,
    private val preferMirror: () -> Boolean
) : RuntimePreparer {
    private val platform = LaunchPlatform.detectHost()
    private val osVersion = System.getProperty("os.version").orEmpty()
    private val loaderProvisioner = LoaderRuntimeProvisioner(
        minecraftDir = minecraftDir,
        javaExecutable = javaExecutable,
        transfer = transfer,
        preferMirror = preferMirror
    )

    override suspend fun prepare(
        modpack: Modpack,
        context: TaskContext,
        log: (String) -> Unit
    ): PreparedRuntime {
        require(Files.isRegularFile(javaExecutable)) { "找不到当前Java：$javaExecutable" }
        require(modpack.mcVer.supportsCurrentJava(Runtime.version().feature())) {
            "${modpack.mcVer.mcVer}需要Java${modpack.mcVer.supportedJreVers.joinToString("或")}" 
        }

        val metadata = metadataRepository.load(modpack.mcVer)
        writeCanonicalMetadata(modpack, metadata)
        val roots = installationStore.list().getOrThrow()
            .sortedByDescending { it.lastSeenAt }
            .map { it.path.toAbsolutePath().normalize() }
            .filterNot { it == minecraftDir.toAbsolutePath().normalize() }
        ensureBaseClient(modpack, metadata, roots, context, log)
        val loaderManifest = ensureLoaderManifest(modpack, metadata, roots, context, log)
        val items = buildRepairItems(modpack, metadata, loaderManifest)
        repairItems(items, roots, context, log)
        extractNatives(modpack, items.filter { it.native }, context)
        verifyItems(items, context)
        return PreparedRuntime(javaExecutable, metadata, loaderManifest)
    }

    private suspend fun ensureBaseClient(
        modpack: Modpack,
        metadata: GameRuntimeMetadata,
        roots: List<Path>,
        context: TaskContext,
        log: (String) -> Unit
    ) {
        val artifact = metadata.manifest.downloads.client ?: error("缺少客户端jar元数据")
        val item = RuntimeRepairItem(
            relativePath = Path.of("versions", modpack.mcVer.mcVer, "${modpack.mcVer.mcVer}.jar"),
            expectation = artifact.expectation(zip = true),
            urls = clientJarUrls(modpack.mcVer.mcVer, artifact.url),
            kind = RuntimeFileKind.CLIENT
        )
        if (!transfer.isValid(
                minecraftDir.resolve(item.relativePath),
                item.expectation,
                checkCancelled = context::ensureActive
            )
        ) {
            repairItem(item, roots, context, log)
        }
    }

    private fun writeCanonicalMetadata(modpack: Modpack, metadata: GameRuntimeMetadata) {
        val versionDir = minecraftDir.resolve("versions").resolve(modpack.mcVer.mcVer)
        val manifest = versionDir.resolve("${modpack.mcVer.mcVer}.json")
        val indexId = metadata.manifest.assetIndex?.id ?: error("缺少asset index")
        val assetIndex = minecraftDir.resolve("assets/indexes/$indexId.json")
        writeTextAtomically(manifest, metadata.manifestText)
        writeTextAtomically(assetIndex, metadata.assetIndexText)
    }

    private suspend fun ensureLoaderManifest(
        modpack: Modpack,
        metadata: GameRuntimeMetadata,
        roots: List<Path>,
        context: TaskContext,
        log: (String) -> Unit
    ): MojangVersionManifest = loaderProvisioner.ensureInstalled(
        loaderVersion = modpack.mcVer.loaderVersions.getValue(modpack.loader),
        localRoots = roots,
        context = context,
        clientMappings = metadata.manifest.downloads.clientMappings,
        log = log
    )

    private fun buildRepairItems(
        modpack: Modpack,
        metadata: GameRuntimeMetadata,
        loaderManifest: MojangVersionManifest
    ): List<RuntimeRepairItem> {
        val items = mutableListOf<RuntimeRepairItem>()
        metadata.manifest.downloads.client?.let { artifact ->
            val relative = Path.of("versions", modpack.mcVer.mcVer, "${modpack.mcVer.mcVer}.jar")
            items += RuntimeRepairItem(
                relative,
                artifact.expectation(zip = true),
                clientJarUrls(modpack.mcVer.mcVer, artifact.url),
                RuntimeFileKind.CLIENT
            )
        }

        mergedLibraries(metadata.manifest.libraries, loaderManifest.libraries)
            .filter { rulesAllow(it.rules) && it.matchesNativeArchitecture() }
            .forEach { library ->
                library.mainArtifact()?.let { artifact ->
                    val path = artifact.path?.takeIf(String::isNotBlank)
                        ?: descriptorToLibraryPath(library.name)
                    val native = library.isNativeLibraryArtifact() && library.matchesNativeArchitecture()
                    items += RuntimeRepairItem(
                        relativePath = Path.of("libraries").resolve(path),
                        expectation = artifact.expectation(library.checksums.firstOrNull(), zip = true),
                        urls = libraryUrls(library, artifact, path),
                        kind = if (native) RuntimeFileKind.NATIVE else RuntimeFileKind.LIBRARY,
                        native = native,
                        excludes = if (native) listOf("META-INF/") + library.extract?.exclude.orEmpty()
                        else emptyList()
                    )
                }
                library.nativeArtifact()?.let { artifact ->
                    val path = artifact.path ?: return@let
                    items += RuntimeRepairItem(
                        relativePath = Path.of("libraries").resolve(path),
                        expectation = artifact.expectation(zip = true),
                        urls = libraryUrls(library, artifact, path),
                        kind = RuntimeFileKind.NATIVE,
                        native = true,
                        excludes = listOf("META-INF/") + library.extract?.exclude.orEmpty()
                    )
                }
            }

        metadata.assetIndex.objects.entries
            .groupBy { it.value.hash.lowercase(Locale.ROOT) }
            .values
            .forEach { entries ->
                val asset = entries.first().value
                val relative = Path.of("assets", "objects", asset.hash.substring(0, 2), asset.hash)
                items += RuntimeRepairItem(
                    relativePath = relative,
                    expectation = FileExpectation(asset.size, asset.hash),
                    urls = assetUrls(asset.hash),
                    kind = RuntimeFileKind.ASSET,
                    sourcePolicy = mergeAssetRepairSourcePolicy(entries.map { it.key })
                )
            }
        return items.distinctBy { it.relativePath }
    }

    private suspend fun repairItems(
        items: List<RuntimeRepairItem>,
        roots: List<Path>,
        context: TaskContext,
        log: (String) -> Unit
    ) {
        context.emit(TaskProgress("正在检查${items.size}个运行文件", "检查", totalUnits = items.size.toLong()))
        val checked = AtomicInteger()
        val checkSemaphore = Semaphore(PARALLELISM)
        val invalid = coroutineScope {
            items.map { item ->
                async(Dispatchers.IO) {
                    checkSemaphore.withPermit {
                        context.ensureActive()
                        val invalidItem = item.takeUnless {
                            transfer.isValid(
                                minecraftDir.resolve(item.relativePath),
                                item.expectation,
                                deep = true,
                                checkCancelled = context::ensureActive
                            )
                        }
                        val done = checked.incrementAndGet().toLong()
                        context.emit(
                            TaskProgress(
                                message = "已检查$done/${items.size}",
                                stage = "检查",
                                currentItem = item.relativePath.toString(),
                                completedUnits = done,
                                totalUnits = items.size.toLong()
                            )
                        )
                        invalidItem
                    }
                }
            }.awaitAll().filterNotNull()
        }
        if (invalid.isEmpty()) {
            context.emit(
                TaskProgress(
                    message = "运行文件完整",
                    stage = "检查",
                    completedUnits = items.size.toLong(),
                    totalUnits = items.size.toLong()
                )
            )
            return
        }
        log("[RDI] 发现${invalid.size}个文件需要修复或本地复用")
        val completed = AtomicInteger()
        val semaphore = Semaphore(PARALLELISM)
        coroutineScope {
            invalid.map { item ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        context.ensureActive()
                        repairItem(item, roots, context, log)
                        val done = completed.incrementAndGet().toLong()
                        context.emit(
                            TaskProgress(
                                message = "已修复$done/${invalid.size}",
                                stage = "修复",
                                currentItem = item.relativePath.toString(),
                                completedUnits = done,
                                totalUnits = invalid.size.toLong()
                            )
                        )
                    }
                }
            }.awaitAll()
        }
    }

    private suspend fun repairItem(
        item: RuntimeRepairItem,
        roots: List<Path>,
        context: TaskContext,
        log: (String) -> Unit
    ) {
        val target = minecraftDir.resolve(item.relativePath)
        for (root in roots) {
            context.ensureActive()
            val candidate = root.resolve(item.relativePath)
            if (Files.exists(target) && Files.exists(candidate) &&
                runCatching { Files.isSameFile(candidate, target) }.getOrDefault(false)
            ) continue
            if (!transfer.isValid(
                    candidate,
                    item.expectation,
                    checkCancelled = context::ensureActive
                )
            ) continue
            log("[RDI] 从本地实例复制${item.relativePath}")
            transfer.copyVerified(
                candidate,
                target,
                item.expectation,
                checkCancelled = context::ensureActive
            )
            return
        }
        when (item.sourcePolicy) {
            RepairSourcePolicy.NETWORK_ALLOWED -> {
                log("[RDI] 下载${item.relativePath}")
                transfer.downloadVerified(
                    urls = item.urls,
                    target = target,
                    expectation = item.expectation,
                    checkCancelled = context::ensureActive,
                    onRetry = { attempt, url, error ->
                        log("[RDI] 第${attempt}次下载失败：$url · ${error.message}")
                    }
                )
            }

            RepairSourcePolicy.LOCAL_ONLY -> {
                Files.deleteIfExists(target)
                log("[RDI] 可选资产无可信本地副本，保持缺失：${item.relativePath}")
            }

            RepairSourcePolicy.LOCAL_OR_EMPTY_OGG -> {
                if (!isEmptyOgg(target, context)) {
                    writeEmptyOgg(target)
                    log("[RDI] 声音资产无可信本地副本，使用静音OGG：${item.relativePath}")
                }
            }
        }
    }

    private fun extractNatives(modpack: Modpack, natives: List<RuntimeRepairItem>, context: TaskContext) {
        val instance = minecraftDir.resolve("versions").resolve(modpack.id.toString())
        val target = instance.resolve("natives")
        val staging = instance.resolve("natives.repairing")
        val backup = instance.resolve("natives.old")
        deleteTree(staging)
        if (Files.exists(backup)) {
            if (Files.exists(target)) deleteTree(backup)
            else Files.move(backup, target, StandardCopyOption.REPLACE_EXISTING)
        }
        Files.createDirectories(staging)
        try {
            natives.forEach { item ->
                context.ensureActive()
                ZipFile(minecraftDir.resolve(item.relativePath).toFile()).use { zip ->
                    zip.entries().asSequence()
                        .filterNot { it.isDirectory }
                        .filterNot { entry -> item.excludes.any(entry.name::startsWith) }
                        .forEach { entry ->
                            val output = staging.resolve(entry.name).normalize()
                            require(output.startsWith(staging)) { "非法native路径：${entry.name}" }
                            output.parent?.let { Files.createDirectories(it) }
                            zip.getInputStream(entry).use { input ->
                                Files.newOutputStream(output).use { outputStream ->
                                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                    while (true) {
                                        context.ensureActive()
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        outputStream.write(buffer, 0, read)
                                    }
                                }
                            }
                        }
                }
            }
            require(Files.list(staging).use { it.findAny().isPresent }) { "native解压结果为空" }
            if (Files.exists(target)) Files.move(target, backup, StandardCopyOption.REPLACE_EXISTING)
            try {
                moveReplacingAtomically(staging, target)
                deleteTree(backup)
            } catch (error: Exception) {
                deleteTree(target)
                if (Files.exists(backup)) Files.move(backup, target, StandardCopyOption.REPLACE_EXISTING)
                throw error
            }
        } finally {
            deleteTree(staging)
        }
    }

    private fun verifyItems(
        items: List<RuntimeRepairItem>,
        context: TaskContext
    ) {
        val failed = items.firstOrNull { item -> !isSatisfied(item, context) }
        check(failed == null) { "最终校验失败：${failed?.relativePath}" }
    }

    private fun isSatisfied(item: RuntimeRepairItem, context: TaskContext): Boolean {
        val target = minecraftDir.resolve(item.relativePath)
        if (transfer.isValid(
                target,
                item.expectation,
                deep = true,
                checkCancelled = context::ensureActive
            )
        ) return true
        return when (item.sourcePolicy) {
            RepairSourcePolicy.NETWORK_ALLOWED -> false
            RepairSourcePolicy.LOCAL_ONLY -> !Files.exists(target)
            RepairSourcePolicy.LOCAL_OR_EMPTY_OGG -> isEmptyOgg(target, context)
        }
    }

    private fun isEmptyOgg(target: Path, context: TaskContext): Boolean =
        transfer.isValid(
            target,
            EMPTY_OGG_EXPECTATION,
            checkCancelled = context::ensureActive
        )

    private fun writeEmptyOgg(target: Path) {
        target.parent?.let { Files.createDirectories(it) }
        requireNotNull(javaClass.classLoader.getResourceAsStream(EMPTY_OGG_RESOURCE)) {
            "缺少内置静音OGG：$EMPTY_OGG_RESOURCE"
        }.use { input ->
            Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun mergedLibraries(base: List<MojangLibrary>, override: List<MojangLibrary>): List<MojangLibrary> {
        val overrideByKey = override
            .filter { libraryKey(it) in classpathOverrideArtifacts }
            .associateBy(::libraryKey)
        val usedKeys = mutableSetOf<String>()
        return base.map { library ->
            val key = libraryKey(library)
            overrideByKey[key]?.also { usedKeys += key } ?: library
        } + override.filter { library ->
            val key = libraryKey(library)
            key !in usedKeys
        }
    }

    private fun libraryKey(library: MojangLibrary): String =
        library.name.split(':').take(2).joinToString(":")

    private fun MojangLibrary.mainArtifact(): MojangDownloadArtifact? {
        downloads.artifact?.let { return it }
        if (!downloads.classifiers.isNullOrEmpty() || !natives.isNullOrEmpty()) return null
        val path = descriptorToLibraryPath(name)
        return MojangDownloadArtifact(path = path, sha1 = checksums.firstOrNull().orEmpty())
    }

    private fun MojangLibrary.nativeArtifact(): MojangDownloadArtifact? {
        val classifier = natives?.get(platform.ruleOsName)?.replace("\${arch}", "64") ?: return null
        return downloads.classifiers?.get(classifier)
    }

    private fun MojangLibrary.isNativeLibraryArtifact(): Boolean =
        name.split(':').getOrNull(3)?.startsWith("natives-") == true

    private fun MojangLibrary.matchesNativeArchitecture(): Boolean {
        val classifier = name.split(':').getOrNull(3) ?: return true
        if (!classifier.startsWith("natives-")) return true
        val lower = classifier.lowercase(Locale.ROOT)
        return when {
            "arm64" in lower || "aarch64" in lower -> platform.arch == CpuArch.ARM64
            lower.endsWith("-x86") || "i386" in lower -> false
            else -> platform.arch == CpuArch.X64
        }
    }

    private fun rulesAllow(rules: List<MojangRule>?): Boolean {
        if (rules.isNullOrEmpty()) return true
        var allowed = false
        rules.forEach { rule ->
            if (rule.matchesHost()) allowed = rule.action == MojangRuleAction.allow
        }
        return allowed
    }

    private fun MojangRule.matchesHost(): Boolean {
        os?.name?.let { if (!it.equals(platform.ruleOsName, true)) return false }
        os?.arch?.lowercase(Locale.ROOT)?.let { expected ->
            val matches = when (expected) {
                "x86_64", "amd64", "x64" -> platform.arch == CpuArch.X64
                "aarch64", "arm64" -> platform.arch == CpuArch.ARM64
                else -> platform.rawArch.lowercase(Locale.ROOT).contains(expected)
            }
            if (!matches) return false
        }
        os?.version?.let { expected ->
            if (!runCatching { Regex(expected).containsMatchIn(osVersion) }.getOrDefault(false)) return false
        }
        return features.isNullOrEmpty()
    }

    private fun descriptorToLibraryPath(descriptor: String): String {
        val parts = descriptor.split("@", limit = 2)
        val coords = parts[0].split(":")
        require(coords.size >= 3) { "非法库坐标：$descriptor" }
        val group = coords[0].replace('.', '/')
        val artifact = coords[1]
        val version = coords[2]
        val classifier = coords.getOrNull(3)?.takeIf(String::isNotBlank)
        val extension = parts.getOrNull(1)?.ifBlank { null } ?: "jar"
        return buildString {
            append(group).append('/').append(artifact).append('/').append(version).append('/')
            append(artifact).append('-').append(version)
            if (classifier != null) append('-').append(classifier)
            append('.').append(extension)
        }
    }

    private fun MojangDownloadArtifact.expectation(
        fallbackSha1: String? = null,
        zip: Boolean = false
    ) = FileExpectation(
        size = size.takeIf { it > 0 } ?: -1,
        sha1 = sha1.ifBlank { fallbackSha1.orEmpty() },
        zip = zip
    )

    private fun libraryUrls(
        library: MojangLibrary,
        artifact: MojangDownloadArtifact,
        path: String
    ): List<String> {
        val official = artifact.url.ifBlank {
            val base = library.url?.trim().orEmpty().ifBlank {
                when {
                    path.startsWith("net/neoforged/") -> "https://maven.neoforged.net/releases"
                    path.startsWith("net/minecraftforge/") || path.startsWith("cpw/mods/") ->
                        "https://maven.minecraftforge.net"
                    else -> "https://libraries.minecraft.net"
                }
            }
            "${base.trimEnd('/')}/${path.trimStart('/')}"
        }
        return orderedUrls(official, "https://bmclapi2.bangbang93.com/maven/${path.trimStart('/')}")
    }

    private fun clientJarUrls(mcVersion: String, official: String): List<String> =
        orderedUrls(official, "https://bmclapi2.bangbang93.com/version/$mcVersion/client")

    private fun assetUrls(hash: String): List<String> = orderedUrls(
        "https://resources.download.minecraft.net/${hash.substring(0, 2)}/$hash",
        "https://bmclapi2.bangbang93.com/assets/${hash.substring(0, 2)}/$hash"
    )

    private fun orderedUrls(official: String?, mirror: String?): List<String> {
        val ordered = if (preferMirror()) listOf(mirror, official) else listOf(official, mirror)
        return ordered.mapNotNull { it?.takeIf(String::isNotBlank) }.distinct()
    }

    private fun writeTextAtomically(target: Path, text: String) {
        if (Files.isRegularFile(target) && Files.readString(target) == text) return
        target.parent?.let { Files.createDirectories(it) }
        val temporary = target.resolveSibling("${target.fileName}.part")
        Files.writeString(temporary, text)
        moveReplacingAtomically(temporary, target)
    }

    private fun deleteTree(path: Path) {
        if (!Files.exists(path)) return
        Files.walk(path).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private companion object {
        const val PARALLELISM = 8
        const val EMPTY_OGG_RESOURCE = "assets/empty.ogg"
        val EMPTY_OGG_EXPECTATION = FileExpectation(
            size = 4115,
            sha1 = "3ce0c3dcf4dbbd430aeafc42a9c75748feb4a312"
        )
        val classpathOverrideArtifacts = setOf(
            "com.google.code.gson:gson",
            "com.google.guava:guava",
            "commons-codec:commons-codec",
            "commons-io:commons-io",
            "commons-logging:commons-logging",
            "it.unimi.dsi:fastutil",
            "net.java.dev.jna:jna",
            "net.java.jinput:jinput",
            "net.sf.jopt-simple:jopt-simple",
            "org.apache.commons:commons-compress",
            "org.apache.commons:commons-lang3",
            "org.apache.httpcomponents:httpclient",
            "org.apache.httpcomponents:httpcore",
            "org.apache.logging.log4j:log4j-api",
            "org.apache.logging.log4j:log4j-core",
            "org.apache.logging.log4j:log4j-slf4j18-impl",
            "org.apache.logging.log4j:log4j-slf4j2-impl",
            "org.slf4j:slf4j-api"
        )
    }
}

private enum class RuntimeFileKind {
    CLIENT,
    LIBRARY,
    NATIVE,
    ASSET
}

private data class RuntimeRepairItem(
    val relativePath: Path,
    val expectation: FileExpectation,
    val urls: List<String>,
    val kind: RuntimeFileKind,
    val sourcePolicy: RepairSourcePolicy = RepairSourcePolicy.NETWORK_ALLOWED,
    val native: Boolean = false,
    val excludes: List<String> = emptyList()
)

internal enum class RepairSourcePolicy {
    NETWORK_ALLOWED,
    LOCAL_ONLY,
    LOCAL_OR_EMPTY_OGG
}

internal fun assetRepairSourcePolicy(path: String): RepairSourcePolicy {
    val normalized = path.lowercase(Locale.ROOT)
    if (normalized == "minecraft/resourcepacks/programmer_art.zip") {
        return RepairSourcePolicy.LOCAL_ONLY
    }
    if (normalized.startsWith("realms/")) {
        return if (normalized == "realms/lang/en_us.json") {
            RepairSourcePolicy.NETWORK_ALLOWED
        } else {
            RepairSourcePolicy.LOCAL_ONLY
        }
    }
    if (normalized.startsWith("minecraft/lang/")) {
        return if (normalized == "minecraft/lang/zh_cn.json" ||
            normalized == "minecraft/lang/zh_cn.lang"
        ) {
            RepairSourcePolicy.NETWORK_ALLOWED
        } else {
            RepairSourcePolicy.LOCAL_ONLY
        }
    }
    if (normalized.startsWith("minecraft/sounds/")) {
        val soundPath = normalized.removePrefix("minecraft/sounds/")
        val optionalSound = soundPath.startsWith("records/") ||
            soundPath.startsWith("music/") ||
            soundPath.startsWith("ambient/")
        if (optionalSound) {
            return if (normalized.endsWith(".ogg")) {
                RepairSourcePolicy.LOCAL_OR_EMPTY_OGG
            } else {
                RepairSourcePolicy.LOCAL_ONLY
            }
        }
    }
    return RepairSourcePolicy.NETWORK_ALLOWED
}

internal fun mergeAssetRepairSourcePolicy(paths: Iterable<String>): RepairSourcePolicy {
    val policies = paths.map(::assetRepairSourcePolicy)
    return when {
        policies.any { it == RepairSourcePolicy.NETWORK_ALLOWED } -> RepairSourcePolicy.NETWORK_ALLOWED
        policies.all { it == RepairSourcePolicy.LOCAL_OR_EMPTY_OGG } -> RepairSourcePolicy.LOCAL_OR_EMPTY_OGG
        else -> RepairSourcePolicy.LOCAL_ONLY
    }
}
