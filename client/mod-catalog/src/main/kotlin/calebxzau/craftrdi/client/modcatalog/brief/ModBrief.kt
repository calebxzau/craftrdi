package calebxzau.craftrdi.client.modcatalog.brief

import kotlinx.serialization.Serializable

@Serializable
data class ModBrief(
    val mcmodId: Int,
    val popularity: Int,
    val name: String,
    val nameCn: String?,
    val intro: String?,
    val logoUrl: String?,
    val projects: List<ModBriefProject>
)

@Serializable
data class ModBriefProject(
    val curseForgeSlug: String?,
    val modrinthSlug: String?,
    val nameCnOverride: String? = null
) {
    init {
        require(!curseForgeSlug.isNullOrBlank() || !modrinthSlug.isNullOrBlank()) {
            "A mod brief project must have at least one platform slug"
        }
    }
}

internal fun String.slugToDisplayName(): String =
    replace('-', ' ')
        .split(' ')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part ->
            part.lowercase().replaceFirstChar { char ->
                if (char.isLowerCase()) char.titlecase() else char.toString()
            }
        }
