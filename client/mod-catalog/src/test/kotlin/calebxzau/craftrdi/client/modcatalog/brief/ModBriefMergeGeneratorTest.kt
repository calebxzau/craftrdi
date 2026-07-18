package calebxzau.craftrdi.client.modcatalog.brief

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ModBriefMergeGeneratorTest {
    private val json = Json { prettyPrint = true }

    @Test
    fun generatesMergedJsonAndFiltersMcmodOnlyRecords() {
        val workingDir = Files.createTempDirectory("craftrdi-brief-merge")
        try {
            workingDir.resolve("WikiEntries.txt").writeText("example-mod@|示例模组\n001")
            val dataDir = Files.createDirectories(workingDir.resolve("mcmod-data"))
            dataDir.resolve("1.20.1_1.json").writeText(
                json.encodeToString(
                    listOf(
                        McmodBriefInfo(1, "https://example.test/icon.png", "Example Mod", "示例模组", "介绍"),
                        McmodBriefInfo(2, "", "MCMod Only", null, "")
                    )
                )
            )

            val summary = ModBriefMergeGenerator.generate(workingDir)
            val briefs = json.decodeFromString<List<ModBrief>>(summary.outputFile.readText())

            assertEquals(1, briefs.size)
            assertEquals(1, briefs.single().mcmodId)
            assertEquals(1, summary.filteredMcmodOnlyBriefs)
            assertEquals(1, summary.projectMappings)
        } finally {
            workingDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun rejectsConflictingMcmodFieldsWithoutReplacingExistingOutput() {
        val workingDir = Files.createTempDirectory("craftrdi-brief-conflict")
        try {
            workingDir.resolve("WikiEntries.txt").writeText("example-mod|示例模组\n001")
            workingDir.resolve("mod_brief.json").writeText("previous")
            val dataDir = Files.createDirectories(workingDir.resolve("mcmod-data"))
            dataDir.resolve("1.20.1_1.json").writeText(
                json.encodeToString(listOf(McmodBriefInfo(1, "", "First Name", null, "")))
            )
            dataDir.resolve("1.21.1_1.json").writeText(
                json.encodeToString(listOf(McmodBriefInfo(1, "", "Second Name", null, "")))
            )

            assertFailsWith<IllegalStateException> {
                ModBriefMergeGenerator.generate(workingDir)
            }
            assertEquals("previous", workingDir.resolve("mod_brief.json").readText())
        } finally {
            workingDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun complementsBlankMcmodFieldsAcrossMinecraftVersions() {
        val workingDir = Files.createTempDirectory("craftrdi-brief-complement")
        try {
            workingDir.resolve("WikiEntries.txt").writeText("example-mod|示例模组\n001")
            val dataDir = Files.createDirectories(workingDir.resolve("mcmod-data"))
            dataDir.resolve("1.20.1_1.json").writeText(
                json.encodeToString(listOf(McmodBriefInfo(1, "", "Example Mod", null, "")))
            )
            dataDir.resolve("1.21.1_1.json").writeText(
                json.encodeToString(
                    listOf(McmodBriefInfo(1, "https://example.test/icon.png", "", "示例模组", "介绍"))
                )
            )

            val summary = ModBriefMergeGenerator.generate(workingDir)
            val brief = json.decodeFromString<List<ModBrief>>(summary.outputFile.readText()).single()

            assertEquals("Example Mod", brief.name)
            assertEquals("示例模组", brief.nameCn)
            assertEquals("介绍", brief.intro)
            assertEquals("https://example.test/icon.png", brief.logoUrl)
        } finally {
            workingDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun rejectsPlatformSlugMappedToDifferentMcmodIds() {
        val workingDir = Files.createTempDirectory("craftrdi-brief-slug-conflict")
        try {
            workingDir.resolve("WikiEntries.txt").writeText(
                "duplicate-slug|第一个\n" +
                    "duplicate-slug|第二个\n" +
                    "001002"
            )
            val dataDir = Files.createDirectories(workingDir.resolve("mcmod-data"))
            dataDir.resolve("1.20.1_1.json").writeText("[]")

            assertFailsWith<IllegalStateException> {
                ModBriefMergeGenerator.generate(workingDir)
            }
        } finally {
            workingDir.toFile().deleteRecursively()
        }
    }
}
