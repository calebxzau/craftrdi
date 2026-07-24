package calebxzau.craftrdi.mc

import com.mojang.logging.LogUtils
import calebxzau.craftrdi.mc.gamebridge.GameBridgeClient
import calebxzau.craftrdi.mc.gamebridge.GameBridge
import calebxzau.craftrdi.mc.gamebridge.OkHttpGameBridgeClient
import calebxzau.craftrdi.shared.gamebridge.ScreenGet
import calebxzau.craftrdi.shared.gamebridge.ScreenGetResult
import calebxzau.craftrdi.shared.gamebridge.GameBridgeCommandFailure
import net.minecraft.client.Minecraft
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.GameShuttingDownEvent

@Mod(value = CraftRdiMod.MOD_ID, dist = [Dist.CLIENT])
class CraftRdiMod(modEventBus: IEventBus) {
    val gameBridge: GameBridgeClient

    init {
        gameBridge = OkHttpGameBridgeClient(
            port = System.getProperty("craftrdi.gamebridge.port")?.toIntOrNull(),
            modpackId = System.getProperty("craftrdi.modpack.id"),
            mainThread = { runnable -> Minecraft.getInstance().execute(runnable) },
            logger = LOGGER,
        )
        gameBridge.register(ScreenGet) {
            try {
                ScreenGetResult(Minecraft.getInstance().screen?.javaClass?.name)
            } catch (error: Exception) {
                throw GameBridgeCommandFailure("Unable to read the current screen", error)
            }
        }
        GameBridge.install(gameBridge)
        modEventBus.addListener(this::onClientSetup)
        NeoForge.EVENT_BUS.addListener(this::onGameShuttingDown)
        LOGGER.info("CraftRDI Minecraft 1.21.1 client module loaded")
    }

    private fun onClientSetup(event: FMLClientSetupEvent) {
        event.enqueueWork { gameBridge.start() }
    }

    private fun onGameShuttingDown(event: GameShuttingDownEvent) {
        GameBridge.clear()
        gameBridge.stop()
    }

    companion object {
        const val MOD_ID = "craftrdi"
        private val LOGGER = LogUtils.getLogger()
    }
}
