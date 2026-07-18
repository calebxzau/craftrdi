package calebxzau.craftrdi.client.game

import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import java.util.UUID

/**
 * calebxzhou @ 2026-07-12 22:37
 */
data class Modpack(
    val id: UUID,
    val name: String,
    val comment: String? = null,
    val iconUrl: String? = null,
    val downloadUrl: String? = null,
    val mcVer: McVersion,
    val loader: ModLoader
)
