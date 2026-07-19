package calebxzau.craftrdi.client.modcatalog.brief.database

import calebxzau.craftrdi.client.modcatalog.brief.ModBriefCatalog
import io.github.oshai.kotlinlogging.KotlinLogging
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

private val logger = KotlinLogging.logger {}

internal fun openBundledSqliteModBriefCatalog(): ModBriefCatalog {
    val databaseFile = Files.createTempFile("craftrdi-mod-brief-", ".db")
    databaseFile.toFile().deleteOnExit()
    try {
        requireNotNull(ModBriefCatalog::class.java.getResourceAsStream("/mod_brief.db")) {
            "缺少内置模组目录数据库：mod_brief.db"
        }.use { input ->
            Files.copy(input, databaseFile, StandardCopyOption.REPLACE_EXISTING)
        }
        return TemporaryModBriefCatalog(createSqliteModBriefCatalog(databaseFile), databaseFile)
    } catch (error: Exception) {
        Files.deleteIfExists(databaseFile)
        throw error
    }
}

private class TemporaryModBriefCatalog(
    private val delegate: ModBriefCatalog,
    private val databaseFile: Path
) : ModBriefCatalog by delegate {
    override fun close() {
        try {
            delegate.close()
        } finally {
            runCatching { Files.deleteIfExists(databaseFile) }
                .onFailure { error -> logger.warn(error) { "删除临时MC百科Mod目录失败：$databaseFile" } }
        }
    }
}
