package calebxzau.craftrdi.client.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class McInstallationStoreTest {
    @Test
    fun migratesTheVersionTwoDatabase() = runTest {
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
            driver.execute(
                null,
                """
                    CREATE TABLE modpack (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        version TEXT NOT NULL,
                        comment TEXT,
                        icon_url TEXT,
                        download_url TEXT,
                        mc_ver TEXT NOT NULL,
                        loader TEXT NOT NULL
                    )
                """.trimIndent(),
                0
            ).value
            driver.execute(null, "PRAGMA user_version = 2", 0).value

            initializeDatabaseSchema(driver, newDatabase = false)

            val store = SqlDelightMcInstallationStore(
                database = CraftRdiDatabase(driver),
                dispatcher = UnconfinedTestDispatcher()
            )
            store.save(installation(Path.of("C:/Games/.minecraft"), 100L)).getOrThrow()
            assertEquals(1, store.list().getOrThrow().size)
        } finally {
            driver.close()
        }
    }

    @Test
    fun savesInstallationsWithoutReplacingTheirFirstDiscoveryTime() = runTest {
        withStore { store ->
            val path = Path.of("C:/Users/Player/AppData/Roaming/.minecraft")

            store.save(installation(path, 100L)).getOrThrow()
            assertEquals(listOf(path), store.observeAll().first().map { it.path })
            store.save(installation(path, firstDiscoveredAt = 100L, lastSeenAt = 200L)).getOrThrow()

            val installation = store.list().getOrThrow().single()
            assertEquals(path, installation.path)
            assertEquals(100L, installation.firstDiscoveredAt)
            assertEquals(200L, installation.lastSeenAt)

            store.delete(path).getOrThrow()
            assertEquals(emptyList(), store.list().getOrThrow())
        }
    }

    @Test
    fun storesTheLastCompletedFullScanTime() = runTest {
        withStore { store ->
            assertNull(store.lastFullScanAt().getOrThrow())

            store.setLastFullScanAt(300L).getOrThrow()

            assertEquals(300L, store.lastFullScanAt().getOrThrow())
        }
    }

    private suspend fun withStore(block: suspend (SqlDelightMcInstallationStore) -> Unit) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            CraftRdiDatabase.Schema.create(driver).value
            block(
                SqlDelightMcInstallationStore(
                    database = CraftRdiDatabase(driver),
                    dispatcher = UnconfinedTestDispatcher()
                )
            )
        } finally {
            driver.close()
        }
    }

    private fun installation(
        path: Path,
        firstDiscoveredAt: Long,
        lastSeenAt: Long = firstDiscoveredAt
    ) = calebxzau.craftrdi.client.game.McInstallation(
        path = path,
        firstDiscoveredAt = firstDiscoveredAt,
        lastSeenAt = lastSeenAt
    )
}
