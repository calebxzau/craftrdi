package calebxzau.craftrdi.client.database

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class SavedAccountStoreTest {
    @Test
    fun recordsAccountsInRecentOrderAndUpsertsSuccessfulCredentials() = runTest {
        withStore { store ->
            store.recordSuccessfulLogin(account("10001", "First", "old", 100)).getOrThrow()
            store.recordSuccessfulLogin(account("10002", "Second", "second", 200)).getOrThrow()
            store.recordSuccessfulLogin(account("10001", "Renamed", "new", 300)).getOrThrow()

            assertEquals(
                listOf(
                    account("10001", "Renamed", "new", 300, isLastLogged = true),
                    account("10002", "Second", "second", 200)
                ),
                store.list().getOrThrow()
            )
            assertEquals("10001", store.list().getOrThrow().firstOrNull { it.isLastLogged }?.qq)
        }
    }

    @Test
    fun deletingLastLoggedAccountDoesNotPromoteAnotherAccount() = runTest {
        withStore { store ->
            store.recordSuccessfulLogin(account("10001", "First", "first", 100)).getOrThrow()
            store.recordSuccessfulLogin(account("10002", "Second", "second", 200)).getOrThrow()

            store.delete("10002").getOrThrow()

            assertNull(store.list().getOrThrow().firstOrNull { it.isLastLogged })
            assertEquals(listOf("10001"), store.list().getOrThrow().map(SavedAccount::qq))
        }
    }

    @Test
    fun clearingLastLoggedKeepsSavedAccounts() = runTest {
        withStore { store ->
            store.recordSuccessfulLogin(account("10001", "First", "first", 100)).getOrThrow()
            store.recordSuccessfulLogin(account("10002", "Second", "second", 200)).getOrThrow()

            store.clearLastLogged().getOrThrow()

            assertNull(store.list().getOrThrow().firstOrNull { it.isLastLogged })
            assertEquals(listOf("10002", "10001"), store.list().getOrThrow().map(SavedAccount::qq))
        }
    }

    private suspend fun withStore(block: suspend (SavedAccountStore) -> Unit) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            CraftRdiDatabase.Schema.create(driver).value
            block(
                SqlDelightSavedAccountStore(
                    database = CraftRdiDatabase(driver),
                    dispatcher = UnconfinedTestDispatcher()
                )
            )
        } finally {
            driver.close()
        }
    }

    private fun account(
        qq: String,
        name: String,
        password: String,
        lastSuccessAt: Long,
        isLastLogged: Boolean = false
    ) = SavedAccount(
        qq = qq,
        name = name,
        password = password,
        lastSuccessAt = lastSuccessAt,
        isLastLogged = isLastLogged
    )
}
