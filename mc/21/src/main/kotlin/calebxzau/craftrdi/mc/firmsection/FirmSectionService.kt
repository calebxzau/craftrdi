package calebxzau.craftrdi.mc.firmsection

import net.minecraft.core.SectionPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer

object FirmSectionService {
    fun set(player: ServerPlayer): FirmSectionSetResult {
        val data = data(player.server)
        return data.set(player.uuid, target(player)).also {
            if (it.status == FirmSectionSetStatus.ADDED) {
                save(player.server)
            }
        }
    }

    fun unset(player: ServerPlayer): FirmSectionUnsetResult {
        val data = data(player.server)
        return data.unset(player.uuid, target(player)).also {
            if (it.removed) {
                save(player.server)
            }
        }
    }

    fun list(player: ServerPlayer): FirmSectionListResult = data(player.server).list(player.uuid)

    private fun data(server: MinecraftServer): FirmSectionSavedData =
        server.overworld().dataStorage.computeIfAbsent(FirmSectionSavedData.factory(), FirmSectionSavedData.FILE_ID)

    private fun save(server: MinecraftServer) {
        server.overworld().dataStorage.save()
    }

    private fun target(player: ServerPlayer): FirmSectionKey {
        val pos = player.blockPosition()
        return FirmSectionKey(
            dimensionId = player.serverLevel().dimension().location().toString(),
            chunkX = SectionPos.blockToSectionCoord(pos.x),
            sectionY = SectionPos.blockToSectionCoord(pos.y),
            chunkZ = SectionPos.blockToSectionCoord(pos.z),
        )
    }
}
