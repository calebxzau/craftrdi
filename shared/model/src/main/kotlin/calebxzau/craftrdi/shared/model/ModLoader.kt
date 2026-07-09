package calebxzau.craftrdi.shared.model

import kotlinx.serialization.Serializable

@Serializable
enum class ModLoader {
    forge,
    neoforge,
    cleanroom;

    companion object {
        fun from(name: String): ModLoader? {
            val normalized = name.trim().substringBefore('-')
            return entries.find { it.name.equals(normalized, ignoreCase = true) }
        }
    }

    @Serializable
    data class Version(
        val loader: ModLoader,
        val dirName: String,
        val installerUrl: String,
        val installerSha1: String
    ) {
        val id get() = dirName.replace("${loader.name}-", "")
        val ver get() = dirName.split("-").lastOrNull() ?: ""
        val serverJarName get() = "${loader.name}-$id.jar"

        fun serverArgsPath(unix: Boolean): String {
            val libraryPath = when (loader) {
                neoforge -> "@libraries/net/neoforged/neoforge/"
                forge -> "@libraries/net/minecraftforge/forge/"
                cleanroom -> ""
            }
            return "$libraryPath$id/${if (unix) "unix" else "win"}_args.txt"
        }
    }
}
