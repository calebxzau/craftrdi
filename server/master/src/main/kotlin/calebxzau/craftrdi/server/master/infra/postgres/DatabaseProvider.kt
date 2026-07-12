package calebxzau.craftrdi.server.master.infra.postgres

import calebxzau.craftrdi.server.master.config.DatabaseConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction as exposedTransaction
import java.sql.Connection
import java.util.concurrent.Executors

class DatabaseProvider(config: DatabaseConfig) : AutoCloseable {
    private val dataSource = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = config.url
            username = config.user
            password = config.password
            maximumPoolSize = config.maximumPoolSize
            poolName = "craftrdi-postgres"
            transactionIsolation = "TRANSACTION_READ_COMMITTED"
            connectionInitSql = "SET TIME ZONE 'UTC'"
        }
    )
    private val dispatcher = Executors
        .newFixedThreadPool(config.maximumPoolSize)
        .asCoroutineDispatcher()
    private val database: Database

    init {
        try {
            Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate()
            database = Database.connect(dataSource)
        } catch (cause: Throwable) {
            dataSource.close()
            dispatcher.close()
            throw cause
        }
    }

    suspend fun <T> transaction(block: JdbcTransaction.() -> T): T =
        withContext(dispatcher) {
            exposedTransaction(
                db = database,
                transactionIsolation = Connection.TRANSACTION_READ_COMMITTED,
                readOnly = false
            ) {
                maxAttempts = 1
                block()
            }
        }

    override fun close() {
        dataSource.close()
        dispatcher.close()
    }
}
