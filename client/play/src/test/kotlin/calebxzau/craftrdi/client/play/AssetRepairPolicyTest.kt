package calebxzau.craftrdi.client.play

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals

class AssetRepairPolicyTest {
    @Test
    fun classifiesRdiOptionalAssets() {
        assertEquals(
            RepairSourcePolicy.LOCAL_ONLY,
            assetRepairSourcePolicy("minecraft/resourcepacks/programmer_art.zip")
        )
        assertEquals(
            RepairSourcePolicy.LOCAL_ONLY,
            assetRepairSourcePolicy("realms/textures/gui/realms.png")
        )
        assertEquals(
            RepairSourcePolicy.NETWORK_ALLOWED,
            assetRepairSourcePolicy("realms/lang/en_us.json")
        )
        assertEquals(
            RepairSourcePolicy.LOCAL_ONLY,
            assetRepairSourcePolicy("minecraft/lang/en_us.json")
        )
        assertEquals(
            RepairSourcePolicy.NETWORK_ALLOWED,
            assetRepairSourcePolicy("minecraft/lang/zh_cn.json")
        )
        assertEquals(
            RepairSourcePolicy.LOCAL_OR_EMPTY_OGG,
            assetRepairSourcePolicy("minecraft/sounds/music/menu/menu1.ogg")
        )
        assertEquals(
            RepairSourcePolicy.LOCAL_ONLY,
            assetRepairSourcePolicy("minecraft/sounds/ambient/readme.txt")
        )
        assertEquals(
            RepairSourcePolicy.NETWORK_ALLOWED,
            assetRepairSourcePolicy("minecraft/sounds/random/click.ogg")
        )
    }

    @Test
    fun mergesSharedHashPoliciesWithoutWeakeningRequiredAssets() {
        assertEquals(
            RepairSourcePolicy.NETWORK_ALLOWED,
            mergeAssetRepairSourcePolicy(
                listOf(
                    "minecraft/sounds/music/menu/menu1.ogg",
                    "minecraft/sounds/random/click.ogg"
                )
            )
        )
        assertEquals(
            RepairSourcePolicy.LOCAL_OR_EMPTY_OGG,
            mergeAssetRepairSourcePolicy(
                listOf(
                    "minecraft/sounds/music/menu/menu1.ogg",
                    "minecraft/sounds/ambient/cave/cave1.ogg"
                )
            )
        )
        assertEquals(
            RepairSourcePolicy.LOCAL_ONLY,
            mergeAssetRepairSourcePolicy(
                listOf(
                    "minecraft/sounds/music/menu/menu1.ogg",
                    "realms/textures/gui/realms.png"
                )
            )
        )
    }

    @Test
    fun bundlesTheTrustedEmptyOgg() {
        val bytes = requireNotNull(javaClass.classLoader.getResourceAsStream("assets/empty.ogg")) {
            "missing assets/empty.ogg"
        }.use { it.readBytes() }

        assertEquals(4115, bytes.size)
        assertEquals(
            "3ce0c3dcf4dbbd430aeafc42a9c75748feb4a312",
            MessageDigest.getInstance("SHA-1")
                .digest(bytes)
                .joinToString("") { byte ->
                    (byte.toInt() and 0xff).toString(16).padStart(2, '0')
                }
        )
    }
}
