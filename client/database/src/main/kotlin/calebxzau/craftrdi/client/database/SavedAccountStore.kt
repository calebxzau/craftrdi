package calebxzau.craftrdi.client.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path

data class SavedAccount(
    val qq: String,
    val name: String,
    val password: String,
    val lastSuccessAt: Long,
    val isLastLogged: Boolean = false
)

interface SavedAccountStore : AutoCloseable {
    suspend fun list(): Result<List<SavedAccount>>
    suspend fun recordSuccessfulLogin(account: SavedAccount): Result<Unit>
    suspend fun clearLastLogged(): Result<Unit>
    suspend fun delete(qq: String): Result<Unit>
    override fun close() = Unit
}

class SqlDelightSavedAccountStore(
    private val database: CraftRdiDatabase,
    private val driver: SqlDriver? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : SavedAccountStore {
    override suspend fun list(): Result<List<SavedAccount>> = withContext(dispatcher) {
        storageResult {
            database.savedAccountQueries.selectAll(::mapAccount).executeAsList()
        }
    }

    override suspend fun recordSuccessfulLogin(account: SavedAccount): Result<Unit> =
        withContext(dispatcher) {
            storageResult {
                database.transaction {
                    database.savedAccountQueries.clearLastLogged()
                    database.savedAccountQueries.upsertAccount(
                        qq = account.qq,
                        name = account.name,
                        password = account.password,
                        last_success_at = account.lastSuccessAt
                    )
                }
            }
        }

    override suspend fun clearLastLogged(): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.savedAccountQueries.clearLastLogged()
            Unit
        }
    }

    override suspend fun delete(qq: String): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.savedAccountQueries.deleteByQq(qq)
            Unit
        }
    }

    override fun close() {
        driver?.close()
    }

    private fun mapAccount(
        qq: String,
        name: String,
        password: String,
        lastSuccessAt: Long,
        isLastLogged: Long
    ) = SavedAccount(
        qq = qq,
        name = name,
        password = password,
        lastSuccessAt = lastSuccessAt,
        isLastLogged = isLastLogged == 1L
    )
}

fun createSavedAccountStore(
    databaseFile: Path,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
): SavedAccountStore {
    var driver: JdbcSqliteDriver? = null
    return try {
        val newDatabase = Files.notExists(databaseFile)
        driver = JdbcSqliteDriver("jdbc:sqlite:${databaseFile.toAbsolutePath()}")
        initializeDatabaseSchema(driver, newDatabase)
        SqlDelightSavedAccountStore(
            database = CraftRdiDatabase(driver),
            driver = driver,
            dispatcher = dispatcher
        )
    } catch (exception: Exception) {
        driver?.close()
        FailedSavedAccountStore(exception)
    }
}

internal inline fun <T> storageResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (exception: CancellationException) {
    throw exception
} catch (exception: Exception) {
    Result.failure(exception)
}

private class FailedSavedAccountStore(
    private val cause: Throwable
) : SavedAccountStore {
    override suspend fun list(): Result<List<SavedAccount>> = Result.failure(cause)
    override suspend fun recordSuccessfulLogin(account: SavedAccount): Result<Unit> = Result.failure(cause)
    override suspend fun clearLastLogged(): Result<Unit> = Result.failure(cause)
    override suspend fun delete(qq: String): Result<Unit> = Result.failure(cause)
}
