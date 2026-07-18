package calebxzau.craftrdi.mc.firmsection

import java.util.UUID

enum class FirmSectionSetStatus {
    ADDED,
    ALREADY_PRESENT,
    OCCUPIED_BY_OTHER,
    TOTAL_LIMIT_REACHED,
}

data class FirmSectionSetResult(
    val status: FirmSectionSetStatus,
    val key: FirmSectionKey,
    val playerCount: Int,
    val total: Int,
)

data class FirmSectionUnsetResult(
    val removed: Boolean,
    val key: FirmSectionKey,
    val playerCount: Int,
    val total: Int,
)

data class FirmSectionListResult(
    val sections: List<FirmSectionKey>,
    val playerCount: Int,
    val total: Int,
)

data class FirmSectionPlayerData(
    val playerId: UUID,
    val sections: List<FirmSectionKey>,
)

object FirmSectionLimits {
    val maxTotal: Int = Integer.getInteger("craftrdi.firmSectionTotalMax", 512)
}

class FirmSectionState(
    private val maxTotal: Int = FirmSectionLimits.maxTotal,
) {
    private val sectionsByPlayer = linkedMapOf<UUID, LinkedHashSet<FirmSectionKey>>()

    fun set(playerId: UUID, key: FirmSectionKey): FirmSectionSetResult {
        val playerSections = sectionsByPlayer[playerId]
        val status = when {
            playerSections != null && key in playerSections -> FirmSectionSetStatus.ALREADY_PRESENT
            ownerOf(key) != null -> FirmSectionSetStatus.OCCUPIED_BY_OTHER
            totalCount() >= maxTotal -> FirmSectionSetStatus.TOTAL_LIMIT_REACHED
            else -> {
                sectionsByPlayer.getOrPut(playerId) { linkedSetOf() } += key
                FirmSectionSetStatus.ADDED
            }
        }
        return FirmSectionSetResult(status, key, playerCount(playerId), totalCount())
    }

    fun unset(playerId: UUID, key: FirmSectionKey): FirmSectionUnsetResult {
        val sections = sectionsByPlayer[playerId]
        val removed = sections?.remove(key) == true
        if (removed && sections.isNullOrEmpty()) {
            sectionsByPlayer -= playerId
        }
        return FirmSectionUnsetResult(removed, key, playerCount(playerId), totalCount())
    }

    fun list(playerId: UUID): FirmSectionListResult =
        FirmSectionListResult(sectionsOf(playerId), playerCount(playerId), totalCount())

    fun players(): List<FirmSectionPlayerData> =
        sectionsByPlayer.map { (playerId, sections) ->
            FirmSectionPlayerData(playerId, sections.sortedWith(KEY_ORDER))
        }

    fun loadPlayer(playerId: UUID, sections: Collection<FirmSectionKey>) {
        val ownedSections = sections.filterTo(linkedSetOf()) { ownerOf(it) == null }
        if (ownedSections.isNotEmpty()) {
            sectionsByPlayer[playerId] = ownedSections
        }
    }

    private fun sectionsOf(playerId: UUID): List<FirmSectionKey> =
        sectionsByPlayer[playerId]?.sortedWith(KEY_ORDER) ?: emptyList()

    private fun playerCount(playerId: UUID): Int = sectionsByPlayer[playerId]?.size ?: 0

    private fun totalCount(): Int = sectionsByPlayer.values.sumOf { it.size }

    private fun ownerOf(key: FirmSectionKey): UUID? =
        sectionsByPlayer.entries.firstOrNull { key in it.value }?.key

    companion object {
        private val KEY_ORDER = compareBy<FirmSectionKey>(
            { it.dimensionId },
            { it.chunkX },
            { it.sectionY },
            { it.chunkZ },
        )
    }
}
