package calebxzau.craftrdi.shared.model

import kotlinx.serialization.Serializable

@Serializable
enum class McVersion(
    val mcVer: String,
    val iconName: String,
    val jreSupport: Int,
    val protocolVer: Int,
    val loaderVersions: Map<ModLoader, ModLoader.Version>,
    val plusJvmArgs: List<String> = emptyList(),
    val enabled: Boolean = true
) {
    MC21(
        mcVer = "1.21.1",
        iconName = "mace",
        jreSupport = 25,
        protocolVer = 767,
        loaderVersions = mapOf(
            ModLoader.neoforge to ModLoader.Version(
                loader = ModLoader.neoforge,
                dirName = "neoforge-21.1.233",
                installerUrl = "https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.233/neoforge-21.1.233-installer.jar",
                installerSha1 = "c08d30647f1dc8650bc098b03b5faacdb63d1cf4"
            )
        )
    ),
    MC20(
        mcVer = "1.20.1",
        iconName = "brush",
        jreSupport = 25,
        protocolVer = 763,
        loaderVersions = mapOf(
            ModLoader.forge to ModLoader.Version(
                loader = ModLoader.forge,
                dirName = "1.20.1-forge-47.4.20",
                installerUrl = "https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.1-47.4.20/forge-1.20.1-47.4.20-installer.jar",
                installerSha1 = "237c5a17d941bfe793ff5780a4f330914d2c9f57"
            )
        )
    );

    val serverJarName get() = "minecraft_server.$mcVer.jar"
    val supportedJreVers get() = listOf(jreSupport)
    val icon get() = "assets/icons/$iconName.png"
    val vMajor get() = mcVer.split(".")[0]
    val vMinor get() = mcVer.split(".")[1]
    val vPatch get() = mcVer.split(".")[2]
    val simpleVer get() = "$vMajor.$vMinor"

    fun supportsConfiguredJava(major: Int): Boolean = major in supportedJreVers

    fun supportsCurrentJava(major: Int): Boolean = supportsConfiguredJava(major)

    companion object {
        fun from(mcVer: String): McVersion? = entries.firstOrNull { it.mcVer == mcVer }

        fun fromProtocolVer(protocolVer: Int): McVersion? =
            entries.firstOrNull { it.protocolVer == protocolVer }
    }
}
