package calebxzau.craftrdi.server.master.di

import calebxzau.craftrdi.server.master.account.AccountRepository
import calebxzau.craftrdi.server.master.account.AccountService
import calebxzau.craftrdi.server.master.account.AuthLogRepository
import calebxzau.craftrdi.server.master.auth.JwtService
import calebxzau.craftrdi.server.master.config.AppConfig
import calebxzau.craftrdi.server.master.infra.postgres.DatabaseProvider
import org.koin.dsl.module

fun serverModule(
    config: AppConfig,
    databaseProvider: DatabaseProvider,
    accountRepository: AccountRepository,
    authLogRepository: AuthLogRepository,
    jwtService: JwtService,
    accountService: AccountService
) = module {
    single { config }
    single { databaseProvider }
    single { accountRepository }
    single { authLogRepository }
    single { jwtService }
    single { accountService }
}
