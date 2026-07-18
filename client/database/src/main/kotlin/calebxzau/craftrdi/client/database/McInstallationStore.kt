package calebxzau.craftrdi.client.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import calebxzau.craftrdi.client.game.McInstallation
import calebxzau.craftrdi.client.game.McInstallationStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

class SqlDelightMcInstallationStore(
    private val database: CraftRdiDatabase,
    private val driver: SqlDriver? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : McInstallationStore {
    override fun observeAll(): Flow<List<McInstallation>> =
        database.mcInstallationQueries.selectAll(::mapInstallation).asFlow().mapToList(dispatcher)

    override suspend fun list(): Result<List<McInstallation>> = withContext(dispatcher) {
        storageResult {
            database.mcInstallationQueries.selectAll(::mapInstallation).executeAsList()
        }
    }

    override suspend fun save(installation: McInstallation): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.transaction {
                val path = installation.path.toString()
                database.mcInstallationQueries.insert(
                    path = path,
                    first_discovered_at = installation.firstDiscoveredAt,
                    last_seen_at = installation.lastSeenAt
                )
                database.mcInstallationQueries.updateLastSeen(
                    last_seen_at = installation.lastSeenAt,
                    path = path
                )
            }
            Unit
        }
    }

    override suspend fun delete(path: Path): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.mcInstallationQueries.deleteByPath(path.toString())
            Unit
        }
    }

    override suspend fun lastFullScanAt(): Result<Long?> = withContext(dispatcher) {
        storageResult {
            database.mcInstallationQueries.selectLastFullScanAt().executeAsOneOrNull()
        }
    }

    override suspend fun setLastFullScanAt(scannedAt: Long): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.mcInstallationQueries.upsertLastFullScanAt(scannedAt)
            Unit
        }
    }

    override fun close() {
        driver?.close()
    }

    private fun mapInstallation(path: String, firstDiscoveredAt: Long, lastSeenAt: Long) = McInstallation(
        path = Path.of(path),
        firstDiscoveredAt = firstDiscoveredAt,
        lastSeenAt = lastSeenAt
    )
}

fun createMcInstallationStore(
    databaseFile: Path,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
): McInstallationStore {
    var driver: JdbcSqliteDriver? = null
    return try {
        val newDatabase = Files.notExists(databaseFile)
        driver = JdbcSqliteDriver("jdbc:sqlite:${databaseFile.toAbsolutePath()}")
        initializeDatabaseSchema(driver, newDatabase)
        SqlDelightMcInstallationStore(
            database = CraftRdiDatabase(driver),
            driver = driver,
            dispatcher = dispatcher
        )
    } catch (exception: Exception) {
        driver?.close()
        FailedMcInstallationStore(exception)
    }
}

private class FailedMcInstallationStore(
    private val cause: Throwable
) : McInstallationStore {
    override fun observeAll(): Flow<List<McInstallation>> = flow { throw cause }
    override suspend fun list(): Result<List<McInstallation>> = Result.failure(cause)
    override suspend fun save(installation: McInstallation): Result<Unit> = Result.failure(cause)
    override suspend fun delete(path: Path): Result<Unit> = Result.failure(cause)
    override suspend fun lastFullScanAt(): Result<Long?> = Result.failure(cause)
    override suspend fun setLastFullScanAt(scannedAt: Long): Result<Unit> = Result.failure(cause)
}
