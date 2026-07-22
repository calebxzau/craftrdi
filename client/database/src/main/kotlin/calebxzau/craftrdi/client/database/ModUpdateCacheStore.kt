package calebxzau.craftrdi.client.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

data class ModUpdateCacheFilter(
    val minecraftVersion: String,
    val loader: String,
    val channels: String
)

data class ModUpdateCacheEntry(
    val platform: String,
    val installedFileId: String,
    val filter: ModUpdateCacheFilter,
    val latestFileJson: String?,
    val checkedAt: Long
)

interface ModUpdateCacheStore : AutoCloseable {
    suspend fun list(filter: ModUpdateCacheFilter): Result<List<ModUpdateCacheEntry>>
    suspend fun upsert(entries: List<ModUpdateCacheEntry>): Result<Unit>
    override fun close() = Unit
}

class SqlDelightModUpdateCacheStore(
    private val database: CraftRdiDatabase,
    private val driver: SqlDriver? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : ModUpdateCacheStore {
    override suspend fun list(filter: ModUpdateCacheFilter): Result<List<ModUpdateCacheEntry>> =
        withContext(dispatcher) {
            storageResult {
                database.modUpdateCacheQueries.selectByFilter(
                    minecraft_version = filter.minecraftVersion,
                    loader = filter.loader,
                    channels = filter.channels,
                    mapper = ::mapEntry
                ).executeAsList()
            }
        }

    override suspend fun upsert(entries: List<ModUpdateCacheEntry>): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.transaction {
                entries.forEach { entry ->
                    database.modUpdateCacheQueries.upsert(
                        platform = entry.platform,
                        installed_file_id = entry.installedFileId,
                        minecraft_version = entry.filter.minecraftVersion,
                        loader = entry.filter.loader,
                        channels = entry.filter.channels,
                        latest_file_json = entry.latestFileJson,
                        checked_at = entry.checkedAt
                    )
                }
            }
        }
    }

    override fun close() {
        driver?.close()
    }

    private fun mapEntry(
        platform: String,
        installedFileId: String,
        minecraftVersion: String,
        loader: String,
        channels: String,
        latestFileJson: String?,
        checkedAt: Long
    ) = ModUpdateCacheEntry(
        platform = platform,
        installedFileId = installedFileId,
        filter = ModUpdateCacheFilter(minecraftVersion, loader, channels),
        latestFileJson = latestFileJson,
        checkedAt = checkedAt
    )
}

fun createModUpdateCacheStore(
    databaseFile: Path,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
): ModUpdateCacheStore {
    var driver: JdbcSqliteDriver? = null
    return try {
        val newDatabase = Files.notExists(databaseFile)
        driver = JdbcSqliteDriver("jdbc:sqlite:${databaseFile.toAbsolutePath()}")
        initializeDatabaseSchema(driver, newDatabase)
        SqlDelightModUpdateCacheStore(CraftRdiDatabase(driver), driver, dispatcher)
    } catch (exception: Exception) {
        driver?.close()
        FailedModUpdateCacheStore(exception)
    }
}

private class FailedModUpdateCacheStore(
    private val cause: Throwable
) : ModUpdateCacheStore {
    override suspend fun list(filter: ModUpdateCacheFilter) =
        Result.failure<List<ModUpdateCacheEntry>>(cause)

    override suspend fun upsert(entries: List<ModUpdateCacheEntry>) = Result.failure<Unit>(cause)
}
