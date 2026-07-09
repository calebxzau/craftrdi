package calebxzau.craftrdi.server.master

import calebxzau.craftrdi.server.master.account.AccountRepository
import calebxzau.craftrdi.server.master.account.AccountService
import calebxzau.craftrdi.server.master.account.AuthLogRepository
import calebxzau.craftrdi.server.master.account.LoginFailureLimiter
import calebxzau.craftrdi.server.master.auth.JwtService
import calebxzau.craftrdi.server.master.auth.configureAuthentication
import calebxzau.craftrdi.server.master.config.AppConfigStore
import calebxzau.craftrdi.server.master.di.serverModule
import calebxzau.craftrdi.server.master.infra.mongo.MongoProvider
import calebxzau.craftrdi.server.master.mojang.MojangProfileClient
import calebxzau.craftrdi.server.master.plugins.configureCompression
import calebxzau.craftrdi.server.master.plugins.configureLogging
import calebxzau.craftrdi.server.master.plugins.configureRouting
import calebxzau.craftrdi.server.master.plugins.configureSerialization
import calebxzau.craftrdi.server.master.plugins.configureStatusPages
import calebxzau.craftrdi.server.master.plugins.configureTransport
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.install
import io.ktor.server.netty.EngineMain
import kotlinx.coroutines.runBlocking
import org.koin.ktor.plugin.Koin
import org.koin.logger.slf4jLogger
import java.nio.file.Files
import java.nio.file.Path

fun main(args: Array<String>) {
    EngineMain.main(args)
}

fun Application.module() {
    val config = AppConfigStore.loadOrCreate()
    Files.createDirectories(Path.of(config.storage.dataDir))

    val mongoProvider = MongoProvider(config.database)
    val accountRepository = AccountRepository(mongoProvider.database)
    val authLogRepository = AuthLogRepository(mongoProvider.database)
    val jwtService = JwtService(config.jwt)
    val accountService = AccountService(
        accounts = accountRepository,
        authLogs = authLogRepository,
        mojangProfiles = MojangProfileClient(),
        jwtService = jwtService,
        limiter = LoginFailureLimiter()
    )
    try {
        runBlocking {
            mongoProvider.ping()
            accountRepository.ensureIndexes()
        }
    } catch (cause: Throwable) {
        mongoProvider.close()
        throw cause
    }

    monitor.subscribe(ApplicationStopping) {
        mongoProvider.close()
    }

    install(Koin) {
        slf4jLogger()
        modules(
            serverModule(
                config = config,
                mongoProvider = mongoProvider,
                accountRepository = accountRepository,
                authLogRepository = authLogRepository,
                jwtService = jwtService,
                accountService = accountService
            )
        )
    }

    configureLogging()
    configureSerialization()
    configureStatusPages()
    configureAuthentication(config.jwt, jwtService)
    configureCompression()
    configureTransport()
    configureRouting(accountService)
}
