package calebxzau.craftrdi.client.modcatalog.brief.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.calculateDigest
import calebxzau.craftrdi.client.modcatalog.brief.ModBrief
import calebxzau.craftrdi.client.modcatalog.brief.replaceFileAtomically
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.sql.DriverManager
import java.util.HexFormat
import java.util.Locale
import java.util.Properties
import kotlin.io.path.fileSize

internal const val MOD_BRIEF_DATABASE_FORMAT_VERSION = 1L

internal data class ModBriefSqliteConversionSummary(
    val skipped: Boolean,
    val modCount: Long,
    val projectCount: Long,
    val searchTermCount: Long,
    val outputFile: Path,
    val outputBytes: Long,
    val elapsedMillis: Long
)

internal object ModBriefSqliteConverter {
    private val logger = KotlinLogging.logger {}
    private val json = Json

    fun convert(workingDir: Path = Path.of(".")): ModBriefSqliteConversionSummary {
        val startedAt = System.currentTimeMillis()
        val inputFile = workingDir.resolve("mod_brief.json")
        require(Files.isRegularFile(inputFile)) { "找不到模组简要信息文件: $inputFile" }
        val outputFile = workingDir.resolve("mod_brief.db")
        val temporaryFile = workingDir.resolve("mod_brief.db.tmp")
        val aliases = loadPinyinAliases()
        val sourceJsonSha1 = inputFile.calculateDigest(DigestAlgorithm.SHA1)
        val aliasesSha1 = aliases.bytes.sha1()

        logger.info { "开始转换模组简要信息: input=${inputFile.toAbsolutePath().normalize()} size=${inputFile.fileSize()}" }
        logger.info { "输入摘要: jsonSha1=$sourceJsonSha1 aliasesSha1=$aliasesSha1" }

        readCurrentMetadata(outputFile)?.takeIf { metadata ->
            metadata.formatVersion == MOD_BRIEF_DATABASE_FORMAT_VERSION &&
                metadata.sourceJsonSha1 == sourceJsonSha1 &&
                metadata.aliasesSha1 == aliasesSha1 &&
                metadata.hasExpectedCounts
        }?.let { metadata ->
            logger.info { "输入未变化，跳过SQLite转换: ${outputFile.toAbsolutePath().normalize()}" }
            return ModBriefSqliteConversionSummary(
                skipped = true,
                modCount = metadata.modCount,
                projectCount = metadata.projectCount,
                searchTermCount = metadata.searchTermCount,
                outputFile = outputFile.toAbsolutePath().normalize(),
                outputBytes = outputFile.fileSize(),
                elapsedMillis = System.currentTimeMillis() - startedAt
            )
        }

        val briefs = try {
            json.decodeFromString<List<ModBrief>>(Files.readString(inputFile))
        } catch (cause: Exception) {
            throw IllegalStateException("无法解析模组简要信息文件: $inputFile", cause)
        }
        validateBriefs(briefs, aliases.byMcmodId)
        Files.deleteIfExists(temporaryFile)

        val properties = Properties().apply {
            setProperty("foreign_keys", "true")
            setProperty("journal_mode", "OFF")
            setProperty("synchronous", "OFF")
            setProperty("temp_store", "MEMORY")
        }
        var driver: JdbcSqliteDriver? = null
        var stage = "初始化"
        var currentMcmodId: Int? = null
        try {
            stage = "加载拼音词典"
            val searchTermGenerator = ModBriefSearchTermGenerator()
            stage = "创建SQLite schema"
            driver = JdbcSqliteDriver(sqliteWriteUrl(temporaryFile), properties)
            ModBriefDatabase.Schema.create(driver).value
            val database = ModBriefDatabase(driver)
            var projectCount = 0L
            var searchTermCount = 0L
            stage = "写入数据"
            database.transaction {
                briefs.sortedBy(ModBrief::mcmodId).forEachIndexed { index, brief ->
                    currentMcmodId = brief.mcmodId
                    database.modBriefQueries.insertModBrief(
                        mcmod_id = brief.mcmodId.toLong(),
                        popularity = brief.popularity.toLong(),
                        name = brief.name,
                        name_cn = brief.nameCn,
                        intro = brief.intro,
                        logo_url = brief.logoUrl
                    )
                    brief.projects.forEachIndexed { projectOrder, project ->
                        database.modBriefQueries.insertProject(
                            mcmod_id = brief.mcmodId.toLong(),
                            project_order = projectOrder.toLong(),
                            curseforge_slug = project.curseForgeSlug,
                            modrinth_slug = project.modrinthSlug,
                            name_cn_override = project.nameCnOverride
                        )
                        projectCount++
                    }
                    searchTermGenerator.generate(brief, aliases.byMcmodId[brief.mcmodId].orEmpty())
                        .toSortedMap()
                        .forEach { (term, weight) ->
                            database.modBriefQueries.insertSearchTerm(
                                mcmod_id = brief.mcmodId.toLong(),
                                normalized_term = term,
                                weight = weight.toLong()
                            )
                            searchTermCount++
                        }
                    if ((index + 1) % 1_000 == 0) {
                        logger.info { "SQLite转换进度: ${index + 1}/${briefs.size}" }
                    }
                }
                database.modBriefQueries.insertMetadata(
                    format_version = MOD_BRIEF_DATABASE_FORMAT_VERSION,
                    source_json_sha1 = sourceJsonSha1,
                    pinyin_aliases_sha1 = aliasesSha1,
                    mod_count = briefs.size.toLong(),
                    project_count = projectCount,
                    search_term_count = searchTermCount
                )
            }
            driver.close()
            driver = null

            currentMcmodId = null
            stage = "检查并优化数据库"
            finalizeDatabase(temporaryFile)
            stage = "替换正式数据库"
            replaceFileAtomically(temporaryFile, outputFile)
            val elapsedMillis = System.currentTimeMillis() - startedAt
            logger.info {
                "SQLite转换完成: mods=${briefs.size} projects=$projectCount searchTerms=$searchTermCount " +
                    "size=${outputFile.fileSize()} elapsed=${elapsedMillis}ms output=${outputFile.toAbsolutePath().normalize()}"
            }
            return ModBriefSqliteConversionSummary(
                skipped = false,
                modCount = briefs.size.toLong(),
                projectCount = projectCount,
                searchTermCount = searchTermCount,
                outputFile = outputFile.toAbsolutePath().normalize(),
                outputBytes = outputFile.fileSize(),
                elapsedMillis = elapsedMillis
            )
        } catch (cause: Exception) {
            driver?.close()
            Files.deleteIfExists(temporaryFile)
            logger.error(cause) {
                "SQLite转换失败: stage=$stage" + (currentMcmodId?.let { " mcmodId=$it" } ?: "")
            }
            throw cause
        }
    }

    private fun validateBriefs(briefs: List<ModBrief>, aliases: Map<Int, List<String>>) {
        val ids = hashSetOf<Int>()
        val curseForgeSlugs = hashMapOf<String, Int>()
        val modrinthSlugs = hashMapOf<String, Int>()
        briefs.forEach { brief ->
            require(brief.mcmodId > 0) { "mcmodId必须大于0: ${brief.mcmodId}" }
            require(ids.add(brief.mcmodId)) { "mcmodId重复: ${brief.mcmodId}" }
            require(brief.popularity >= 0) { "热度不能为负数: mcmodId=${brief.mcmodId}" }
            require(brief.name.isNotBlank()) { "英文名不能为空: mcmodId=${brief.mcmodId}" }
            require(brief.projects.isNotEmpty()) { "项目映射不能为空: mcmodId=${brief.mcmodId}" }
            brief.projects.forEach { project ->
                project.curseForgeSlug?.let { slug ->
                    registerSlug("CurseForge", slug, brief.mcmodId, curseForgeSlugs)
                }
                project.modrinthSlug?.let { slug ->
                    registerSlug("Modrinth", slug, brief.mcmodId, modrinthSlugs)
                }
            }
        }
        val unknownAliasIds = aliases.keys - ids
        require(unknownAliasIds.isEmpty()) { "拼音别名引用不存在的mcmodId: ${unknownAliasIds.sorted().joinToString()}" }
    }

    private fun registerSlug(platform: String, slug: String, mcmodId: Int, idsBySlug: MutableMap<String, Int>) {
        require(slug.isNotBlank()) { "$platform slug不能为空: mcmodId=$mcmodId" }
        val normalized = slug.lowercase(Locale.ROOT)
        val previous = idsBySlug.putIfAbsent(normalized, mcmodId)
        require(previous == null) { "$platform slug重复: slug='$slug' mcmodIds=$previous,$mcmodId" }
    }

    private fun readCurrentMetadata(databaseFile: Path): ExistingMetadata? {
        if (!Files.isRegularFile(databaseFile)) return null
        var driver: JdbcSqliteDriver? = null
        return try {
            driver = JdbcSqliteDriver(sqliteReadOnlyUrl(databaseFile))
            val database = ModBriefDatabase(driver)
            val stored = database.modBriefQueries.selectMetadata { formatVersion, jsonSha1, aliasesSha1,
                                                                   modCount, projectCount, searchTermCount ->
                ExistingMetadata(
                    formatVersion = formatVersion,
                    sourceJsonSha1 = jsonSha1,
                    aliasesSha1 = aliasesSha1,
                    modCount = modCount,
                    projectCount = projectCount,
                    searchTermCount = searchTermCount,
                    actualModCount = 0,
                    actualProjectCount = 0,
                    actualSearchTermCount = 0
                )
            }.executeAsOneOrNull()
            val metadata = stored?.copy(
                actualModCount = database.modBriefQueries.countMods().executeAsOne(),
                actualProjectCount = database.modBriefQueries.countProjects().executeAsOne(),
                actualSearchTermCount = database.modBriefQueries.countSearchTerms().executeAsOne()
            )
            driver.close()
            metadata
        } catch (cause: Exception) {
            driver?.close()
            logger.warn(cause) { "现有mod_brief.db无效，将重新生成" }
            null
        }
    }

    private fun finalizeDatabase(databaseFile: Path) {
        DriverManager.getConnection(sqliteWriteUrl(databaseFile)).use { connection ->
            connection.createStatement().use { statement ->
                statement.execute("PRAGMA journal_mode=DELETE")
                statement.execute("ANALYZE")
                statement.execute("PRAGMA optimize")
                statement.executeQuery("PRAGMA foreign_key_check").use { result ->
                    check(!result.next()) { "SQLite外键检查失败" }
                }
                statement.executeQuery("PRAGMA integrity_check").use { result ->
                    check(result.next() && result.getString(1) == "ok") { "SQLite完整性检查失败" }
                }
            }
        }
    }

    private fun loadPinyinAliases(): PinyinAliases {
        val bytes = ModBriefSqliteConverter::class.java
            .getResourceAsStream("/mod_brief_pinyin_aliases.txt")
            ?.use { it.readAllBytes() }
            ?: error("找不到拼音别名资源: mod_brief_pinyin_aliases.txt")
        val aliases = linkedMapOf<Int, MutableList<String>>()
        bytes.toString(Charsets.UTF_8).lineSequence().forEachIndexed { index, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('#')) return@forEachIndexed
            val parts = line.split('|').map(String::trim)
            require(parts.size >= 2) { "拼音别名格式错误: line=${index + 1}" }
            val mcmodId = parts.first().toIntOrNull()
                ?: throw IllegalArgumentException("拼音别名mcmodId无效: line=${index + 1}")
            val values = parts.drop(1).filter(String::isNotEmpty)
            require(values.isNotEmpty()) { "拼音别名不能为空: line=${index + 1}" }
            aliases.getOrPut(mcmodId, ::mutableListOf).addAll(values)
        }
        return PinyinAliases(bytes, aliases.mapValues { (_, values) -> values.distinct() })
    }

    private fun ByteArray.sha1(): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(this))

    private data class PinyinAliases(
        val bytes: ByteArray,
        val byMcmodId: Map<Int, List<String>>
    )

    private data class ExistingMetadata(
        val formatVersion: Long,
        val sourceJsonSha1: String,
        val aliasesSha1: String,
        val modCount: Long,
        val projectCount: Long,
        val searchTermCount: Long,
        val actualModCount: Long,
        val actualProjectCount: Long,
        val actualSearchTermCount: Long
    ) {
        val hasExpectedCounts: Boolean
            get() = modCount == actualModCount &&
                projectCount == actualProjectCount &&
                searchTermCount == actualSearchTermCount
    }
}

internal fun sqliteWriteUrl(path: Path): String = "jdbc:sqlite:${path.toAbsolutePath().normalize()}"

internal fun sqliteReadOnlyUrl(path: Path): String = "jdbc:sqlite:${path.toAbsolutePath().normalize().toUri()}?mode=ro"
