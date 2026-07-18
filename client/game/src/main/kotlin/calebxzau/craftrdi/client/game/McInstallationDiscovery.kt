package calebxzau.craftrdi.client.game

import java.nio.file.Path

interface McDriveProvider {
    fun fixedDrives(): List<Path>
}

interface McDirectorySource {
    suspend fun find(
        roots: List<Path>,
        parallelism: Int,
        onCandidate: suspend (Path) -> Unit
    ): McDirectoryScanResult
}

data class McDirectoryScanResult(
    val failedRoots: Set<Path> = emptySet()
) {
    val completed: Boolean get() = failedRoots.isEmpty()
}

interface McInstallationValidator {
    fun validate(path: Path, fixedDrives: List<Path>): McInstallationValidation
}

sealed interface McInstallationValidation {
    data class Valid(val path: Path) : McInstallationValidation
    data object Invalid : McInstallationValidation
    data object Inaccessible : McInstallationValidation
}

fun interface McClock {
    fun nowMillis(): Long
}
