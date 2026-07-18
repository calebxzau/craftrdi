package calebxzau.craftrdi.mc.firmsection

import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.world.level.saveddata.SavedData
import java.util.UUID

class FirmSectionSavedData : SavedData() {
    private val state = FirmSectionState()

    fun set(playerId: UUID, key: FirmSectionKey): FirmSectionSetResult = state.set(playerId, key).also {
        if (it.status == FirmSectionSetStatus.ADDED) {
            setDirty()
        }
    }

    fun unset(playerId: UUID, key: FirmSectionKey): FirmSectionUnsetResult = state.unset(playerId, key).also {
        if (it.removed) {
            setDirty()
        }
    }

    fun list(playerId: UUID): FirmSectionListResult = state.list(playerId)

    override fun save(tag: CompoundTag, registries: HolderLookup.Provider): CompoundTag {
        val players = ListTag()
        state.players().forEach { player ->
            players.add(CompoundTag().apply {
                putString(UUID_TAG, player.playerId.toString())
                put(SECTIONS_TAG, player.sections.toTag())
            })
        }
        tag.put(PLAYERS_TAG, players)
        return tag
    }

    private fun Collection<FirmSectionKey>.toTag(): ListTag {
        val tag = ListTag()
        forEach { section ->
            tag.add(CompoundTag().apply {
                putString(DIMENSION_TAG, section.dimensionId)
                putInt(CHUNK_X_TAG, section.chunkX)
                putInt(SECTION_Y_TAG, section.sectionY)
                putInt(CHUNK_Z_TAG, section.chunkZ)
            })
        }
        return tag
    }

    companion object {
        const val FILE_ID = "craftrdi_firm_sections"

        private const val PLAYERS_TAG = "players"
        private const val UUID_TAG = "uuid"
        private const val SECTIONS_TAG = "sections"
        private const val DIMENSION_TAG = "dimensionId"
        private const val CHUNK_X_TAG = "chunkX"
        private const val SECTION_Y_TAG = "sectionY"
        private const val CHUNK_Z_TAG = "chunkZ"

        fun factory(): Factory<FirmSectionSavedData> = Factory(::FirmSectionSavedData, ::load)

        private fun load(tag: CompoundTag, registries: HolderLookup.Provider): FirmSectionSavedData {
            val data = FirmSectionSavedData()
            val players = tag.getList(PLAYERS_TAG, Tag.TAG_COMPOUND.toInt())
            for (playerTagBase in players) {
                val playerTag = playerTagBase as CompoundTag
                val playerId = runCatching { UUID.fromString(playerTag.getString(UUID_TAG)) }.getOrNull() ?: continue
                val sections = linkedSetOf<FirmSectionKey>()
                for (sectionTagBase in playerTag.getList(SECTIONS_TAG, Tag.TAG_COMPOUND.toInt())) {
                    val sectionTag = sectionTagBase as CompoundTag
                    sections += FirmSectionKey(
                        dimensionId = sectionTag.getString(DIMENSION_TAG),
                        chunkX = sectionTag.getInt(CHUNK_X_TAG),
                        sectionY = sectionTag.getInt(SECTION_Y_TAG),
                        chunkZ = sectionTag.getInt(CHUNK_Z_TAG),
                    )
                }
                data.state.loadPlayer(playerId, sections)
            }
            return data
        }
    }
}
