package calebxzau.craftrdi.client.modcatalog.brief

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path

internal data class ModBriefMergeSummary(
    val pclPages: Int,
    val mcmodRecords: Int,
    val mergedBriefs: Int,
    val pclOnlyBriefs: Int,
    val filteredMcmodOnlyBriefs: Int,
    val projectMappings: Int,
    val projectNameOverrides: Int,
    val outputFile: Path
)

internal object ModBriefMergeGenerator {
    private val json = Json { prettyPrint = true }
    private val pageFileRegex = Regex("^([A-Za-z0-9._-]+)_(\\d+)\\.json$")

    fun generate(workingDir: Path = Path.of(".")): ModBriefMergeSummary {
        val pclFile = workingDir.resolve("WikiEntries.txt")
        require(Files.isRegularFile(pclFile)) { "找不到PCL数据文件: $pclFile" }
        val mcmodDataDir = workingDir.resolve("mcmod-data")
        require(Files.isDirectory(mcmodDataDir)) { "找不到MC百科缓存目录: $mcmodDataDir" }
        val pageFiles = cachedPageFiles(mcmodDataDir)
        require(pageFiles.isNotEmpty()) { "MC百科缓存目录中没有分页JSON: $mcmodDataDir" }

        val pclPages = PclWikiEntries.read(pclFile)
        val sourcedMcmodItems = pageFiles.flatMap { pageFile ->
            val items = try {
                json.decodeFromString<List<McmodBriefInfo>>(Files.readString(pageFile.path))
            } catch (cause: Exception) {
                throw IllegalStateException("无法解析MC百科缓存: ${pageFile.path}", cause)
            }
            items.map { SourcedMcmodInfo(pageFile.path, it) }
        }
        validateMcmodConflicts(sourcedMcmodItems)

        val mcmodItems = sourcedMcmodItems.map(SourcedMcmodInfo::info)
        val pclIds = pclPages.mapTo(linkedSetOf(), PclWikiPage::mcmodId)
        val mcmodIds = mcmodItems.mapTo(linkedSetOf(), McmodBriefInfo::mcmodId)
        val briefs = ModBriefMerger.merge(pclPages, mcmodItems)
        validateSlugConflicts(briefs)

        val outputFile = workingDir.resolve("mod_brief.json")
        writeTextAtomically(outputFile, json.encodeToString(briefs))
        return ModBriefMergeSummary(
            pclPages = pclPages.size,
            mcmodRecords = mcmodItems.size,
            mergedBriefs = briefs.size,
            pclOnlyBriefs = (pclIds - mcmodIds).size,
            filteredMcmodOnlyBriefs = (mcmodIds - pclIds).size,
            projectMappings = briefs.sumOf { it.projects.size },
            projectNameOverrides = briefs.sumOf { brief ->
                brief.projects.count { it.nameCnOverride != null }
            },
            outputFile = outputFile.toAbsolutePath().normalize()
        )
    }

    private fun cachedPageFiles(dataDir: Path): List<CachedPageFile> =
        Files.newDirectoryStream(dataDir).use { paths ->
            paths.mapNotNull { path ->
                val match = pageFileRegex.matchEntire(path.fileName.toString()) ?: return@mapNotNull null
                CachedPageFile(
                    mcVersion = match.groupValues[1],
                    pageNumber = match.groupValues[2].toInt(),
                    path = path
                )
            }.sortedWith(compareBy<CachedPageFile> { it.mcVersion }.thenBy { it.pageNumber })
        }

    private fun validateMcmodConflicts(items: List<SourcedMcmodInfo>) {
        val conflicts = buildList {
            items.groupBy { it.info.mcmodId }.forEach { (mcmodId, records) ->
                findFieldConflict(mcmodId, "name", records) { item ->
                    item.name.normalized()?.takeUnless { it == "class-$mcmodId" }
                }?.let { add(it) }
                findFieldConflict(mcmodId, "nameCn", records) { it.nameCn.normalized() }?.let { add(it) }
                findFieldConflict(mcmodId, "intro", records) { it.intro.normalized() }?.let { add(it) }
                findFieldConflict(mcmodId, "logoUrl", records) { it.logoUrl.normalized() }?.let { add(it) }
            }
        }
        check(conflicts.isEmpty()) {
            "MC百科缓存存在非空字段冲突:\n${conflicts.joinToString("\n")}"
        }
    }

    private fun findFieldConflict(
        mcmodId: Int,
        field: String,
        records: List<SourcedMcmodInfo>,
        value: (McmodBriefInfo) -> String?
    ): String? {
        val values = records.mapNotNull { record ->
            value(record.info)?.let { it to record.source.fileName.toString() }
        }.groupBy({ it.first }, { it.second })
        if (values.size <= 1) return null
        val details = values.entries.joinToString { (fieldValue, sources) ->
            "'$fieldValue' from ${sources.distinct().joinToString()}"
        }
        return "mcmodId=$mcmodId field=$field: $details"
    }

    private fun validateSlugConflicts(briefs: List<ModBrief>) {
        val curseForgeIds = linkedMapOf<String, Int>()
        val modrinthIds = linkedMapOf<String, Int>()
        val conflicts = mutableListOf<String>()
        briefs.forEach { brief ->
            brief.projects.forEach { project ->
                project.curseForgeSlug?.let { slug ->
                    registerSlug("CurseForge", slug, brief.mcmodId, curseForgeIds, conflicts)
                }
                project.modrinthSlug?.let { slug ->
                    registerSlug("Modrinth", slug, brief.mcmodId, modrinthIds, conflicts)
                }
            }
        }
        check(conflicts.isEmpty()) {
            "平台slug映射到多个mcmodId:\n${conflicts.joinToString("\n")}"
        }
    }

    private fun registerSlug(
        platform: String,
        slug: String,
        mcmodId: Int,
        idsBySlug: MutableMap<String, Int>,
        conflicts: MutableList<String>
    ) {
        val normalizedSlug = slug.lowercase()
        val previous = idsBySlug.putIfAbsent(normalizedSlug, mcmodId)
        if (previous != null && previous != mcmodId) {
            conflicts += "$platform slug='$slug' mcmodIds=$previous,$mcmodId"
        }
    }

    private fun String?.normalized(): String? = this?.trim()?.takeIf { it.isNotEmpty() }

    private data class CachedPageFile(
        val mcVersion: String,
        val pageNumber: Int,
        val path: Path
    )

    private data class SourcedMcmodInfo(
        val source: Path,
        val info: McmodBriefInfo
    )
}

fun main() {
    val summary = ModBriefMergeGenerator.generate()
    println("PCL页面数: ${summary.pclPages}")
    println("MC百科记录数: ${summary.mcmodRecords}")
    println("合并后记录数: ${summary.mergedBriefs}")
    println("PCL-only记录数: ${summary.pclOnlyBriefs}")
    println("过滤的MC百科-only记录数: ${summary.filteredMcmodOnlyBriefs}")
    println("项目映射数: ${summary.projectMappings}")
    println("项目级中文名覆盖数: ${summary.projectNameOverrides}")
    println("输出文件: ${summary.outputFile}")
}
