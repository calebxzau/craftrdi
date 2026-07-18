package calebxzau.craftrdi.client.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

interface ModpackStore : AutoCloseable {
    fun observeAll(): Flow<List<Modpack>>
    suspend fun list(): Result<List<Modpack>>
    suspend fun find(id: UUID): Result<Modpack?>
    suspend fun findByName(name: String): Result<Modpack?>
    suspend fun save(modpack: Modpack): Result<Unit>
    suspend fun delete(id: UUID): Result<Unit>
    override fun close() = Unit
}

class SqlDelightModpackStore(
    private val database: CraftRdiDatabase,
    private val driver: SqlDriver? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : ModpackStore {
    override fun observeAll(): Flow<List<Modpack>> =
        database.modpackQueries.selectAll(::mapModpack).asFlow().mapToList(dispatcher)

    override suspend fun list(): Result<List<Modpack>> = withContext(dispatcher) {
        storageResult {
            database.modpackQueries.selectAll(::mapModpack).executeAsList()
        }
    }

    override suspend fun find(id: UUID): Result<Modpack?> = withContext(dispatcher) {
        storageResult {
            database.modpackQueries.selectById(id.toString(), ::mapModpack).executeAsOneOrNull()
        }
    }

    override suspend fun findByName(name: String): Result<Modpack?> = withContext(dispatcher) {
        storageResult {
            database.modpackQueries.selectByName(name, ::mapModpack).executeAsOneOrNull()
        }
    }

    override suspend fun save(modpack: Modpack): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.transaction {
                if (database.modpackQueries.selectById(modpack.id.toString()).executeAsOneOrNull() == null) {
                    database.modpackQueries.insert(
                        id = modpack.id.toString(),
                        name = modpack.name,
                        comment = modpack.comment,
                        icon_url = modpack.iconUrl,
                        download_url = modpack.downloadUrl,
                        mc_ver = modpack.mcVer.name,
                        loader = modpack.loader.name
                    )
                } else {
                    database.modpackQueries.updateById(
                        name = modpack.name,
                        comment = modpack.comment,
                        icon_url = modpack.iconUrl,
                        download_url = modpack.downloadUrl,
                        mc_ver = modpack.mcVer.name,
                        loader = modpack.loader.name,
                        id = modpack.id.toString()
                    )
                }
            }
            Unit
        }
    }

    override suspend fun delete(id: UUID): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.transaction {
                database.modpackQueries.deletePlayRecordsByModpack(id.toString())
                database.modpackQueries.deleteById(id.toString())
            }
            Unit
        }
    }

    override fun close() {
        driver?.close()
    }

    private fun mapModpack(
        id: String,
        name: String,
        comment: String?,
        iconUrl: String?,
        downloadUrl: String?,
        mcVer: String,
        loader: String
    ) = Modpack(
        id = UUID.fromString(id),
        name = name,
        comment = comment,
        iconUrl = iconUrl,
        downloadUrl = downloadUrl,
        mcVer = McVersion.valueOf(mcVer),
        loader = ModLoader.valueOf(loader)
    )
}

fun createModpackStore(
    databaseFile: Path,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
): ModpackStore {
    var driver: JdbcSqliteDriver? = null
    return try {
        val newDatabase = Files.notExists(databaseFile)
        driver = JdbcSqliteDriver("jdbc:sqlite:${databaseFile.toAbsolutePath()}")
        initializeDatabaseSchema(driver, newDatabase)
        SqlDelightModpackStore(
            database = CraftRdiDatabase(driver),
            driver = driver,
            dispatcher = dispatcher
        )
    } catch (exception: Exception) {
        driver?.close()
        FailedModpackStore(exception)
    }
}

private class FailedModpackStore(
    private val cause: Throwable
) : ModpackStore {
    override fun observeAll(): Flow<List<Modpack>> = flow { throw cause }
    override suspend fun list(): Result<List<Modpack>> = Result.failure(cause)
    override suspend fun find(id: UUID): Result<Modpack?> = Result.failure(cause)
    override suspend fun findByName(name: String): Result<Modpack?> = Result.failure(cause)
    override suspend fun save(modpack: Modpack): Result<Unit> = Result.failure(cause)
    override suspend fun delete(id: UUID): Result<Unit> = Result.failure(cause)
}
