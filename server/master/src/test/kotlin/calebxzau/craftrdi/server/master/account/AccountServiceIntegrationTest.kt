package calebxzau.craftrdi.server.master.account

import calebxzau.craftrdi.server.master.auth.JwtService
import calebxzau.craftrdi.server.master.config.DatabaseConfig
import calebxzau.craftrdi.server.master.config.JwtConfig
import calebxzau.craftrdi.server.master.http.AuthError
import calebxzau.craftrdi.server.master.http.RequestError
import calebxzau.craftrdi.server.master.infra.postgres.DatabaseProvider
import calebxzau.craftrdi.server.master.mojang.MojangProfileClient
import calebxzau.craftrdi.shared.model.account.AccountClothDto
import calebxzau.craftrdi.shared.model.account.AccountDeleteRequest
import calebxzau.craftrdi.shared.model.account.AccountLoginRequest
import calebxzau.craftrdi.shared.model.account.AccountRegisterRequest
import calebxzau.craftrdi.shared.model.system.HwSpec
import kotlinx.coroutines.runBlocking
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.util.UUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@Testcontainers
class AccountServiceIntegrationTest {
    private lateinit var database: DatabaseProvider
    private lateinit var accounts: AccountRepository
    private lateinit var authLogs: AuthLogRepository
    private lateinit var service: AccountService

    @BeforeTest
    fun setUp() {
        database = DatabaseProvider(
            DatabaseConfig(
                url = postgres.jdbcUrl,
                user = postgres.username,
                password = postgres.password,
                maximumPoolSize = 4
            )
        )
        accounts = AccountRepository()
        authLogs = AuthLogRepository()
        service = AccountService(
            database = database,
            accounts = accounts,
            authLogs = authLogs,
            mojangProfiles = MojangProfileClient(),
            jwtService = JwtService(JwtConfig()),
            limiter = PasswordFailureLimiter()
        )
        runBlocking {
            database.transaction {
                exec("TRUNCATE TABLE auth_log, account")
            }
        }
    }

    @AfterTest
    fun tearDown() {
        database.close()
    }

    @Test
    fun registerAndLoginUseUuidV7AndRecordInetAuthLogs() = runBlocking {
        val registered = service.register(
            request = accountRequest(),
            context = requestContext("127.0.0.1")
        )
        service.login(
            request = AccountLoginRequest(
                usr = registered.account.id,
                pwd = "secret",
                hwSpec = hwSpec("Login Model")
            ),
            context = requestContext("2001:db8::1")
        )

        assertEquals(7, UUID.fromString(registered.account.id).version())
        assertEquals(2, tableCount("auth_log"))
        assertEquals(
            setOf("127.0.0.1", "2001:db8::1"),
            database.transaction {
                exec("SELECT host(ip) FROM auth_log ORDER BY id") { result ->
                    buildList {
                        while (result.next()) add(result.getString(1))
                    }.toSet()
                }
            }
        )
        assertEquals(
            setOf("Register Model", "Login Model"),
            database.transaction {
                exec("SELECT hw_spec ->> 'model' FROM auth_log") { result ->
                    buildSet {
                        while (result.next()) add(result.getString(1))
                    }
                }
            }
        )
    }

    @Test
    fun authenticationWithoutHardwareStoresNull() = runBlocking {
        service.register(
            request = accountRequest().copy(hwSpec = null),
            context = requestContext()
        )

        assertEquals(
            1L,
            database.transaction {
                exec("SELECT count(*) FROM auth_log WHERE hw_spec IS NULL") { result ->
                    result.next()
                    result.getLong(1)
                }
            }
        )
    }

    @Test
    fun transactionRollsBackAccountWhenAuthLogInsertFails() = runBlocking {
        assertFailsWith<Exception> {
            database.transaction {
                val account = accounts.insert(
                    NewAccount(
                        name = "player",
                        qq = "123456",
                        pwd = "secret",
                        cloth = AccountClothDto()
                    )
                )
                authLogs.insert(
                    AuthLogRecord(
                        accountId = account.id,
                        ip = "not-an-ip",
                        hwSpec = null
                    )
                )
            }
        }

        assertEquals(0, tableCount("account"))
        assertEquals(0, tableCount("auth_log"))
    }

    @Test
    fun duplicateIdentityReturnsExistingContractMessage() = runBlocking {
        service.register(accountRequest(), requestContext())

        val error = assertFailsWith<RequestError> {
            service.register(
                accountRequest(qq = "654321"),
                requestContext()
            )
        }

        assertEquals("昵称被占用", error.message)
        assertEquals(1, tableCount("account"))
    }

    @Test
    fun wrongPasswordKeepsAccountAndLogs() = runBlocking {
        val registered = service.register(accountRequest(), requestContext())

        val error = assertFailsWith<AuthError> {
            service.deleteAccount(
                accountId = UUID.fromString(registered.account.id),
                request = AccountDeleteRequest("wrong")
            )
        }

        assertEquals("密码错误", error.message)
        assertEquals(1, tableCount("account"))
        assertEquals(1, tableCount("auth_log"))
    }

    @Test
    fun loginAndDeletionSharePasswordFailureLimit() = runBlocking {
        val registered = service.register(accountRequest(), requestContext())
        val accountId = UUID.fromString(registered.account.id)

        repeat(4) {
            assertFailsWith<AuthError> {
                service.login(
                    AccountLoginRequest(registered.account.id, "wrong"),
                    requestContext()
                )
            }
        }
        assertFailsWith<AuthError> {
            service.deleteAccount(accountId, AccountDeleteRequest("wrong"))
        }

        val blocked = assertFailsWith<RequestError> {
            service.deleteAccount(accountId, AccountDeleteRequest("secret"))
        }
        assertEquals("密码验证尝试过于频繁，请稍后再试", blocked.message)
        assertEquals(1, tableCount("account"))
    }

    @Test
    fun correctPasswordDeletesAccountLogsAndReleasesIdentity() = runBlocking {
        val registered = service.register(accountRequest(), requestContext())

        service.deleteAccount(
            accountId = UUID.fromString(registered.account.id),
            request = AccountDeleteRequest("secret")
        )

        assertEquals(0, tableCount("account"))
        assertEquals(0, tableCount("auth_log"))

        val replacement = service.register(accountRequest(), requestContext())
        assertEquals("player", replacement.account.name)
        assertEquals("123456", replacement.account.qq)
    }

    private suspend fun tableCount(table: String): Long =
        database.transaction {
            exec("SELECT count(*) FROM $table") { result ->
                result.next()
                result.getLong(1)
            }
        } ?: error("count query returned no result")

    private fun accountRequest(
        name: String = "player",
        qq: String = "123456"
    ) = AccountRegisterRequest(
        name = name,
        qq = qq,
        pwd = "secret",
        hwSpec = hwSpec("Register Model")
    )

    private fun hwSpec(model: String) = HwSpec(
        model = model,
        os = "Windows 11",
        cpu = HwSpec.Cpu("CPU", 8, 16, 4_000_000_000),
        gpus = emptyList(),
        mems = emptyList(),
        disk = emptyList(),
        display = emptyList(),
        videoMode = listOf("1920x1080@60")
    )

    private fun requestContext(ip: String = "127.0.0.1") =
        LoginRequestContext(
            ip = ip
        )

    companion object {
        @Container
        @JvmStatic
        val postgres = PostgreSQLContainer("postgres:18")
            .withDatabaseName("craftrdi")
            .withUsername("craftrdi")
            .withPassword("craftrdi")
    }
}
