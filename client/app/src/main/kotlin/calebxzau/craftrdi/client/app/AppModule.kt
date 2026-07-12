package calebxzau.craftrdi.client.app

import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.auth.MicrosoftAuthService
import calebxzau.craftrdi.client.auth.RaphimcMicrosoftAuthService
import calebxzau.craftrdi.client.config.AppConfig
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.database.createSavedAccountStore
import calebxzau.craftrdi.client.filesystem.AppDirectories
import calebxzau.craftrdi.client.network.createHttpClient
import calebxzau.craftrdi.client.platform.ClipboardService
import calebxzau.craftrdi.client.platform.DesktopClipboardService
import calebxzau.craftrdi.client.platform.DesktopExternalBrowser
import calebxzau.craftrdi.client.platform.ExternalBrowser
import calebxzau.craftrdi.client.screen.home.HomeViewModel
import calebxzau.craftrdi.client.screen.login.LoginViewModel
import calebxzau.craftrdi.client.screen.personal.PersonalInfoViewModel
import calebxzau.craftrdi.client.screen.register.RegisterMethod
import calebxzau.craftrdi.client.screen.register.RegisterViewModel
import calebxzau.craftrdi.client.serverapi.AccountApi
import calebxzau.craftrdi.client.serverapi.KtorAccountApi
import calebxzau.craftrdi.client.serverapi.MasterServerUrl
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

fun appModule(config: AppConfig) = module {
    single { config }
    single { AccountSessionStore() }
    single { createHttpClient() }
    single { MasterServerUrl.resolve() }
    single<SavedAccountStore> { createSavedAccountStore(AppDirectories.databaseFile) }
    single<MicrosoftAuthService> { RaphimcMicrosoftAuthService.create() }
    single<ExternalBrowser> { DesktopExternalBrowser() }
    single<ClipboardService> { DesktopClipboardService() }
    single<AccountApi> { KtorAccountApi(get(), get()) }
    viewModel { parameters ->
        RegisterViewModel(
            method = parameters.get<RegisterMethod>(),
            microsoftAuthService = get(),
            accountApi = get(),
            accountSessionStore = get(),
            savedAccountStore = get(),
            externalBrowser = get(),
            clipboardService = get()
        )
    }
    viewModel { parameters ->
        LoginViewModel(
            autoLogin = parameters.get<Boolean>(),
            accountApi = get(),
            accountSessionStore = get(),
            savedAccountStore = get()
        )
    }
    viewModelOf(::HomeViewModel)
    viewModelOf(::PersonalInfoViewModel)
}
