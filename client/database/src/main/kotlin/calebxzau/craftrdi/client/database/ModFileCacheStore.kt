package calebxzau.craftrdi.client.database

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

data class ModFileCacheEntry(
    val modpackId: UUID,
    val fileName: String,
    val fileSize: Long,
    val modifiedAt: Long,
    val sha1: String,
    val murmur2: Long,
    val displayName: String,
    val version: String?,
    val summary: String?,
    val iconUrl: String?,
    val platform: String?,
    val projectId: String?,
    val projectSlug: String?,
    val projectName: String?,
    val fileId: String?,
    val checkedAt: Long,
    val alternatePlatform: String? = null,
    val alternateProjectId: String? = null,
    val alternateFileId: String? = null
)

interface ModFileCacheStore : AutoCloseable {
    suspend fun list(modpackId: UUID): Result<List<ModFileCacheEntry>>
    suspend fun replace(modpackId: UUID, entries: List<ModFileCacheEntry>): Result<Unit>
    suspend fun layout(modpackId: UUID): Result<String?>
    suspend fun saveLayout(modpackId: UUID, layout: String): Result<Unit>
    override fun close() = Unit
}

class SqlDelightModFileCacheStore(
    private val database: CraftRdiDatabase,
    private val driver: SqlDriver? = null,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : ModFileCacheStore {
    override suspend fun list(modpackId: UUID): Result<List<ModFileCacheEntry>> = withContext(dispatcher) {
        storageResult {
            database.modFileCacheQueries.selectByModpack(modpackId.toString(), ::mapEntry).executeAsList()
        }
    }

    override suspend fun replace(modpackId: UUID, entries: List<ModFileCacheEntry>): Result<Unit> =
        withContext(dispatcher) {
            storageResult {
                database.transaction {
                    database.modFileCacheQueries.deleteByModpack(modpackId.toString())
                    entries.forEach { entry ->
                        database.modFileCacheQueries.insertCache(
                            modpack_id = entry.modpackId.toString(),
                            file_name = entry.fileName,
                            file_size = entry.fileSize,
                            modified_at = entry.modifiedAt,
                            sha1 = entry.sha1,
                            murmur2 = entry.murmur2,
                            display_name = entry.displayName,
                            version = entry.version,
                            summary = entry.summary,
                            icon_url = entry.iconUrl,
                            platform = entry.platform,
                            project_id = entry.projectId,
                            project_slug = entry.projectSlug,
                            project_name = entry.projectName,
                            file_id = entry.fileId,
                            alternate_platform = entry.alternatePlatform,
                            alternate_project_id = entry.alternateProjectId,
                            alternate_file_id = entry.alternateFileId,
                            checked_at = entry.checkedAt
                        )
                    }
                }
            }
        }

    override suspend fun layout(modpackId: UUID): Result<String?> = withContext(dispatcher) {
        storageResult {
            database.modFileCacheQueries.selectLayout(modpackId.toString()).executeAsOneOrNull()
        }
    }

    override suspend fun saveLayout(modpackId: UUID, layout: String): Result<Unit> = withContext(dispatcher) {
        storageResult {
            database.modFileCacheQueries.upsertLayout(modpackId.toString(), layout)
            Unit
        }
    }

    override fun close() {
        driver?.close()
    }

    private fun mapEntry(
        modpackId: String,
        fileName: String,
        fileSize: Long,
        modifiedAt: Long,
        sha1: String,
        murmur2: Long,
        displayName: String,
        version: String?,
        summary: String?,
        iconUrl: String?,
        platform: String?,
        projectId: String?,
        projectSlug: String?,
        projectName: String?,
        fileId: String?,
        alternatePlatform: String?,
        alternateProjectId: String?,
        alternateFileId: String?,
        checkedAt: Long
    ) = ModFileCacheEntry(
        modpackId = UUID.fromString(modpackId),
        fileName = fileName,
        fileSize = fileSize,
        modifiedAt = modifiedAt,
        sha1 = sha1,
        murmur2 = murmur2,
        displayName = displayName,
        version = version,
        summary = summary,
        iconUrl = iconUrl,
        platform = platform,
        projectId = projectId,
        projectSlug = projectSlug,
        projectName = projectName,
        fileId = fileId,
        checkedAt = checkedAt,
        alternatePlatform = alternatePlatform,
        alternateProjectId = alternateProjectId,
        alternateFileId = alternateFileId
    )
}

fun createModFileCacheStore(
    databaseFile: Path,
    dispatcher: CoroutineDispatcher = Dispatchers.IO
): ModFileCacheStore {
    var driver: JdbcSqliteDriver? = null
    return try {
        val newDatabase = Files.notExists(databaseFile)
        driver = JdbcSqliteDriver("jdbc:sqlite:${databaseFile.toAbsolutePath()}")
        initializeDatabaseSchema(driver, newDatabase)
        SqlDelightModFileCacheStore(CraftRdiDatabase(driver), driver, dispatcher)
    } catch (exception: Exception) {
        driver?.close()
        FailedModFileCacheStore(exception)
    }
}

private class FailedModFileCacheStore(
    private val cause: Throwable
) : ModFileCacheStore {
    override suspend fun list(modpackId: UUID) = Result.failure<List<ModFileCacheEntry>>(cause)
    override suspend fun replace(modpackId: UUID, entries: List<ModFileCacheEntry>) = Result.failure<Unit>(cause)
    override suspend fun layout(modpackId: UUID) = Result.failure<String?>(cause)
    override suspend fun saveLayout(modpackId: UUID, layout: String) = Result.failure<Unit>(cause)
}
