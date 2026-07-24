package calebxzau.craftrdi.client.app

import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.account.AccountAuthCoordinator
import calebxzau.craftrdi.client.auth.MicrosoftAuthService
import calebxzau.craftrdi.client.auth.RaphimcMicrosoftAuthService
import calebxzau.craftrdi.client.config.AppConfig
import calebxzau.craftrdi.client.config.AppConfigRepository
import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.database.ModFileCacheStore
import calebxzau.craftrdi.client.database.ModUpdateCacheStore
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.database.PlayRecordStore
import calebxzau.craftrdi.client.database.createPlayRecordStore
import calebxzau.craftrdi.client.database.createMcInstallationStore
import calebxzau.craftrdi.client.database.createModpackStore
import calebxzau.craftrdi.client.database.createModFileCacheStore
import calebxzau.craftrdi.client.database.createModUpdateCacheStore
import calebxzau.craftrdi.client.database.createSavedAccountStore
import calebxzau.craftrdi.client.filesystem.AppDirectories
import calebxzau.craftrdi.client.hwspec.HwSpecProvider
import calebxzau.craftrdi.client.hwspec.HwSpecSource
import calebxzau.craftrdi.client.game.FileSystemMcInstallationValidator
import calebxzau.craftrdi.client.game.GameLauncher
import calebxzau.craftrdi.client.game.GameMetadataRepository
import calebxzau.craftrdi.client.game.GameWindowSize
import calebxzau.craftrdi.client.game.McDirectorySource
import calebxzau.craftrdi.client.game.McDriveProvider
import calebxzau.craftrdi.client.game.McInstallationScanner
import calebxzau.craftrdi.client.game.McInstallationStore
import calebxzau.craftrdi.client.game.McInstallationValidator
import calebxzau.craftrdi.client.game.ParallelMcDirectorySource
import calebxzau.craftrdi.client.game.WindowsMcDriveProvider
import calebxzau.craftrdi.client.gamebridge.DefaultGameBridgeHost
import calebxzau.craftrdi.client.gamebridge.DesktopWindowController
import calebxzau.craftrdi.client.gamebridge.GameBridgeHost
import calebxzau.craftrdi.client.gamebridge.WindowController
import calebxzau.craftrdi.client.modpack.LocalModpackScanner
import calebxzau.craftrdi.client.modpack.LocalModpackArtifactLocator
import calebxzau.craftrdi.client.modpack.ModpackArchiveReader
import calebxzau.craftrdi.client.modpack.ModpackDeleter
import calebxzau.craftrdi.client.modpack.ModpackInstaller
import calebxzau.craftrdi.client.modpack.validateModpackIconUrl
import calebxzau.craftrdi.client.modpack.ModpackContentManager
import calebxzau.craftrdi.client.modpack.ModpackModFileService
import calebxzau.craftrdi.client.modpack.ModpackModManager
import calebxzau.craftrdi.client.modcatalog.ModCatalog
import calebxzau.craftrdi.client.modcatalog.ModrinthContentCatalog
import calebxzau.craftrdi.client.modcatalog.createModCatalog
import calebxzau.craftrdi.client.modcatalog.createModrinthContentCatalog
import calebxzau.craftrdi.client.modcatalog.UnifiedModCatalog
import calebxzau.craftrdi.client.modcatalog.brief.openBundledModBriefCatalog
import calebxzau.craftrdi.client.network.createHttpClient
import calebxzau.craftrdi.client.network.ProxyRuntime
import calebxzau.craftrdi.client.network.ProxySettingsRuntime
import calebxzau.craftrdi.client.download.VerifiedFileTransfer
import calebxzau.craftrdi.client.platform.ClipboardService
import calebxzau.craftrdi.client.platform.ConsoleLogExporter
import calebxzau.craftrdi.client.platform.DesktopClipboardService
import calebxzau.craftrdi.client.platform.DesktopConsoleLogExporter
import calebxzau.craftrdi.client.platform.DesktopDirectoryOpener
import calebxzau.craftrdi.client.platform.DesktopExternalBrowser
import calebxzau.craftrdi.client.platform.DirectoryOpener
import calebxzau.craftrdi.client.platform.ExternalBrowser
import calebxzau.craftrdi.client.screen.home.HomeViewModel
import calebxzau.craftrdi.client.screen.content.ModpackContentViewModel
import calebxzau.craftrdi.client.screen.login.LoginViewModel
import calebxzau.craftrdi.client.screen.modpackinfo.ModpackInfoViewModel
import calebxzau.craftrdi.client.screen.modpackinstall.ModpackInstallViewModel
import calebxzau.craftrdi.client.screen.mods.ModpackModViewModel
import calebxzau.craftrdi.client.screen.personal.PersonalInfoViewModel
import calebxzau.craftrdi.client.screen.register.RegisterMethod
import calebxzau.craftrdi.client.screen.register.RegisterViewModel
import calebxzau.craftrdi.client.screen.settings.SettingsViewModel
import calebxzau.craftrdi.client.serverapi.AccountApi
import calebxzau.craftrdi.client.serverapi.KtorAccountApi
import calebxzau.craftrdi.client.serverapi.MasterServerUrl
import calebxzau.craftrdi.client.play.GameRuntimeRepairer
import calebxzau.craftrdi.client.play.PlayCoordinator
import calebxzau.craftrdi.client.play.PlayIdentity
import calebxzau.craftrdi.client.play.PlayIdentityProvider
import calebxzau.craftrdi.client.play.PhysicalMemoryProvider
import calebxzau.craftrdi.client.play.SystemPhysicalMemoryProvider
import calebxzau.craftrdi.client.play.RuntimePreparer
import calebxzau.craftrdi.client.play.currentJavaExecutable
import calebxzau.craftrdi.client.task.ClientTaskManager
import io.ktor.client.HttpClient
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import io.github.oshai.kotlinlogging.KotlinLogging

private val appModuleLogger = KotlinLogging.logger {}

fun appModule(
    config: AppConfig,
    gameWindowSizeProvider: () -> GameWindowSize? = { null }
) = module {
    single { AppConfigRepository(config) }
    single { ProxyRuntime(config.network.proxy) }
    single<ProxySettingsRuntime> { get<ProxyRuntime>() }
    single { AccountSessionStore() }
    single { createHttpClient(get()) }
    single<ModCatalog> { createModCatalog(get()) }
    single<ModrinthContentCatalog> { createModrinthContentCatalog(get()) }
    single { MasterServerUrl.resolve() }
    single<HwSpecSource> { HwSpecProvider() }
    single<SavedAccountStore> { createSavedAccountStore(AppDirectories.databaseFile) }
    single<ModpackStore>(createdAtStart = true) { createModpackStore(AppDirectories.databaseFile) }
    single<ModFileCacheStore>(createdAtStart = true) { createModFileCacheStore(AppDirectories.databaseFile) }
    single<ModUpdateCacheStore>(createdAtStart = true) { createModUpdateCacheStore(AppDirectories.databaseFile) }
    single<PlayRecordStore>(createdAtStart = true) { createPlayRecordStore(AppDirectories.databaseFile) }
    single<McInstallationStore>(createdAtStart = true) {
        createMcInstallationStore(AppDirectories.databaseFile)
    }
    single<McDriveProvider> { WindowsMcDriveProvider() }
    single<McDirectorySource> { ParallelMcDirectorySource() }
    single<McInstallationValidator> { FileSystemMcInstallationValidator() }
    single { McInstallationScanner(get(), get(), get(), get()) }
    single { LocalModpackScanner(get()) }
    single { VerifiedFileTransfer(get()) }
    single { ModpackArchiveReader(get<UnifiedModCatalog>()) }
    single {
        LocalModpackArtifactLocator(
            versionsDirectory = AppDirectories.versionsDir,
            installationStore = get(),
            downloadsDirectory = AppDirectories.downloadsDir,
            transfer = get()
        )
    }
    single {
        ModpackInstaller(
            store = get(),
            httpClient = get(),
            versionsDirectory = AppDirectories.versionsDir,
            artifactLocator = get(),
            transfer = get()
        )
    }
    single {
        ModpackDeleter(
            store = get(),
            versionsDirectory = AppDirectories.versionsDir,
            taskQueue = ClientTaskManager,
            isActive = { id -> get<PlayCoordinator>().activeSession(id) != null }
        )
    }
    single { ModpackContentManager(AppDirectories.versionsDir, get()) }
    single { ModpackModFileService(AppDirectories.versionsDir) }
    single(createdAtStart = true) {
        UnifiedModCatalog(
            catalog = get(),
            briefCatalog = runCatching { openBundledModBriefCatalog() }
                .onFailure { error -> appModuleLogger.error(error) { "加载内置MC百科Mod目录失败" } }
                .getOrNull()
        )
    }
    single {
        ModpackModManager(
            fileService = get(),
            cacheStore = get(),
            updateCacheStore = get(),
            catalog = get(),
            transfer = get(),
            taskQueue = ClientTaskManager,
            isActive = { id -> get<PlayCoordinator>().activeSession(id) != null }
        )
    }
    single { GameMetadataRepository() }
    single { GameLauncher() }
    single { DesktopWindowController() }
    single<WindowController> { get<DesktopWindowController>() }
    single<GameBridgeHost> { DefaultGameBridgeHost(get()) }
    single<PhysicalMemoryProvider> { SystemPhysicalMemoryProvider() }
    single<PlayIdentityProvider> {
        val accountSessionStore = get<AccountSessionStore>()
        PlayIdentityProvider {
            accountSessionStore.session.value?.let { session ->
                PlayIdentity(
                    username = session.account.name,
                    uuid = session.account.id,
                    accessToken = session.token,
                    userType = "msa"
                )
            } ?: PlayIdentity(
                username = "craftrdi_player",
                uuid = "00000000-0000-0000-0000-000000000001",
                accessToken = null,
                userType = "legacy"
            )
        }
    }
    single<RuntimePreparer> {
        GameRuntimeRepairer(
            minecraftDir = AppDirectories.minecraftDir,
            javaExecutable = currentJavaExecutable(),
            installationStore = get(),
            metadataRepository = get(),
            transfer = get(),
            preferMirror = { get<AppConfigRepository>().current().network.preferMcMirror }
        )
    }
    single {
        PlayCoordinator(
            minecraftDir = AppDirectories.minecraftDir,
            identityProvider = get(),
            repairer = get(),
            launcher = get(),
            playRecordStore = get(),
            physicalMemoryProvider = get(),
            configuredMemoryMbProvider = { get<AppConfigRepository>().current().game.maxMemoryMb },
            modFileService = get(),
            windowSizeProvider = gameWindowSizeProvider,
            taskQueue = ClientTaskManager,
            gameBridgeHost = get(),
        )
    }
    single<MicrosoftAuthService> { RaphimcMicrosoftAuthService.create() }
    single<ExternalBrowser> { DesktopExternalBrowser() }
    single<DirectoryOpener> { DesktopDirectoryOpener() }
    single<ClipboardService> { DesktopClipboardService() }
    single<ConsoleLogExporter> { DesktopConsoleLogExporter() }
    single<AccountApi> { KtorAccountApi(get(), get()) }
    single { AccountAuthCoordinator(get(), get(), get(), get()) }
    viewModel { parameters ->
        RegisterViewModel(
            method = parameters.get<RegisterMethod>(),
            microsoftAuthService = get(),
            accountApi = get(),
            accountSessionStore = get(),
            savedAccountStore = get(),
            hwSpecSource = get(),
            externalBrowser = get(),
            clipboardService = get()
        )
    }
    viewModel { LoginViewModel(get(), get()) }
    viewModelOf(::HomeViewModel)
    viewModel { parameters ->
        val httpClient = get<HttpClient>()
        ModpackInfoViewModel(
            modpackId = parameters.get(),
            modpackStore = get(),
            playRecordStore = get(),
            updatePlaySessionMetadata = get<PlayCoordinator>()::updateModpackMetadata,
            validateIconUrl = { url -> validateModpackIconUrl(httpClient, url) },
        )
    }
    viewModel { parameters ->
        ModpackContentViewModel(
            modpackId = parameters.get(),
            contentType = parameters.get(),
            modpackStore = get(),
            catalog = get(),
            contentManager = get()
        )
    }
    viewModel { parameters ->
        ModpackModViewModel(
            modpackId = parameters.get(),
            modpackStore = get(),
            cacheStore = get(),
            manager = get(),
            catalog = get(),
            playCoordinator = get()
        )
    }
    viewModelOf(::ModpackInstallViewModel)
    viewModelOf(::PersonalInfoViewModel)
    viewModel { SettingsViewModel(get(), get(), get()) }
}
