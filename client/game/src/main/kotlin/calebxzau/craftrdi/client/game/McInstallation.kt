package calebxzau.craftrdi.client.game

import kotlinx.coroutines.flow.Flow
import java.nio.file.Path

data class McInstallation(
    val path: Path,
    val firstDiscoveredAt: Long,
    val lastSeenAt: Long
)

interface McInstallationStore : AutoCloseable {
    fun observeAll(): Flow<List<McInstallation>>
    suspend fun list(): Result<List<McInstallation>>
    suspend fun save(installation: McInstallation): Result<Unit>
    suspend fun delete(path: Path): Result<Unit>
    suspend fun lastFullScanAt(): Result<Long?>
    suspend fun setLastFullScanAt(scannedAt: Long): Result<Unit>
    override fun close() = Unit
}
