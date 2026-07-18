package calebxzau.craftrdi.client.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

enum class PlayEndReason {
    EXITED,
    USER_STOPPED,
    LAUNCHER_EXIT,
    INTERRUPTED
}

data class PlayRecord(
    val id: UUID,
    val modpackId: UUID,
    val startedAt: Long,
    val endedAt: Long?,
    val lastHeartbeatAt: Long,
    val endReason: PlayEndReason?,
    val exitCode: Int?
)

data class ModpackPlayStats(
    val modpackId: UUID,
    val playCount: Int,
    val playDurationSeconds: Long
)

interface PlayRecordStore : AutoCloseable {
    fun observeStats(): Flow<List<ModpackPlayStats>>
    suspend fun list(modpackId: UUID): Result<List<PlayRecord>>
    suspend fun start(recordId: UUID, modpackId: UUID, startedAt: Long): Result<Unit>
    suspend fun heartbeat(recordId: UUID, at: Long): Result<Unit>
    suspend fun finish(
        recordId: UUID,
        endedAt: Long,
        reason: PlayEndReason,
        exitCode: Int?
    ): Result<Unit>
    suspend fun recoverInterrupted(): Result<Unit>
    override fun close() = Unit
}

class SqlDelightPlayRecordStore(
    private val database: CraftRdiDatabase,
    private val driver: SqlDriver? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : PlayRecordStore {
    override fun observeStats(): Flow<List<ModpackPlayStats>> =
        database.playRecordQueries.selectStats { modpackId, playCount, duration ->
            ModpackPlayStats(
                modpackId = UUID.fromString(modpackId),
                playCount = playCount.toInt(),
                playDurationSeconds = duration.toLong()
            )
        }.asFlow().mapToList(dispatcher)

    override suspend fun list(modpackId: UUID): Result<List<PlayRecord>> = withContext(dispatcher) {
        storageResult {
            database.playRecordQueries.selectByModpack(modpackId.toString(), ::mapRecord).executeAsList()
        }
    }

    override suspend fun start(recordId: UUID, modpackId: UUID, startedAt: Long): Result<Unit> =
        withContext(dispatcher) {
            storageResult {
                database.playRecordQueries.insertRecord(
                    id = recordId.toString(),
                    modpack_id = modpackId.toString(),
                    started_at = startedAt,
                    last_heartbeat_at = startedAt
                )
                Unit
            }
        }

    override suspend fun heartbeat(recordId: UUID, at: Long): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.playRecordQueries.heartbeat(at, recordId.toString())
            Unit
        }
    }

    override suspend fun finish(
        recordId: UUID,
        endedAt: Long,
        reason: PlayEndReason,
        exitCode: Int?
    ): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.playRecordQueries.finish(
                ended_at = endedAt,
                last_heartbeat_at = endedAt,
                end_reason = reason.name,
                exit_code = exitCode?.toLong(),
                id = recordId.toString()
            )
            Unit
        }
    }

    override suspend fun recoverInterrupted(): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.playRecordQueries.recoverInterrupted()
            Unit
        }
    }

    override fun close() {
        driver?.close()
    }

    private fun mapRecord(
        id: String,
        modpackId: String,
        startedAt: Long,
        endedAt: Long?,
        lastHeartbeatAt: Long,
        endReason: String?,
        exitCode: Long?
    ) = PlayRecord(
        id = UUID.fromString(id),
        modpackId = UUID.fromString(modpackId),
        startedAt = startedAt,
        endedAt = endedAt,
        lastHeartbeatAt = lastHeartbeatAt,
        endReason = endReason?.let { PlayEndReason.valueOf(it) },
        exitCode = exitCode?.toInt()
    )
}

fun createPlayRecordStore(
    databaseFile: Path,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
): PlayRecordStore {
    var driver: JdbcSqliteDriver? = null
    return try {
        val newDatabase = Files.notExists(databaseFile)
        driver = JdbcSqliteDriver("jdbc:sqlite:${databaseFile.toAbsolutePath()}")
        initializeDatabaseSchema(driver, newDatabase)
        SqlDelightPlayRecordStore(
            database = CraftRdiDatabase(driver),
            driver = driver,
            dispatcher = dispatcher
        )
    } catch (error: Exception) {
        driver?.close()
        FailedPlayRecordStore(error)
    }
}

private class FailedPlayRecordStore(
    private val cause: Throwable
) : PlayRecordStore {
    override fun observeStats(): Flow<List<ModpackPlayStats>> = flow { throw cause }
    override suspend fun list(modpackId: UUID): Result<List<PlayRecord>> = Result.failure(cause)
    override suspend fun start(recordId: UUID, modpackId: UUID, startedAt: Long) = Result.failure<Unit>(cause)
    override suspend fun heartbeat(recordId: UUID, at: Long) = Result.failure<Unit>(cause)
    override suspend fun finish(recordId: UUID, endedAt: Long, reason: PlayEndReason, exitCode: Int?) =
        Result.failure<Unit>(cause)
    override suspend fun recoverInterrupted() = Result.failure<Unit>(cause)
}
