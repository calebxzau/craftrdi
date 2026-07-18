package calebxzau.craftrdi.mc.firmsection

import calebxzau.craftrdi.mc.CraftRdiMod
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.fml.common.EventBusSubscriber
import net.neoforged.neoforge.event.RegisterCommandsEvent
import java.util.function.Supplier

@EventBusSubscriber(modid = CraftRdiMod.MOD_ID, value = [Dist.CLIENT])
object FirmSectionCommands {
    @SubscribeEvent
    @JvmStatic
    fun register(event: RegisterCommandsEvent) {
        if (event.commandSelection != Commands.CommandSelection.INTEGRATED) {
            return
        }
        event.dispatcher.register(
            Commands.literal("firmsection")
                .then(Commands.literal("set").executes { set(it.source) })
                .then(Commands.literal("unset").executes { unset(it.source) })
                .then(Commands.literal("list").executes { list(it.source) })
        )
    }

    private fun set(source: CommandSourceStack): Int {
        val result = FirmSectionService.set(source.playerOrException)
        val label = label(result.key)
        return when (result.status) {
            FirmSectionSetStatus.ADDED -> success(
                source,
                "已持久当前子区块：$label ${countLabel(result.playerCount, result.total)}",
            )

            FirmSectionSetStatus.ALREADY_PRESENT -> success(source, "当前子区块已经持久了")
            FirmSectionSetStatus.OCCUPIED_BY_OTHER -> failure(source, "当前子区块已被其他玩家持久了")
            FirmSectionSetStatus.TOTAL_LIMIT_REACHED ->
                failure(source, "持久子区块已达到全世界上限${FirmSectionLimits.maxTotal}个")
        }
    }

    private fun unset(source: CommandSourceStack): Int {
        val result = FirmSectionService.unset(source.playerOrException)
        return if (result.removed) {
            success(
                source,
                "已取消持久当前子区块：${label(result.key)} ${countLabel(result.playerCount, result.total)}",
            )
        } else {
            success(source, "当前子区块尚未由你持久")
        }
    }

    private fun list(source: CommandSourceStack): Int {
        val result = FirmSectionService.list(source.playerOrException)
        if (result.sections.isEmpty()) {
            return success(source, "你还没有持久子区块。${countLabel(result.playerCount, result.total)}")
        }
        val message = buildList {
            add("持久子区块数量：${countLabel(result.playerCount, result.total)}")
            result.sections.groupBy { it.dimensionId }.forEach { (dimensionId, sections) ->
                add("$dimensionId : ${sections.joinToString(prefix = "[", postfix = "]") { positionLabel(it) }}")
            }
        }.joinToString("\n")
        return success(source, message)
    }

    private fun label(key: FirmSectionKey): String =
        "${key.dimensionId},${positionLabel(key)}"

    private fun positionLabel(key: FirmSectionKey): String =
        "${key.chunkX},${key.sectionY},${key.chunkZ}"

    private fun countLabel(playerCount: Int, total: Int): String =
        "你：${playerCount}个，全世界：$total/${FirmSectionLimits.maxTotal}"

    private fun success(source: CommandSourceStack, message: String): Int {
        source.sendSuccess(Supplier { Component.literal(message) }, false)
        return 1
    }

    private fun failure(source: CommandSourceStack, message: String): Int {
        source.sendFailure(Component.literal(message))
        return 0
    }
}
