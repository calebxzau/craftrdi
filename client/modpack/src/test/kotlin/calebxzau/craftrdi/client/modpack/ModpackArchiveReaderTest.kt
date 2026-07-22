package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.client.download.DigestAlgorithm
import calebxzau.craftrdi.client.download.ExpectedDigest
import calebxzau.craftrdi.client.modcatalog.BatchLookup
import calebxzau.craftrdi.client.modcatalog.LocalFileMatch
import calebxzau.craftrdi.client.modcatalog.LocalModMatchResult
import calebxzau.craftrdi.client.modcatalog.ModCatalog
import calebxzau.craftrdi.client.modcatalog.ModFile
import calebxzau.craftrdi.client.modcatalog.ModFileFilter
import calebxzau.craftrdi.client.modcatalog.ModFileRef
import calebxzau.craftrdi.client.modcatalog.ModProject
import calebxzau.craftrdi.client.modcatalog.ModProjectRef
import calebxzau.craftrdi.client.modcatalog.ModPlatform
import calebxzau.craftrdi.client.modcatalog.ReleaseChannel
import calebxzau.craftrdi.client.modcatalog.ResolvedDownload
import calebxzau.craftrdi.client.modcatalog.SearchPage
import calebxzau.craftrdi.client.modcatalog.SearchRequest
import calebxzau.craftrdi.client.modcatalog.UnifiedModCatalog
import calebxzau.craftrdi.client.modcatalog.brief.ModBrief
import calebxzau.craftrdi.client.modcatalog.brief.ModBriefCatalog
import calebxzau.craftrdi.client.modcatalog.brief.ModBriefProject
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModpackArchiveReaderTest {
    private val reader = ModpackArchiveReader(UnifiedModCatalog(UnsupportedCatalog, null))

    @Test
    fun readsModrinthClientFilesAndOverrideLayers() {
        val archive = archive(
            "modrinth.index.json" to """
                {
                  "formatVersion": 1,
                  "game": "minecraft",
                  "name": "Example Pack",
                  "summary": "Example summary",
                  "dependencies": {"minecraft": "1.20.1", "forge": "47.1.0"},
                  "files": [
                    {
                      "path": "mods/required.jar",
                      "hashes": {"sha1": "1111111111111111111111111111111111111111"},
                      "downloads": ["https://cdn.modrinth.com/data/a/versions/b/required.jar"],
                      "fileSize": 10,
                      "env": {"client": "required"}
                    },
                    {
                      "path": "mods/optional.jar",
                      "hashes": {"sha1": "2222222222222222222222222222222222222222"},
                      "downloads": ["https://cdn.modrinth.com/data/a/versions/c/optional.jar"],
                      "fileSize": 20,
                      "env": {"client": "optional"}
                    },
                    {
                      "path": "mods/server.jar",
                      "hashes": {"sha1": "3333333333333333333333333333333333333333"},
                      "downloads": ["https://cdn.modrinth.com/data/a/versions/d/server.jar"],
                      "fileSize": 30,
                      "env": {"client": "unsupported"}
                    }
                  ]
                }
            """.trimIndent(),
            "overrides/config/example.toml" to "base",
            "client-overrides/config/example.toml" to "client",
            "server-overrides/config/server.toml" to "server"
        )

        val preview = kotlinx.coroutines.runBlocking { reader.inspect(archive) }

        assertEquals("Example Pack", preview.name)
        assertEquals(1, preview.requiredFiles.size)
        assertEquals(1, preview.optionalFiles.size)
        assertEquals("required.jar", preview.requiredFiles.single().displayName)
        assertEquals(null, preview.requiredFiles.single().summary)
        assertEquals(listOf(0, 1), preview.overrides.map { it.layer })
        assertFalse(preview.files.any { it.targetPath.endsWith("server.jar") })
    }

    @Test
    fun resolvesCurseForgeManifestFiles() {
        val archive = archive(
            "manifest.json" to """
                {
                  "name": "Curse Pack",
                  "minecraft": {
                    "version": "1.20.1",
                    "modLoaders": [{"id": "forge-47.1.0", "primary": true}]
                  },
                  "overrides": "overrides",
                  "files": [{"projectID": 10, "fileID": 20, "required": false}]
                }
            """.trimIndent(),
            "overrides/config/example.toml" to "value"
        )

        val preview = kotlinx.coroutines.runBlocking {
            ModpackArchiveReader(UnifiedModCatalog(CurseCatalog, LocalizedBriefCatalog)).inspect(archive)
        }

        assertEquals(ModpackArchiveFormat.CURSEFORGE, preview.format)
        assertEquals("mods/example.jar", preview.optionalFiles.single().targetPath)
        assertEquals("示例模组", preview.optionalFiles.single().displayName)
        assertEquals("示例模组简介", preview.optionalFiles.single().summary)
        assertEquals(
            listOf(
                "https://example.invalid/icon.png",
                "https://example.invalid/chinese-icon.png"
            ),
            preview.optionalFiles.single().iconUrls
        )
    }

    @Test
    fun matchesModsBundledInsideOverrides() {
        val archive = archive(
            "modrinth.index.json" to """
                {
                  "formatVersion": 1,
                  "game": "minecraft",
                  "name": "Embedded Pack",
                  "dependencies": {"minecraft": "1.20.1", "forge": "47.1.0"}
                }
            """.trimIndent(),
            "overrides/mods/embedded.jar" to "data"
        )

        val preview = kotlinx.coroutines.runBlocking {
            ModpackArchiveReader(UnifiedModCatalog(CurseCatalog, LocalizedBriefCatalog)).inspect(archive)
        }

        assertEquals(1, preview.embeddedMods.size)
        assertEquals("示例模组", preview.embeddedMods.single().displayName)
        assertEquals("示例模组简介", preview.embeddedMods.single().summary)
        assertEquals(
            listOf(
                "https://example.invalid/icon.png",
                "https://example.invalid/chinese-icon.png"
            ),
            preview.embeddedMods.single().iconUrls
        )
    }

    @Test
    fun requiresManifestAtArchiveRoot() {
        val archive = archive("wrapper/modrinth.index.json" to "{}")

        val error = assertFailsWith<IllegalArgumentException> {
            kotlinx.coroutines.runBlocking { reader.inspect(archive) }
        }

        assertTrue(error.message.orEmpty().contains("根目录缺少"))
    }

    @Test
    fun acceptsPackWithoutOverrides() {
        val archive = archive(
            "modrinth.index.json" to """
                {
                  "formatVersion": 1,
                  "game": "minecraft",
                  "name": "No Overrides",
                  "dependencies": {"minecraft": "1.21.1", "neoforge": "21.1.1"},
                  "files": []
                }
            """.trimIndent()
        )

        val preview = kotlinx.coroutines.runBlocking { reader.inspect(archive) }

        assertTrue(preview.overrides.isEmpty())
        assertTrue(preview.files.isEmpty())
    }

    @Test
    fun rejectsUnapprovedDownloadHost() {
        val archive = archive(
            "modrinth.index.json" to """
                {
                  "formatVersion": 1,
                  "game": "minecraft",
                  "name": "Unsafe",
                  "dependencies": {"minecraft": "1.20.1", "forge": "47.1.0"},
                  "files": [{
                    "path": "mods/unsafe.jar",
                    "hashes": {"sha1": "1111111111111111111111111111111111111111"},
                    "downloads": ["https://example.com/unsafe.jar"],
                    "fileSize": 1
                  }]
                }
            """.trimIndent()
        )

        val error = assertFailsWith<IllegalArgumentException> {
            kotlinx.coroutines.runBlocking { reader.inspect(archive) }
        }

        assertTrue(error.message.orEmpty().contains("不允许的下载地址"))
    }

    @Test
    fun rejectsCaseInsensitiveTargetCollision() {
        val archive = archive(
            "modrinth.index.json" to """
                {
                  "formatVersion": 1,
                  "game": "minecraft",
                  "name": "Collision",
                  "dependencies": {"minecraft": "1.20.1", "forge": "47.1.0"},
                  "files": [
                    {
                      "path": "mods/Same.jar",
                      "hashes": {"sha1": "1111111111111111111111111111111111111111"},
                      "downloads": ["https://cdn.modrinth.com/a"],
                      "fileSize": 1
                    },
                    {
                      "path": "mods/same.jar",
                      "hashes": {"sha1": "2222222222222222222222222222222222222222"},
                      "downloads": ["https://cdn.modrinth.com/b"],
                      "fileSize": 1
                    }
                  ]
                }
            """.trimIndent()
        )

        val error = assertFailsWith<IllegalArgumentException> {
            kotlinx.coroutines.runBlocking { reader.inspect(archive) }
        }

        assertTrue(error.message.orEmpty().contains("重复目标路径"))
    }

    private fun archive(vararg entries: Pair<String, String>): Path {
        val path = Files.createTempFile("modpack-archive", ".mrpack")
        ZipOutputStream(Files.newOutputStream(path)).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return path
    }

    private object UnsupportedCatalog : ModCatalog {
        override suspend fun matchLocalFiles(files: List<Path>): LocalModMatchResult = error("unused")
        override suspend fun getProjects(refs: Set<ModProjectRef>): BatchLookup<ModProjectRef, ModProject> = error("unused")
        override suspend fun getFiles(refs: Set<ModFileRef>): BatchLookup<ModFileRef, ModFile> = error("unused")
        override suspend fun resolveDownload(file: ModFile): ResolvedDownload = error("unused")
        override suspend fun listFiles(project: ModProjectRef, filter: ModFileFilter): List<ModFile> = error("unused")
        override suspend fun searchMods(request: SearchRequest): SearchPage<ModProject> = error("unused")
    }

    private object CurseCatalog : ModCatalog {
        private val projectRef = ModProjectRef(ModPlatform.CURSEFORGE, "10")
        private val fileRef = ModFileRef(ModPlatform.CURSEFORGE, "20")
        private val digest = ExpectedDigest(DigestAlgorithm.SHA1, "1111111111111111111111111111111111111111")
        private val file = ModFile(
            ref = fileRef,
            project = projectRef,
            displayName = "Example File",
            fileName = "example.jar",
            releaseChannel = ReleaseChannel.RELEASE,
            publishedAt = Instant.EPOCH,
            fileSize = 4,
            minecraftVersions = setOf("1.20.1"),
            loaders = emptySet(),
            expectedDigest = digest,
            dependencies = emptyList()
        )

        override suspend fun matchLocalFiles(files: List<Path>) = LocalModMatchResult(
            successfulPlatforms = setOf(ModPlatform.CURSEFORGE),
            platformFailures = emptyMap(),
            matched = files.map { LocalFileMatch(it, listOf(file)) },
            unmatched = emptySet(),
            unreadable = emptyMap()
        )
        override suspend fun getProjects(refs: Set<ModProjectRef>) = BatchLookup(
            found = mapOf(
                projectRef to ModProject(
                    ref = projectRef,
                    slug = "example",
                    name = "Example Mod",
                    summary = "",
                    iconUrl = "https://example.invalid/icon.png",
                    downloadCount = 0,
                    updatedAt = Instant.EPOCH
                )
            ),
            missing = emptySet()
        )
        override suspend fun getFiles(refs: Set<ModFileRef>) = BatchLookup(mapOf(fileRef to file), emptySet())
        override suspend fun resolveDownload(file: ModFile) = ResolvedDownload(
            url = "https://mediafilez.forgecdn.net/files/1/2/example.jar",
            fileName = "example.jar",
            expectedDigest = digest
        )
        override suspend fun listFiles(project: ModProjectRef, filter: ModFileFilter): List<ModFile> = error("unused")
        override suspend fun searchMods(request: SearchRequest): SearchPage<ModProject> = error("unused")
    }

    private object LocalizedBriefCatalog : ModBriefCatalog {
        private val brief = ModBrief(
            mcmodId = 1,
            popularity = 1,
            name = "Example Mod",
            nameCn = "示例模组",
            intro = "示例模组简介",
            logoUrl = "https://example.invalid/chinese-icon.png",
            projects = listOf(ModBriefProject(curseForgeSlug = "example", modrinthSlug = null))
        )

        override suspend fun findByMcmodId(mcmodId: Int): ModBrief? = brief.takeIf { it.mcmodId == mcmodId }

        override suspend fun findByProject(platform: ModPlatform, slug: String): ModBrief? =
            brief.takeIf { platform == ModPlatform.CURSEFORGE && slug == "example" }

        override suspend fun search(query: String, limit: Int): List<ModBrief> = emptyList()

        override suspend fun popular(limit: Int): List<ModBrief> = emptyList()
    }
}
