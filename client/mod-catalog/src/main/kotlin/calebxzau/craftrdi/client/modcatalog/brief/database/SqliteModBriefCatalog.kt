package calebxzau.craftrdi.client.modcatalog.brief.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import calebxzau.craftrdi.client.modcatalog.ModPlatform
import calebxzau.craftrdi.client.modcatalog.brief.ModBrief
import calebxzau.craftrdi.client.modcatalog.brief.ModBriefCatalog
import calebxzau.craftrdi.client.modcatalog.brief.ModBriefCatalogException
import calebxzau.craftrdi.client.modcatalog.brief.ModBriefProject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal fun createSqliteModBriefCatalog(databaseFile: Path): ModBriefCatalog {
    val normalizedPath = databaseFile.toAbsolutePath().normalize()
    if (!Files.isRegularFile(normalizedPath)) {
        throw ModBriefCatalogException.MissingDatabase(normalizedPath)
    }

    var driver: JdbcSqliteDriver? = null
    return try {
        driver = JdbcSqliteDriver(sqliteReadOnlyUrl(normalizedPath))
        val database = ModBriefDatabase(driver)
        val metadata = database.modBriefQueries.selectMetadata { formatVersion, _, _, modCount,
                                                                 projectCount, searchTermCount ->
            CatalogMetadata(formatVersion, modCount, projectCount, searchTermCount)
        }.executeAsOne()
        if (metadata.formatVersion != MOD_BRIEF_DATABASE_FORMAT_VERSION) {
            throw ModBriefCatalogException.IncompatibleFormat(
                expected = MOD_BRIEF_DATABASE_FORMAT_VERSION,
                actual = metadata.formatVersion
            )
        }
        val actualModCount = database.modBriefQueries.countMods().executeAsOne()
        val actualProjectCount = database.modBriefQueries.countProjects().executeAsOne()
        val actualSearchTermCount = database.modBriefQueries.countSearchTerms().executeAsOne()
        check(metadata.modCount == actualModCount) {
            "Mod count mismatch: expected=${metadata.modCount} actual=$actualModCount"
        }
        check(metadata.projectCount == actualProjectCount) {
            "Project count mismatch: expected=${metadata.projectCount} actual=$actualProjectCount"
        }
        check(metadata.searchTermCount == actualSearchTermCount) {
            "Search term count mismatch: expected=${metadata.searchTermCount} actual=$actualSearchTermCount"
        }
        SqliteModBriefCatalog(normalizedPath, database, driver)
    } catch (cause: ModBriefCatalogException) {
        driver?.close()
        throw cause
    } catch (cause: Exception) {
        driver?.close()
        throw ModBriefCatalogException.InvalidDatabase(normalizedPath, cause)
    }
}

private class SqliteModBriefCatalog(
    private val databaseFile: Path,
    private val database: ModBriefDatabase,
    private val driver: JdbcSqliteDriver,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
) : ModBriefCatalog {
    private val closed = AtomicBoolean()
    private val operationLock = ReentrantLock()

    override suspend fun findByMcmodId(mcmodId: Int): ModBrief? = executeCatalogQuery {
        database.modBriefQueries.selectByMcmodId(mcmodId.toLong(), ::mapRow)
            .executeAsList()
            .toBriefs()
            .singleOrNull()
    }

    override suspend fun findByProject(platform: ModPlatform, slug: String): ModBrief? {
        val normalizedSlug = slug.trim()
        require(normalizedSlug.isNotEmpty()) { "Project slug cannot be blank" }
        return executeCatalogQuery {
            val rows = when (platform) {
                ModPlatform.CURSEFORGE -> database.modBriefQueries
                    .selectByCurseForgeSlug(normalizedSlug, ::mapRow)
                    .executeAsList()

                ModPlatform.MODRINTH -> database.modBriefQueries
                    .selectByModrinthSlug(normalizedSlug, ::mapRow)
                    .executeAsList()
            }
            rows.toBriefs().singleOrNull()
        }
    }

    override suspend fun search(query: String, limit: Int): List<ModBrief> {
        require(limit in 1..ModBriefCatalog.MAX_SEARCH_LIMIT) {
            "Search limit must be between 1 and ${ModBriefCatalog.MAX_SEARCH_LIMIT}"
        }
        val normalizedQuery = normalizeModBriefQuery(query)
        return executeCatalogQuery {
            if (normalizedQuery.isEmpty()) {
                emptyList()
            } else {
                database.modBriefQueries.search(
                    normalizedQuery = normalizedQuery,
                    prefixPattern = "$normalizedQuery%",
                    resultLimit = limit.toLong(),
                    mapper = ::mapRow
                ).executeAsList().toBriefs()
            }
        }
    }

    override suspend fun popular(limit: Int): List<ModBrief> {
        require(limit in 1..ModBriefCatalog.MAX_SEARCH_LIMIT) {
            "Popular limit must be between 1 and ${ModBriefCatalog.MAX_SEARCH_LIMIT}"
        }
        return executeCatalogQuery {
            database.modBriefQueries.selectPopular(limit.toLong(), ::mapRow)
                .executeAsList()
                .toBriefs()
        }
    }

    override fun close() {
        operationLock.withLock {
            if (closed.compareAndSet(false, true)) driver.close()
        }
    }

    private suspend fun <T> executeCatalogQuery(block: () -> T): T = withContext(dispatcher) {
        operationLock.withLock {
            check(!closed.get()) { "ModBriefCatalog is closed" }
            try {
                block()
            } catch (cause: ModBriefCatalogException) {
                throw cause
            } catch (cause: Exception) {
                throw ModBriefCatalogException.InvalidDatabase(databaseFile, cause)
            }
        }
    }

    private fun mapRow(
        mcmodId: Long,
        popularity: Long,
        name: String,
        nameCn: String?,
        intro: String?,
        logoUrl: String?,
        projectOrder: Long?,
        curseForgeSlug: String?,
        modrinthSlug: String?,
        nameCnOverride: String?
    ) = ModBriefRow(
        mcmodId = mcmodId.toInt(),
        popularity = popularity.toInt(),
        name = name,
        nameCn = nameCn,
        intro = intro,
        logoUrl = logoUrl,
        projectOrder = projectOrder?.toInt(),
        curseForgeSlug = curseForgeSlug,
        modrinthSlug = modrinthSlug,
        nameCnOverride = nameCnOverride
    )

    private fun List<ModBriefRow>.toBriefs(): List<ModBrief> {
        val builders = linkedMapOf<Int, ModBriefBuilder>()
        forEach { row ->
            val builder = builders.getOrPut(row.mcmodId) { ModBriefBuilder(row) }
            if (row.projectOrder != null) {
                builder.projects += ModBriefProject(
                    curseForgeSlug = row.curseForgeSlug,
                    modrinthSlug = row.modrinthSlug,
                    nameCnOverride = row.nameCnOverride
                )
            }
        }
        return builders.values.map(ModBriefBuilder::build)
    }
}

private data class CatalogMetadata(
    val formatVersion: Long,
    val modCount: Long,
    val projectCount: Long,
    val searchTermCount: Long
)

private data class ModBriefRow(
    val mcmodId: Int,
    val popularity: Int,
    val name: String,
    val nameCn: String?,
    val intro: String?,
    val logoUrl: String?,
    val projectOrder: Int?,
    val curseForgeSlug: String?,
    val modrinthSlug: String?,
    val nameCnOverride: String?
)

private class ModBriefBuilder(row: ModBriefRow) {
    private val mcmodId = row.mcmodId
    private val popularity = row.popularity
    private val name = row.name
    private val nameCn = row.nameCn
    private val intro = row.intro
    private val logoUrl = row.logoUrl
    val projects = mutableListOf<ModBriefProject>()

    fun build() = ModBrief(
        mcmodId = mcmodId,
        popularity = popularity,
        name = name,
        nameCn = nameCn,
        intro = intro,
        logoUrl = logoUrl,
        projects = projects.toList()
    )
}
