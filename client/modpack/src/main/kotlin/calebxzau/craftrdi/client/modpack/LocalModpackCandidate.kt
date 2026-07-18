package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import java.nio.file.Path

data class LocalModpackCandidate(
    val name: String,
    val mcInstallationPath: Path,
    val versionDirectory: Path,
    val mcVersion: McVersion,
    val loader: ModLoader
)
