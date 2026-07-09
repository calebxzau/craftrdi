package calebxzau.craftrdi.client.game

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class MojangVersionManifest(
    val id: String,
    val mainClass: String? = null,
    val assetIndex: MojangAssetIndex? = null,
    val assets: String? = null,
    val libraries: List<MojangLibrary> = emptyList(),
    val arguments: MojangArguments = MojangArguments(),
    val minecraftArguments: String? = null,
    val inheritsFrom: String? = null,
    val jar: String? = null
)

@Serializable
data class MojangArguments(
    val game: List<JsonElement> = emptyList(),
    val jvm: List<JsonElement> = emptyList()
)

@Serializable
data class MojangAssetIndex(
    val id: String
)

@Serializable
data class MojangLibrary(
    val name: String,
    val downloads: MojangLibraryDownloads = MojangLibraryDownloads(),
    val rules: List<MojangRule>? = null,
    val natives: Map<String, String>? = null
)

@Serializable
data class MojangLibraryDownloads(
    val artifact: MojangDownloadArtifact? = null,
    val classifiers: Map<String, MojangDownloadArtifact>? = null
)

@Serializable
data class MojangDownloadArtifact(
    val path: String? = null
)

@Serializable
data class MojangRule(
    val action: MojangRuleAction,
    val features: Map<String, Boolean>? = null,
    val os: MojangRuleOs? = null
)

@Serializable
enum class MojangRuleAction {
    allow,
    disallow
}

@Serializable
data class MojangRuleOs(
    val name: String? = null,
    val arch: String? = null,
    val version: String? = null
)
