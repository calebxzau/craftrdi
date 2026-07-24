package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import net.peanuuutz.tomlkt.Toml
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.jar.Attributes
import java.util.jar.Manifest
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import kotlin.io.path.name

private const val MOD_JAR_SUFFIX = ".jar"
private const val MOD_DISABLED_SUFFIX = ".disabled"

data class DeclaredMod(
    val id: String,
    val name: String,
    val version: String?
)

data class ModJarMetadata(
    val mods: List<DeclaredMod>,
    val metadataPath: String?,
    val loaders: Set<ModLoader> = emptySet(),
    val minecraftVersionRange: String? = null,
    val fmlModType: String? = null,
    val iconBytes: ByteArray? = null
) {
    val locallyRecognized: Boolean
        get() = mods.isNotEmpty() || fmlModType in FML_COMPONENT_TYPES

    fun supportsMinecraft(version: String): Boolean? = minecraftVersionRange?.supportsVersion(version)
}

data class LocalModFile(
    val path: Path,
    val fileName: String,
    val enabled: Boolean,
    val size: Long,
    val modifiedAt: Long,
    val metadata: ModJarMetadata,
    val error: String? = null,
    val duplicateModIds: Set<String> = emptySet()
) {
    val readable: Boolean
        get() = error == null

    val valid: Boolean
        get() = readable && metadata.locallyRecognized

    val displayName: String
        get() = metadata.mods.firstOrNull()?.name
            ?: fileName.removeSuffix(MOD_DISABLED_SUFFIX).removeSuffix(MOD_JAR_SUFFIX)
}

class ModpackModFileService(
    private val versionsDirectory: Path
) {
    fun containsEnabledMod(modpackId: UUID, modId: String): Result<Boolean> = runCatching {
        val directory = modsDirectory(modpackId)
        if (!Files.isDirectory(directory)) return@runCatching false
        Files.list(directory).use { paths ->
            paths.filter { Files.isRegularFile(it) && it.name.endsWith(MOD_JAR_SUFFIX, ignoreCase = true) }
                .anyMatch { path -> Files.newInputStream(path).use { archiveContainsMod(it, modId) } }
        }
    }

    fun scan(modpackId: UUID): Result<List<LocalModFile>> = runCatching {
        val directory = modsDirectory(modpackId)
        if (!Files.isDirectory(directory)) return@runCatching emptyList()
        val scanned = Files.list(directory).use { paths ->
            paths.filter { Files.isRegularFile(it) && it.name.isManagedModFile() }
                .map { path -> readFile(path) }
                .sorted(compareBy<LocalModFile, String>(String.CASE_INSENSITIVE_ORDER) { it.fileName })
                .toList()
        }
        val duplicateIds = scanned.asSequence()
            .filter { it.enabled && it.valid }
            .flatMap { file -> file.metadata.mods.map { it.id to file.fileName } }
            .groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }
            .keys
        scanned.map { file ->
            file.copy(duplicateModIds = file.metadata.mods.map(DeclaredMod::id).filterTo(linkedSetOf()) { it in duplicateIds })
        }
    }

    fun setEnabled(modpackId: UUID, fileName: String, enabled: Boolean): Result<String> = runCatching {
        val source = resolve(modpackId, fileName)
        require(Files.isRegularFile(source)) { "找不到Mod文件：$fileName" }
        val targetName = when {
            enabled && fileName.endsWith(MOD_DISABLED_SUFFIX, ignoreCase = true) ->
                fileName.dropLast(MOD_DISABLED_SUFFIX.length)
            !enabled && !fileName.endsWith(MOD_DISABLED_SUFFIX, ignoreCase = true) ->
                "$fileName$MOD_DISABLED_SUFFIX"
            else -> return@runCatching fileName
        }
        val target = resolve(modpackId, targetName)
        require(Files.notExists(target)) { "目标文件已存在：$targetName" }
        Files.move(source, target)
        targetName
    }

    fun delete(modpackId: UUID, fileName: String): Result<Unit> = runCatching {
        val file = resolve(modpackId, fileName)
        require(Files.isRegularFile(file)) { "找不到Mod文件：$fileName" }
        Files.delete(file)
    }

    fun importFiles(
        modpackId: UUID,
        files: List<Path>,
        replaceableFileNames: Set<String> = emptySet(),
        targetFileNames: Map<Path, String> = emptyMap(),
        checkCancelled: () -> Unit = {}
    ): List<Result<String>> {
        val directory = modsDirectory(modpackId)
        Files.createDirectories(directory)
        return files.map { source ->
            try {
                require(Files.isRegularFile(source) && source.name.endsWith(MOD_JAR_SUFFIX, ignoreCase = true)) {
                    "不是JAR文件：${source.name}"
                }
                readMetadata(source)
                val targetName = targetFileNames[source] ?: source.name
                val target = directory.resolve(targetName)
                require(Files.notExists(target) || targetName in replaceableFileNames) {
                    "文件已存在：$targetName"
                }
                val temporary = target.resolveSibling("${target.fileName}.part")
                try {
                    Files.newInputStream(source).use { input ->
                        Files.newOutputStream(temporary).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                checkCancelled()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    Files.deleteIfExists(temporary)
                }
                Result.success(targetName)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }

    fun modsDirectory(modpackId: UUID): Path =
        versionsDirectory.resolve(modpackId.toString()).resolve("mods")

    fun readMetadata(path: Path): ModJarMetadata = ZipFile(path.toFile()).use { zip ->
        val manifest = zip.getEntry(MANIFEST_PATH)?.let { manifestEntry ->
            zip.getInputStream(manifestEntry).use(::Manifest)
        }
        val fmlModType = manifest
            ?.mainAttributes
            ?.getValue(FML_MOD_TYPE_ATTRIBUTE)
            ?.trim()
            ?.uppercase()
            ?.takeIf(String::isNotEmpty)
        val jarVersion = manifest
            ?.mainAttributes
            ?.getValue(Attributes.Name.IMPLEMENTATION_VERSION)
            ?.trim()
            ?.takeIf(String::isNotEmpty)
        val entry = METADATA_PATHS.firstNotNullOfOrNull(zip::getEntry)
            ?: zip.getEntry(LEGACY_METADATA_PATH)
            ?: return@use ModJarMetadata(
                mods = emptyList(),
                metadataPath = if (fmlModType == null) null else MANIFEST_PATH,
                fmlModType = fmlModType
            )
        val text = zip.getInputStream(entry).bufferedReader().use { it.readText() }
        if (entry.name == LEGACY_METADATA_PATH) {
            val legacy = parseLegacyMetadata(text)
            ModJarMetadata(
                mods = legacy.mods,
                metadataPath = entry.name,
                loaders = setOf(ModLoader.forge, ModLoader.cleanroom),
                fmlModType = fmlModType,
                iconBytes = zip.readIcon(legacy.logoFile)
            )
        } else {
            val toml = MODS_TOML.decodeFromString(ModsTomlMetadata.serializer(), text)
            ModJarMetadata(
                mods = toml.mods.map { mod ->
                    DeclaredMod(
                        id = mod.modId,
                        name = mod.displayName ?: mod.modId,
                        version = mod.version.resolveJarVersion(jarVersion)
                    )
                },
                metadataPath = entry.name,
                loaders = when (entry.name) {
                    "META-INF/neoforge.mods.toml" -> setOf(ModLoader.neoforge)
                    else -> setOf(ModLoader.forge)
                },
                minecraftVersionRange = toml.dependencies.values.asSequence()
                    .flatten()
                    .firstOrNull { it.modId == "minecraft" }
                    ?.versionRange,
                fmlModType = fmlModType,
                iconBytes = zip.readIcon(toml.mods.firstNotNullOfOrNull(ModsTomlMod::logoFile))
            )
        }
    }

    private fun readFile(path: Path): LocalModFile {
        val metadata = runCatching { readMetadata(path) }
        return LocalModFile(
            path = path,
            fileName = path.name,
            enabled = !path.name.endsWith(MOD_DISABLED_SUFFIX, ignoreCase = true),
            size = Files.size(path),
            modifiedAt = Files.getLastModifiedTime(path).toMillis(),
            metadata = metadata.getOrDefault(ModJarMetadata(emptyList(), null)),
            error = metadata.exceptionOrNull()?.message
        )
    }

    private fun archiveContainsMod(input: InputStream, modId: String): Boolean =
        ZipInputStream(input).use { archive ->
            var found = false
            while (!found) {
                val entry = archive.nextEntry ?: break
                when {
                    entry.name in METADATA_PATHS -> {
                        val metadata = MODS_TOML.decodeFromString(
                            ModsTomlMetadata.serializer(),
                            archive.bufferedReader().readText()
                        )
                        found = metadata.mods.any { it.modId == modId }
                    }
                    entry.name.startsWith(JARJAR_DIRECTORY) &&
                        entry.name.endsWith(MOD_JAR_SUFFIX, ignoreCase = true) -> {
                        found = archive.readBytes().inputStream().use { archiveContainsMod(it, modId) }
                    }
                }
            }
            found
        }

    private fun parseLegacyMetadata(text: String): LegacyMetadata {
        val root = Json.parseToJsonElement(text)
        val entries = when (root) {
            is JsonArray -> root
            is JsonObject -> root["modList"] as? JsonArray ?: JsonArray(listOf(root))
            else -> return LegacyMetadata(emptyList(), null)
        }
        val objects = entries.mapNotNull { it as? JsonObject }
        val mods = objects.mapNotNull { objectValue ->
            val id = objectValue["modid"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            DeclaredMod(
                id = id,
                name = objectValue["name"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank) ?: id,
                version = objectValue["version"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
            )
        }
        val logoFile = objects.firstNotNullOfOrNull { objectValue ->
            objectValue["logoFile"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
        }
        return LegacyMetadata(mods, logoFile)
    }

    private fun ZipFile.readIcon(path: String?): ByteArray? {
        val entry = path?.trim()?.removePrefix("/")?.takeIf(String::isNotEmpty)?.let(::getEntry) ?: return null
        if (entry.isDirectory || entry.size > MAX_ICON_BYTES) return null
        return getInputStream(entry).use { it.readNBytes(MAX_ICON_BYTES + 1) }
            .takeIf { it.size <= MAX_ICON_BYTES }
    }

    private fun String?.resolveJarVersion(jarVersion: String?): String? {
        val version = this?.takeIf(String::isNotBlank) ?: return null
        if (FILE_JAR_VERSION !in version) return version
        return jarVersion?.let { version.replace(FILE_JAR_VERSION, it) }
    }

    private fun resolve(modpackId: UUID, fileName: String): Path {
        val safeName = fileName.trim()
        require(safeName.isNotEmpty() && Path.of(safeName).fileName.toString() == safeName) {
            "无效的文件名：$fileName"
        }
        require(safeName.isManagedModFile()) { "不是Mod文件：$fileName" }
        return modsDirectory(modpackId).resolve(safeName)
    }

    private fun String.isManagedModFile(): Boolean =
        endsWith(MOD_JAR_SUFFIX, ignoreCase = true) ||
            endsWith("$MOD_JAR_SUFFIX$MOD_DISABLED_SUFFIX", ignoreCase = true)

    private companion object {
        val MODS_TOML = Toml { ignoreUnknownKeys = true }
        val METADATA_PATHS = listOf("META-INF/neoforge.mods.toml", "META-INF/mods.toml")
        const val LEGACY_METADATA_PATH = "mcmod.info"
        const val JARJAR_DIRECTORY = "META-INF/jarjar/"
        const val MANIFEST_PATH = "META-INF/MANIFEST.MF"
        const val FML_MOD_TYPE_ATTRIBUTE = "FMLModType"
        const val FILE_JAR_VERSION = "\${file.jarVersion}"
        const val DEFAULT_BUFFER_SIZE = 64 * 1024
        const val MAX_ICON_BYTES = 4 * 1024 * 1024
    }

    private data class LegacyMetadata(val mods: List<DeclaredMod>, val logoFile: String?)
}

private fun String.supportsVersion(version: String): Boolean? {
    if ('$' in this) return null
    val ranges = VERSION_RANGE.findAll(this).toList()
    if (ranges.isEmpty()) return null
    return ranges.any { match ->
        val lower = match.groupValues[2].trim()
        val upper = match.groupValues[3].trim()
        if (upper.isEmpty() && ',' !in match.value) {
            version.compareMinecraftVersion(lower) == 0
        } else {
            val lowerComparison = lower.takeIf(String::isNotEmpty)?.let(version::compareMinecraftVersion)
            val upperComparison = upper.takeIf(String::isNotEmpty)?.let(version::compareMinecraftVersion)
            (lowerComparison == null || lowerComparison > 0 || lowerComparison == 0 && match.groupValues[1] == "[") &&
                (upperComparison == null || upperComparison < 0 || upperComparison == 0 && match.groupValues[4] == "]")
        }
    }
}

private val FML_COMPONENT_TYPES = setOf("MOD", "LIBRARY", "GAMELIBRARY", "LANGPROVIDER")

private fun String.compareMinecraftVersion(other: String): Int {
    val left = split('.', '-', '_')
    val right = other.split('.', '-', '_')
    repeat(maxOf(left.size, right.size)) { index ->
        val leftPart = left.getOrNull(index) ?: "0"
        val rightPart = right.getOrNull(index) ?: "0"
        val comparison = (leftPart.toIntOrNull() to rightPart.toIntOrNull()).let { (leftNumber, rightNumber) ->
            if (leftNumber != null && rightNumber != null) leftNumber.compareTo(rightNumber)
            else leftPart.compareTo(rightPart, ignoreCase = true)
        }
        if (comparison != 0) return comparison
    }
    return 0
}

private val VERSION_RANGE = Regex("(\\[|\\()([^,\\]\\)]*)(?:,([^\\]\\)]*))?(\\]|\\))")
