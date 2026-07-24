package calebxzau.craftrdi.client.game

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

internal class ManifestLaunchResolver(
    private val request: GameLaunchRequest
) {
    private val json = Json {
        ignoreUnknownKeys = true
    }
    private val platform = request.platform
    private val osVersion = request.osVersion
    private val launcherFeatures = launcherFeatures(request)
    private val librariesDir = request.installation.librariesDir
    private val versionsDir = request.installation.versionsDir

    fun createPlan(): GameLaunchPlan {
        if (!Files.isRegularFile(request.installation.javaExecutable)) {
            fail(GameLaunchError.MissingJavaExecutable(request.installation.javaExecutable))
        }
        val baseManifestPath = versionsDir
            .resolve(request.mcVersion.mcVer)
            .resolve("${request.mcVersion.mcVer}.json")
        val loaderManifestPath = versionsDir
            .resolve(request.loaderVersion.dirName)
            .resolve("${request.loaderVersion.dirName}.json")
        val baseManifest = readManifest(baseManifestPath)
        val loaderManifest = readManifest(loaderManifestPath).copy(id = request.versionId)
        val mainClass = loaderManifest.mainClass
            ?: baseManifest.mainClass
            ?: fail(GameLaunchError.MissingMainClass(request.versionId))

        validateNatives()

        val rawJvmArgs = baseManifest.resolveJvmArgumentList() + loaderManifest.resolveJvmArgumentList()
        val classpath = buildLaunchClasspath(baseManifest, loaderManifest, rawJvmArgs)
        val classpathText = classpath.joinToString(File.pathSeparator) { it.toAbsolutePath().toString() }
        val tokenValues = tokenValues(baseManifest, classpathText)
        val jvmArgs = buildJvmArgs(rawJvmArgs, tokenValues, classpathText)
        val gameArgs = resolveLaunchGameArguments(baseManifest, loaderManifest)
            .map { it.replaceLaunchTokens(tokenValues) }
            .also(::ensureNoUnresolvedTokens)
        val command = listOf(request.installation.javaExecutable.toString()) + jvmArgs + mainClass + gameArgs

        return GameLaunchPlan(
            command = command,
            workingDir = request.installation.instanceDir,
            mainClass = mainClass,
            jvmArgs = jvmArgs,
            gameArgs = gameArgs,
            classpath = classpath
        )
    }

    private fun readManifest(path: Path): MojangVersionManifest {
        if (!Files.isRegularFile(path)) fail(GameLaunchError.MissingManifest(path))
        return try {
            json.decodeFromString(MojangVersionManifest.serializer(), Files.readString(path))
        } catch (e: Exception) {
            fail(GameLaunchError.InvalidManifest(path, e.message ?: e::class.simpleName.orEmpty()))
        }
    }

    private fun validateNatives() {
        val nativesDir = request.installation.instanceDir.resolve("natives")
        if (!Files.isDirectory(nativesDir)) fail(GameLaunchError.MissingNatives(nativesDir))
        Files.list(nativesDir).use { entries ->
            if (!entries.findAny().isPresent) fail(GameLaunchError.MissingNatives(nativesDir))
        }
    }

    private fun buildJvmArgs(
        rawJvmArgs: List<String>,
        tokenValues: Map<String, String>,
        classpathText: String
    ): List<String> {
        val declaresClasspath = rawJvmArgs.any {
            it == "-cp" || it == "-classpath" || it.contains("\${classpath}")
        }
        val processed = rawJvmArgs
            .map { it.replaceLaunchTokens(tokenValues) }
            .toMutableList()
        if (!declaresClasspath && classpathText.isNotBlank()) {
            processed += "-cp"
            processed += classpathText
        }
        processed += "-Xmx${request.maxMemoryMb}M"
        processed += utf8LoggingJvmArgs
        processed += request.extraJvmArgs
        ensureNoUnresolvedTokens(processed)
        return processed
    }

    private fun tokenValues(
        manifest: MojangVersionManifest,
        classpath: String
    ): Map<String, String> {
        val windowSize = request.windowSize
        val quickPlay = request.quickPlay
        return mapOf(
            "auth_player_name" to request.account.username,
            "auth_uuid" to request.account.uuid.replace("-", ""),
            "auth_access_token" to request.account.accessToken,
            "auth_xuid" to request.account.xuid,
            "clientid" to request.account.clientId,
            "user_type" to request.account.userType,
            "version_type" to "CraftRDI",
            "version_name" to request.versionId,
            "game_directory" to request.installation.instanceDir.toAbsolutePath().toString(),
            "assets_root" to request.installation.assetsDir.toAbsolutePath().toString(),
            "assets_index_name" to (manifest.assets ?: manifest.assetIndex?.id ?: manifest.id),
            "natives_directory" to request.installation.instanceDir.resolve("natives").toAbsolutePath().toString(),
            "library_directory" to librariesDir.toAbsolutePath().toString(),
            "libraries_directory" to librariesDir.toAbsolutePath().toString(),
            "launcher_name" to request.launcherName,
            "launcher_version" to request.launcherVersion,
            "classpath" to classpath,
            "classpath_separator" to File.pathSeparator,
            "resolution_width" to (windowSize?.width?.toString().orEmpty()),
            "resolution_height" to (windowSize?.height?.toString().orEmpty()),
            "quickPlayPath" to (quickPlay?.path.orEmpty()),
            "quickPlaySingleplayer" to (quickPlay?.singleplayer.orEmpty()),
            "quickPlayMultiplayer" to (quickPlay?.multiplayer.orEmpty()),
            "quickPlayRealms" to (quickPlay?.realms.orEmpty())
        )
    }

    private fun resolveLaunchGameArguments(
        manifest: MojangVersionManifest,
        loaderManifest: MojangVersionManifest
    ): List<String> {
        if (!loaderManifest.minecraftArguments.isNullOrBlank()) {
            return loaderManifest.resolveGameArgumentList()
        }
        return manifest.resolveGameArgumentList() + loaderManifest.resolveGameArgumentList()
    }

    private fun MojangVersionManifest.resolveGameArgumentList(): List<String> {
        val modernArgs = resolveArgumentList(arguments.game)
        if (modernArgs.isNotEmpty()) return modernArgs
        return minecraftArguments
            ?.trim()
            ?.split(Regex("\\s+"))
            ?.filter { it.isNotBlank() }
            ?: emptyList()
    }

    private fun MojangVersionManifest.resolveJvmArgumentList(): List<String> =
        resolveArgumentList(arguments.jvm)

    private fun resolveArgumentList(source: List<JsonElement>): List<String> {
        val args = mutableListOf<String>()
        val ruleListSerializer = ListSerializer(MojangRule.serializer())
        source.forEach { element ->
            when (element) {
                is JsonPrimitive -> element.contentOrNull?.let(args::add)
                is JsonObject -> {
                    val rules = element["rules"]?.let { json.decodeFromJsonElement(ruleListSerializer, it) }
                    if (!rulesAllow(rules)) return@forEach
                    when (val value = element["value"]) {
                        is JsonPrimitive -> value.contentOrNull?.let(args::add)
                        is JsonArray -> value.forEach { item ->
                            if (item is JsonPrimitive) item.contentOrNull?.let(args::add)
                        }

                        else -> {}
                    }
                }

                else -> {}
            }
        }
        return args
    }

    private fun buildLaunchClasspath(
        manifest: MojangVersionManifest,
        loaderManifest: MojangVersionManifest,
        rawJvmArgs: List<String>
    ): List<Path> {
        val libraryPaths = mergedLaunchLibraries(manifest.libraries, loaderManifest.libraries)
            .mapNotNull { library ->
                library.classpathArtifactPath()?.let(librariesDir::resolve)
            }
        val missingLibraries = libraryPaths.filterNot { Files.isRegularFile(it) }
        if (missingLibraries.isNotEmpty()) fail(GameLaunchError.MissingLibraries(missingLibraries))

        val existingVersionJars = if (loaderManifest.isBootstrapModuleLaunch(rawJvmArgs)) {
            emptyList()
        } else {
            val candidates = resolveLaunchVersionJarCandidates(manifest, loaderManifest)
            candidates.filter { Files.isRegularFile(it) }
                .ifEmpty { fail(GameLaunchError.MissingVersionJar(candidates)) }
        }

        val additionalClasspath = request.additionalClasspath.map { path ->
            path.toAbsolutePath().normalize()
        }
        if (additionalClasspath.any { !Files.isRegularFile(it) || !it.fileName.toString().endsWith(".jar", ignoreCase = true) }) {
            fail(GameLaunchError.InvalidAdditionalClasspath(additionalClasspath))
        }
        return (libraryPaths + existingVersionJars + additionalClasspath)
            .distinctBy { it.toAbsolutePath().normalize() }
    }

    private fun resolveLaunchVersionJarCandidates(
        manifest: MojangVersionManifest,
        loaderManifest: MojangVersionManifest
    ): List<Path> {
        val versionNames = linkedSetOf<String>()
        versionNames += request.versionId
        versionNames += request.loaderVersion.dirName
        loaderManifest.id.takeIf(String::isNotBlank)?.let(versionNames::add)
        loaderManifest.jar?.takeIf(String::isNotBlank)?.let(versionNames::add)
        loaderManifest.inheritsFrom?.takeIf(String::isNotBlank)?.let(versionNames::add)
        manifest.jar?.takeIf(String::isNotBlank)?.let(versionNames::add)
        manifest.id.takeIf(String::isNotBlank)?.let(versionNames::add)
        return versionNames.flatMap { name ->
            listOf(
                versionsDir.resolve(name).resolve("$name.jar"),
                versionsDir.resolve(request.loaderVersion.dirName).resolve("$name.jar"),
                versionsDir.resolve(request.mcVersion.mcVer).resolve("$name.jar")
            )
        }.distinct()
    }

    private fun MojangVersionManifest.isBootstrapModuleLaunch(rawJvmArgs: List<String>): Boolean {
        if (mainClass != "cpw.mods.bootstraplauncher.BootstrapLauncher") return false
        return "-p" in rawJvmArgs && "ALL-MODULE-PATH" in rawJvmArgs
    }

    private fun mergedLaunchLibraries(
        baseLibraries: List<MojangLibrary>,
        overrideLibraries: List<MojangLibrary>
    ): List<MojangLibrary> {
        val filteredBase = baseLibraries.filter { rulesAllow(it.rules) }
        val filteredOverride = overrideLibraries.filter { rulesAllow(it.rules) }
        val overrideByKey = filteredOverride
            .mapNotNull { library -> classpathOverrideKey(library)?.let { it to library } }
            .toMap()
        val usedOverrideKeys = mutableSetOf<String>()
        return (filteredBase.map { library ->
            val key = classpathOverrideKey(library)
            if (key == null) {
                library
            } else {
                overrideByKey[key]?.also { usedOverrideKeys += key } ?: library
            }
        } + filteredOverride.filter { library ->
            val key = classpathOverrideKey(library)
            key == null || key !in usedOverrideKeys
        }).filter { it.matchesNativeArchitecture() }
    }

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

    private fun classpathOverrideKey(library: MojangLibrary): String? {
        val coords = library.name.split(':')
        if (coords.size < 2) return null
        return "${coords[0]}:${coords[1]}".takeIf { it in classpathOverrideArtifacts }
    }

    private fun MojangLibrary.classpathArtifactPath(): String? {
        downloads.artifact?.path?.takeIf { it.isNotBlank() }?.let { return it }
        if (!downloads.classifiers.isNullOrEmpty() || !natives.isNullOrEmpty()) return null
        return descriptorToLibraryPath(name)
    }

    private fun descriptorToLibraryPath(descriptor: String): String {
        val parts = descriptor.split("@", limit = 2)
        val coords = parts[0].split(":")
        if (coords.size < 3) fail(GameLaunchError.InvalidLibraryDescriptor(descriptor))
        val group = coords[0].replace('.', '/')
        val artifact = coords[1]
        val version = coords[2]
        val classifier = coords.getOrNull(3)?.takeIf { it.isNotBlank() }
        val extension = parts.getOrNull(1)?.ifBlank { null } ?: "jar"
        val fileName = buildString {
            append(artifact).append('-').append(version)
            if (classifier != null) append('-').append(classifier)
            append('.').append(extension)
        }
        return "$group/$artifact/$version/$fileName"
    }

    private fun rulesAllow(rules: List<MojangRule>?): Boolean {
        if (rules.isNullOrEmpty()) return true
        var allowed = false
        rules.forEach { rule ->
            if (rule.matchesHost()) {
                allowed = rule.action == MojangRuleAction.allow
            }
        }
        return allowed
    }

    private fun MojangRule.matchesHost(): Boolean {
        os?.let { spec ->
            spec.name?.let { expected ->
                if (!platform.ruleOsName.equals(expected, ignoreCase = true)) return false
            }
            spec.arch?.lowercase(Locale.ROOT)?.let { expected ->
                val matches = when (expected) {
                    "x86_64", "amd64", "x64" -> platform.arch == CpuArch.X64
                    "aarch64", "arm64" -> platform.arch == CpuArch.ARM64
                    "x86", "i386", "i686" -> false
                    else -> platform.rawArch.lowercase(Locale.ROOT).contains(expected)
                }
                if (!matches) return false
            }
            spec.version?.let { expected ->
                val matches = runCatching { Regex(expected).containsMatchIn(osVersion) }
                    .getOrElse { osVersion.contains(expected, ignoreCase = true) }
                if (!matches) return false
            }
        }
        val requiredFeatures = features ?: return true
        return requiredFeatures.all { (feature, expected) -> launcherFeatures[feature] == expected }
    }

    private fun String.replaceLaunchTokens(values: Map<String, String>): String =
        launchTokenRegex.replace(this) { match ->
            values[match.groupValues[1]] ?: match.value
        }

    private fun ensureNoUnresolvedTokens(values: List<String>) {
        val unresolved = values
            .flatMap { value -> launchTokenRegex.findAll(value).map { it.value }.toList() }
            .distinct()
        if (unresolved.isNotEmpty()) fail(GameLaunchError.UnresolvedTokens(unresolved))
    }

    private fun launcherFeatures(request: GameLaunchRequest): Map<String, Boolean> {
        val quickPlay = request.quickPlay
        return mapOf(
            "is_demo_user" to false,
            "has_custom_resolution" to (request.windowSize != null),
            "has_quick_plays_support" to (quickPlay != null),
            "is_quick_play_singleplayer" to (quickPlay?.singleplayer != null),
            "is_quick_play_multiplayer" to (quickPlay?.multiplayer != null),
            "is_quick_play_realms" to (quickPlay?.realms != null)
        )
    }

    private fun fail(error: GameLaunchError): Nothing {
        throw GameLaunchException(error)
    }

    companion object {
        private val utf8LoggingJvmArgs = listOf(
            "-Dfile.encoding=UTF-8",
            "-Dsun.stdout.encoding=UTF-8",
            "-Dsun.stderr.encoding=UTF-8"
        )
        private val launchTokenRegex = Regex("""\$\{([A-Za-z0-9_]+)}""")
        private val classpathOverrideArtifacts = setOf(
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
