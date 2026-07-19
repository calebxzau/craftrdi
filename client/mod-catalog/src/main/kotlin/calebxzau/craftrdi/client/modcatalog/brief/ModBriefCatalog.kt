package calebxzau.craftrdi.client.modcatalog.brief

import calebxzau.craftrdi.client.modcatalog.ModPlatform
import calebxzau.craftrdi.client.modcatalog.brief.database.createSqliteModBriefCatalog
import calebxzau.craftrdi.client.modcatalog.brief.database.openBundledSqliteModBriefCatalog
import java.nio.file.Path

interface ModBriefCatalog : AutoCloseable {
    suspend fun findByMcmodId(mcmodId: Int): ModBrief?

    suspend fun findByProject(platform: ModPlatform, slug: String): ModBrief?

    suspend fun search(query: String, limit: Int = DEFAULT_SEARCH_LIMIT): List<ModBrief>

    suspend fun popular(limit: Int = DEFAULT_SEARCH_LIMIT): List<ModBrief>

    override fun close() = Unit

    companion object {
        const val DEFAULT_SEARCH_LIMIT = 50
        const val MAX_SEARCH_LIMIT = 100
    }
}

fun openModBriefCatalog(databaseFile: Path): ModBriefCatalog =
    createSqliteModBriefCatalog(databaseFile)

fun openBundledModBriefCatalog(): ModBriefCatalog =
    openBundledSqliteModBriefCatalog()

sealed class ModBriefCatalogException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause) {
    class MissingDatabase(val path: Path) : ModBriefCatalogException("找不到模组目录数据库: $path")

    class IncompatibleFormat(
        val expected: Long,
        val actual: Long
    ) : ModBriefCatalogException("模组目录数据库格式不兼容: expected=$expected actual=$actual")

    class InvalidDatabase(
        val path: Path,
        cause: Throwable
    ) : ModBriefCatalogException("模组目录数据库无效: $path", cause)
}
