package calebxzau.craftrdi.client.modpack

import kotlinx.serialization.Serializable

@Serializable
internal data class ModsTomlMetadata(
    val mods: List<ModsTomlMod> = emptyList(),
    val dependencies: Map<String, List<ModsTomlDependency>> = emptyMap()
)

@Serializable
internal data class ModsTomlMod(
    val modId: String,
    val displayName: String? = null,
    val version: String? = null,
    val logoFile: String? = null
)

@Serializable
internal data class ModsTomlDependency(
    val modId: String,
    val versionRange: String? = null
)
