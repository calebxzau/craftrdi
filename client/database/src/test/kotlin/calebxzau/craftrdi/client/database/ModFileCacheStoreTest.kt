package calebxzau.craftrdi.client.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class ModFileCacheStoreTest {
    @Test
    fun migratesExistingModCacheWithoutAlternatePlatformFields() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            driver.execute(
                null,
                """
                    CREATE TABLE modpack (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL COLLATE NOCASE UNIQUE,
                        comment TEXT,
                        icon_url TEXT,
                        download_url TEXT,
                        mc_ver TEXT NOT NULL,
                        loader TEXT NOT NULL
                    )
                """.trimIndent(),
                0
            ).value
            driver.execute(
                null,
                """
                    CREATE TABLE mod_file_cache (
                        modpack_id TEXT NOT NULL,
                        file_name TEXT NOT NULL,
                        file_size INTEGER NOT NULL,
                        modified_at INTEGER NOT NULL,
                        sha1 TEXT NOT NULL,
                        murmur2 INTEGER NOT NULL,
                        display_name TEXT NOT NULL,
                        version TEXT,
                        summary TEXT,
                        icon_url TEXT,
                        platform TEXT,
                        project_id TEXT,
                        project_slug TEXT,
                        file_id TEXT,
                        checked_at INTEGER NOT NULL,
                        PRIMARY KEY (modpack_id, file_name)
                    )
                """.trimIndent(),
                0
            ).value
            val modpackId = "0190f3a0-7b2c-7000-8000-000000000010"
            driver.execute(
                null,
                """
                    INSERT INTO modpack(id, name, mc_ver, loader)
                    VALUES ('$modpackId', 'Test', 'MC20', 'forge')
                """.trimIndent(),
                0
            ).value
            driver.execute(
                null,
                """
                    INSERT INTO mod_file_cache(
                        modpack_id, file_name, file_size, modified_at, sha1, murmur2,
                        display_name, platform, project_id, project_slug, file_id, checked_at
                    ) VALUES (
                        '$modpackId', 'example.jar', 12, 34, 'abc', 56,
                        'Example', 'MODRINTH', 'project', 'example', 'file', 78
                    )
                """.trimIndent(),
                0
            ).value
            driver.execute(null, "PRAGMA user_version = 6", 0).value

            initializeDatabaseSchema(driver, newDatabase = false)

            val store = SqlDelightModFileCacheStore(
                database = CraftRdiDatabase(driver),
                dispatcher = UnconfinedTestDispatcher()
            )
            val entry = store.list(UUID.fromString(modpackId)).getOrThrow().single()
            assertEquals("MODRINTH", entry.platform)
            assertEquals("file", entry.fileId)
            assertNull(entry.alternatePlatform)
            assertNull(entry.alternateProjectId)
            assertNull(entry.alternateFileId)
            assertNull(entry.projectName)
            val updateStore = SqlDelightModUpdateCacheStore(
                database = CraftRdiDatabase(driver),
                dispatcher = UnconfinedTestDispatcher()
            )
            assertEquals(
                emptyList(),
                updateStore.list(ModUpdateCacheFilter("1.20.1", "forge", "RELEASE")).getOrThrow()
            )
        } finally {
            driver.close()
        }
    }

    @Test
    fun replacesModpackCacheAndStoresLayoutPreference() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            CraftRdiDatabase.Schema.create(driver).value
            val store = SqlDelightModFileCacheStore(
                database = CraftRdiDatabase(driver),
                dispatcher = UnconfinedTestDispatcher()
            )
            val modpackId = UUID.fromString("0190f3a0-7b2c-7000-8000-000000000010")
            val first = cache(modpackId, "first.jar")

            store.replace(modpackId, listOf(first)).getOrThrow()
            assertEquals(listOf(first), store.list(modpackId).getOrThrow())

            val second = cache(modpackId, "second.jar")
            store.replace(modpackId, listOf(second)).getOrThrow()
            assertEquals(listOf(second), store.list(modpackId).getOrThrow())

            assertNull(store.layout(modpackId).getOrThrow())
            store.saveLayout(modpackId, "LIST").getOrThrow()
            assertEquals("LIST", store.layout(modpackId).getOrThrow())
        } finally {
            driver.close()
        }
    }

    private fun cache(modpackId: UUID, fileName: String) = ModFileCacheEntry(
        modpackId = modpackId,
        fileName = fileName,
        fileSize = 12,
        modifiedAt = 34,
        sha1 = "abc",
        murmur2 = 56,
        displayName = "Example",
        version = "1.0",
        summary = "Summary",
        iconUrl = null,
        platform = "MODRINTH",
        projectId = "project",
        projectSlug = "example",
        projectName = "Example Project",
        fileId = "file",
        checkedAt = 78,
        alternatePlatform = "CURSEFORGE",
        alternateProjectId = "123",
        alternateFileId = "456"
    )
}
