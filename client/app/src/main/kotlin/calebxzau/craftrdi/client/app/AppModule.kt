package calebxzau.craftrdi.client.app

import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.config.AppConfig
import calebxzau.craftrdi.client.screen.home.HomeViewModel
import calebxzau.craftrdi.client.network.createHttpClient
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

fun appModule(config: AppConfig) = module {
    single { config }
    single { AccountSessionStore() }
    single { createHttpClient() }
    viewModelOf(::HomeViewModel)
}
