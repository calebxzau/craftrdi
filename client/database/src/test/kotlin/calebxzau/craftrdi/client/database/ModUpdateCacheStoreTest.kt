package calebxzau.craftrdi.client.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ModUpdateCacheStoreTest {
    @Test
    fun storesPositiveAndNegativeUpdateResultsByFilter() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            CraftRdiDatabase.Schema.create(driver).value
            val store = SqlDelightModUpdateCacheStore(
                database = CraftRdiDatabase(driver),
                dispatcher = UnconfinedTestDispatcher()
            )
            val filter = ModUpdateCacheFilter("1.20.1", "forge", "RELEASE")
            val positive = ModUpdateCacheEntry(
                platform = "CURSEFORGE",
                installedFileId = "100",
                filter = filter,
                latestFileJson = "{\"fileId\":\"101\"}",
                checkedAt = 1
            )
            val negative = ModUpdateCacheEntry(
                platform = "MODRINTH",
                installedFileId = "old-version",
                filter = filter,
                latestFileJson = null,
                checkedAt = 2
            )

            store.upsert(listOf(positive, negative)).getOrThrow()

            assertEquals(setOf(positive, negative), store.list(filter).getOrThrow().toSet())
            assertEquals(
                emptyList(),
                store.list(filter.copy(minecraftVersion = "1.21.1")).getOrThrow()
            )
        } finally {
            driver.close()
        }
    }
}
