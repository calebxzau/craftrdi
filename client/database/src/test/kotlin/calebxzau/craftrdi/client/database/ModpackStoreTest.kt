package calebxzau.craftrdi.client.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import calebxzau.craftrdi.client.game.Modpack
import calebxzau.craftrdi.shared.model.McVersion
import calebxzau.craftrdi.shared.model.ModLoader
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class ModpackStoreTest {
    @Test
    fun migratesTheExistingAccountDatabase() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            driver.execute(
                null,
                """
                    CREATE TABLE saved_account (
                        qq TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        password TEXT NOT NULL,
                        last_success_at INTEGER NOT NULL,
                        is_last_logged INTEGER NOT NULL DEFAULT 0
                    )
                """.trimIndent(),
                0
            ).value
            driver.execute(null, "PRAGMA user_version = 1", 0).value

            initializeDatabaseSchema(driver, newDatabase = false)

            val store = SqlDelightModpackStore(
                database = CraftRdiDatabase(driver),
                dispatcher = UnconfinedTestDispatcher()
            )
            val modpack = modpack()
            store.save(modpack).getOrThrow()
            assertEquals(modpack, store.find(modpack.id).getOrThrow())
        } finally {
            driver.close()
        }
    }

    @Test
    fun savesUpdatesAndDeletesModpacks() = runTest {
        withStore { store ->
            val modpack = modpack()
            val id = modpack.id

            store.save(modpack).getOrThrow()
            assertEquals(modpack, store.find(id).getOrThrow())
            assertEquals(listOf(modpack), store.list().getOrThrow())

            val updated = modpack.copy(comment = null)
            store.save(updated).getOrThrow()
            assertEquals(updated, store.find(id).getOrThrow())
            assertEquals(updated, store.findByName("create together").getOrThrow())

            store.delete(id).getOrThrow()
            assertNull(store.find(id).getOrThrow())
        }
    }

    @Test
    fun rejectsDuplicateNamesIgnoringCase() = runTest {
        withStore { store ->
            store.save(modpack()).getOrThrow()

            val duplicate = modpack().copy(
                id = UUID.fromString("0190f3a0-7b2c-7000-8000-000000000002"),
                name = "create together"
            )

            assertTrue(store.save(duplicate).isFailure)
        }
    }

    private suspend fun withStore(block: suspend (ModpackStore) -> Unit) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            CraftRdiDatabase.Schema.create(driver).value
            block(
                SqlDelightModpackStore(
                    database = CraftRdiDatabase(driver),
                    dispatcher = UnconfinedTestDispatcher()
                )
            )
        } finally {
            driver.close()
        }
    }

    private fun modpack() = Modpack(
        id = UUID.fromString("0190f3a0-7b2c-7000-8000-000000000001"),
        name = "Create Together",
        comment = "Friends server",
        iconUrl = "https://example.com/icon.png",
        downloadUrl = "https://example.com/pack.zip",
        mcVer = McVersion.MC20,
        loader = ModLoader.forge
    )
}
