package calebxzau.craftrdi.mc

import net.minecraftforge.fml.common.Mod
import org.apache.logging.log4j.LogManager

@Mod(CraftRdiMod.MOD_ID)
class CraftRdiMod {
    init {
        LOGGER.info("CraftRDI Minecraft client module loaded")
    }

    companion object {
        const val MOD_ID = "craftrdi"
        private val LOGGER = LogManager.getLogger(MOD_ID)
    }
}
