package calebxzau.craftrdi.client.game

import calebxzau.craftrdi.shared.model.McVersion
import kotlinx.serialization.json.Json

data class GameRuntimeMetadata(
    val manifestText: String,
    val manifest: MojangVersionManifest,
    val assetIndexText: String,
    val assetIndex: MojangAssetIndexFile
)

class GameMetadataRepository(
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    fun load(version: McVersion): GameRuntimeMetadata {
        val manifestText = readResource("mcmeta/${version.mcVer}.json")
        val manifest = json.decodeFromString<MojangVersionManifest>(manifestText)
        val assetIndexId = manifest.assetIndex?.id
            ?: error("${version.mcVer}缺少asset index")
        val assetIndexText = readResource("mcmeta/assets-index/$assetIndexId.json")
        return GameRuntimeMetadata(
            manifestText = manifestText,
            manifest = manifest,
            assetIndexText = assetIndexText,
            assetIndex = json.decodeFromString<MojangAssetIndexFile>(assetIndexText)
        )
    }

    private fun readResource(path: String): String =
        requireNotNull(javaClass.classLoader.getResourceAsStream(path)) { "缺少内置MC元数据：$path" }
            .bufferedReader()
            .use { it.readText() }
}
