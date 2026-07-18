package calebxzau.craftrdi.mc

import com.mojang.logging.LogUtils
import net.neoforged.api.distmarker.Dist
import net.neoforged.fml.common.Mod

@Mod(value = CraftRdiMod.MOD_ID, dist = [Dist.CLIENT])
class CraftRdiMod {
    init {
        LOGGER.info("CraftRDI Minecraft 1.21.1 client module loaded")
    }

    companion object {
        const val MOD_ID = "craftrdi"
        private val LOGGER = LogUtils.getLogger()
    }
}
