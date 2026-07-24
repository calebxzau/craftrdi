package calebxzau.craftrdi.client.modpack

import calebxzau.craftrdi.shared.model.ModLoader
import java.nio.file.Files
import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

class ModpackModFileServiceTest {
    @Test
    fun scansDirectEnabledAndDisabledJars() {
        val root = Files.createTempDirectory("mod-files")
        val modpackId = Uuid.generateV7().toJavaUuid()
        val mods = root.resolve("$modpackId/mods")
        Files.createDirectories(mods.resolve("nested"))
        writeModJar(mods.resolve("enabled.jar"), "enabled", "Enabled Mod")
        writeModJar(mods.resolve("disabled.jar.disabled"), "disabled", "Disabled Mod")
        writeModJar(mods.resolve("nested/ignored.jar"), "ignored", "Ignored Mod")

        try {
            val files = ModpackModFileService(root).scan(modpackId).getOrThrow()

            assertEquals(listOf("disabled.jar.disabled", "enabled.jar"), files.map { it.fileName })
            assertEquals(listOf(false, true), files.map { it.enabled })
            assertEquals(listOf("disabled", "enabled"), files.map { it.metadata.mods.single().id })
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun disablesAndEnablesByRenamingTheJar() {
        val root = Files.createTempDirectory("mod-toggle")
        val modpackId = Uuid.generateV7().toJavaUuid()
        val mods = root.resolve("$modpackId/mods")
        Files.createDirectories(mods)
        writeModJar(mods.resolve("example.jar"), "example", "Example")
        val service = ModpackModFileService(root)

        try {
            service.setEnabled(modpackId, "example.jar", false).getOrThrow()
            assertFalse(mods.resolve("example.jar").exists())
            assertTrue(mods.resolve("example.jar.disabled").exists())

            service.setEnabled(modpackId, "example.jar.disabled", true).getOrThrow()
            assertTrue(mods.resolve("example.jar").exists())
            assertFalse(mods.resolve("example.jar.disabled").exists())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun readsLegacyMcmodInfo() {
        val root = Files.createTempDirectory("legacy-mod")
        val jar = root.resolve("legacy.jar")
        ZipOutputStream(Files.newOutputStream(jar)).use { output ->
            output.putNextEntry(ZipEntry("mcmod.info"))
            output.write("""[{"modid":"legacy","name":"Legacy Mod","version":"1.0"}]""".encodeToByteArray())
            output.closeEntry()
        }

        try {
            val metadata = ModpackModFileService(root).readMetadata(jar)

            assertEquals(listOf(DeclaredMod("legacy", "Legacy Mod", "1.0")), metadata.mods)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun readsLoaderAndMinecraftRangeFromToml() {
        val root = Files.createTempDirectory("toml-compatibility")
        val jar = root.resolve("example.jar")
        ZipOutputStream(Files.newOutputStream(jar)).use { output ->
            output.putNextEntry(ZipEntry("META-INF/mods.toml"))
            output.write(
                """
                modLoader="javafml"
                [[mods]]
                modId="example"
                displayName="Example"
                [[dependencies.example]]
                modId="minecraft"
                versionRange="[1.20.1,1.21)"
                """.trimIndent().encodeToByteArray()
            )
            output.closeEntry()
        }

        try {
            val metadata = ModpackModFileService(root).readMetadata(jar)

            assertEquals(setOf(ModLoader.forge), metadata.loaders)
            assertEquals(true, metadata.supportsMinecraft("1.20.1"))
            assertEquals(false, metadata.supportsMinecraft("1.21"))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun resolvesFileJarVersionFromManifest() {
        val root = Files.createTempDirectory("mod-version")
        val jar = root.resolve("example.jar")
        val manifest = Manifest().apply {
            mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
            mainAttributes[Attributes.Name.IMPLEMENTATION_VERSION] = "1.2.3"
        }
        JarOutputStream(Files.newOutputStream(jar), manifest).use { output ->
            output.putNextEntry(ZipEntry("META-INF/mods.toml"))
            output.write(
                """
                modLoader="javafml"
                [[mods]]
                modId="example"
                displayName="Example"
                version="${'$'}{file.jarVersion}"
                """.trimIndent().encodeToByteArray()
            )
            output.closeEntry()
        }

        try {
            val metadata = ModpackModFileService(root).readMetadata(jar)

            assertEquals("1.2.3", metadata.mods.single().version)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun readsIconDeclaredByModsToml() {
        val root = Files.createTempDirectory("mod-icon")
        val jar = root.resolve("example.jar")
        val icon = byteArrayOf(1, 2, 3, 4)
        ZipOutputStream(Files.newOutputStream(jar)).use { output ->
            output.putNextEntry(ZipEntry("META-INF/mods.toml"))
            output.write(
                """
                modLoader="javafml"
                [[mods]]
                modId="example"
                displayName="Example"
                logoFile="assets/example/icon.png"
                """.trimIndent().encodeToByteArray()
            )
            output.closeEntry()
            output.putNextEntry(ZipEntry("assets/example/icon.png"))
            output.write(icon)
            output.closeEntry()
        }

        try {
            val metadata = ModpackModFileService(root).readMetadata(jar)

            assertTrue(metadata.iconBytes?.contentEquals(icon) == true)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun readsManifestOnlyFmlLibraryAsValidFile() {
        val root = Files.createTempDirectory("fml-library")
        val modpackId = Uuid.generateV7().toJavaUuid()
        val mods = root.resolve("$modpackId/mods")
        Files.createDirectories(mods)
        val manifest = Manifest().apply {
            mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
            mainAttributes.putValue("FMLModType", "LIBRARY")
        }
        JarOutputStream(Files.newOutputStream(mods.resolve("library.jar")), manifest).use { }

        try {
            val file = ModpackModFileService(root).scan(modpackId).getOrThrow().single()

            assertEquals("LIBRARY", file.metadata.fmlModType)
            assertTrue(file.metadata.mods.isEmpty())
            assertTrue(file.valid)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun doesNotTrustUnknownFmlModType() {
        val root = Files.createTempDirectory("unknown-fml-type")
        val modpackId = Uuid.generateV7().toJavaUuid()
        val mods = root.resolve("$modpackId/mods")
        Files.createDirectories(mods)
        val manifest = Manifest().apply {
            mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
            mainAttributes.putValue("FMLModType", "UNKNOWN")
        }
        JarOutputStream(Files.newOutputStream(mods.resolve("unknown.jar")), manifest).use { }

        try {
            val file = ModpackModFileService(root).scan(modpackId).getOrThrow().single()

            assertEquals("UNKNOWN", file.metadata.fmlModType)
            assertFalse(file.valid)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun findsEnabledModInsideJarJarAndIgnoresDisabledJar() {
        val root = Files.createTempDirectory("nested-mod-presence")
        val modpackId = Uuid.generateV7().toJavaUuid()
        val mods = root.resolve("$modpackId/mods")
        Files.createDirectories(mods)
        writeModJar(mods.resolve("direct.jar"), "direct_mod", "Direct Mod")
        writeNestedModJar(mods.resolve("kff.jar.disabled"), "kotlinforforge")

        try {
            val service = ModpackModFileService(root)

            assertTrue(service.containsEnabledMod(modpackId, "direct_mod").getOrThrow())
            assertFalse(service.containsEnabledMod(modpackId, "kotlinforforge").getOrThrow())

            writeNestedModJar(mods.resolve("kff.jar"), "kotlinforforge")

            assertTrue(service.containsEnabledMod(modpackId, "kotlinforforge").getOrThrow())
            assertFalse(service.containsEnabledMod(modpackId, "another_mod").getOrThrow())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    private fun writeModJar(path: java.nio.file.Path, modId: String, name: String) {
        Files.createDirectories(path.parent)
        ZipOutputStream(Files.newOutputStream(path)).use { output ->
            output.putNextEntry(ZipEntry("META-INF/mods.toml"))
            output.write(
                """
                modLoader="javafml"
                loaderVersion="[47,)"
                license="MIT"
                [[mods]]
                modId="$modId"
                version="1.0.0"
                displayName="$name"
                """.trimIndent().encodeToByteArray()
            )
            output.closeEntry()
        }
    }

    private fun writeNestedModJar(path: java.nio.file.Path, modId: String) {
        val nested = java.io.ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { output ->
                output.putNextEntry(ZipEntry("META-INF/mods.toml"))
                output.write(
                    """
                    modLoader="kotlinforforge"
                    [[mods]]
                    modId="$modId"
                    version="1.0.0"
                    displayName="Kotlin for Forge"
                    """.trimIndent().encodeToByteArray()
                )
                output.closeEntry()
            }
        }.toByteArray()
        ZipOutputStream(Files.newOutputStream(path)).use { output ->
            output.putNextEntry(ZipEntry("META-INF/jarjar/kffmod.jar"))
            output.write(nested)
            output.closeEntry()
        }
    }
}
