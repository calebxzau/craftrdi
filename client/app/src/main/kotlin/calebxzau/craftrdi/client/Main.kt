package calebxzau.craftrdi.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowDecoration
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.toRoute
import calebxzau.craftrdi.client.app.App
import calebxzau.craftrdi.client.app.AppBackgroundProvider
import calebxzau.craftrdi.client.app.AppTheme
import calebxzau.craftrdi.client.app.appModule
import calebxzau.craftrdi.client.account.AccountAuthCoordinator
import calebxzau.craftrdi.client.account.AccountSessionStore
import calebxzau.craftrdi.client.config.AppConfigStore
import calebxzau.craftrdi.client.database.ModpackStore
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.database.PlayRecordStore
import calebxzau.craftrdi.client.filesystem.AppDirectories
import calebxzau.craftrdi.client.game.McInstallationScanner
import calebxzau.craftrdi.client.game.McInstallationStore
import calebxzau.craftrdi.client.game.GameWindowSize
import calebxzau.craftrdi.client.gamebridge.DesktopWindowController
import calebxzau.craftrdi.client.gamebridge.GameBridgeHost
import calebxzau.craftrdi.client.gamebridge.SingleInstanceManager
import calebxzau.craftrdi.client.gamebridge.SingleInstanceStartup
import calebxzau.craftrdi.client.modpack.ModpackDeleter
import calebxzau.craftrdi.client.modpack.ModpackInstaller
import calebxzau.craftrdi.client.modcatalog.UnifiedModCatalog
import calebxzau.craftrdi.client.screen.home.HomeRoute
import calebxzau.craftrdi.client.screen.login.LoginRoute
import calebxzau.craftrdi.client.screen.personal.PersonalInfoRoute
import calebxzau.craftrdi.client.screen.play.PlayRoute
import calebxzau.craftrdi.client.screen.settings.SettingsRoute
import calebxzau.craftrdi.client.util.loadImageBitmap
import calebxzau.craftrdi.client.window.WindowChrome
import calebxzau.craftrdi.client.task.ClientTaskManager
import calebxzau.craftrdi.client.task.TaskEntry
import calebxzau.craftrdi.client.play.PlayCoordinator
import calebxzau.craftrdi.client.play.PlaySession
import io.ktor.client.HttpClient
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.koin.core.context.startKoin
import calebxzau.craftrdi.shared.gamebridge.WindowShow
import calebxzau.craftrdi.shared.gamebridge.GameBridgeCommandFailure
import java.awt.Dimension
import javax.swing.JOptionPane
import java.awt.Toolkit
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val singleInstanceManager = SingleInstanceManager(AppDirectories.userDataDir)
    when (val startup = singleInstanceManager.acquireOrActivate()) {
        SingleInstanceStartup.Acquired -> Unit
        SingleInstanceStartup.ActivatedExisting -> {
            singleInstanceManager.close()
            return
        }

        is SingleInstanceStartup.ActivationFailed -> {
            JOptionPane.showMessageDialog(
                null,
                startup.reason,
                "CraftRDI已在运行",
                JOptionPane.ERROR_MESSAGE,
            )
            singleInstanceManager.close()
            return
        }
    }
    AppDirectories.createRequiredDirectories()
    ModpackInstaller.deleteStaleInstallDirectories(AppDirectories.versionsDir)
    System.setProperty("craftrdi.logDir", AppDirectories.logDir.toString())

    val logger = KotlinLogging.logger {}
    val config = AppConfigStore.loadOrCreate()
    val gameWindowSize = AtomicReference<GameWindowSize?>(null)
    val koinApplication = startKoin {
        modules(appModule(config, gameWindowSize::get))
    }
    val gameBridgeHost = koinApplication.koin.get<GameBridgeHost>()
    val windowController = koinApplication.koin.get<DesktopWindowController>()
    gameBridgeHost.register(WindowShow) {
        try {
            if (!windowController.show()) {
                throw GameBridgeCommandFailure("Unable to show the CraftRDI window")
            }
        } catch (error: GameBridgeCommandFailure) {
            throw error
        } catch (error: Exception) {
            throw GameBridgeCommandFailure("Unable to show the CraftRDI window", error)
        }
    }
    try {
        gameBridgeHost.start()
    } catch (error: Exception) {
        JOptionPane.showMessageDialog(
            null,
            "Game Bridge启动失败：${error.message ?: "未知错误"}",
            "CraftRDI启动失败",
            JOptionPane.ERROR_MESSAGE,
        )
        gameBridgeHost.close()
        koinApplication.close()
        singleInstanceManager.close()
        return
    }
    runBlocking {
        koinApplication.koin.get<ModpackDeleter>().recoverStaleDeletingDirectories()
    }
    val httpClient = koinApplication.koin.get<HttpClient>()
    val authCoordinator = koinApplication.koin.get<AccountAuthCoordinator>()
    val accountSessionStore = koinApplication.koin.get<AccountSessionStore>()
    val playCoordinator = koinApplication.koin.get<PlayCoordinator>()
    runBlocking {
        playCoordinator.recoverInterruptedPlayRecords()
    }
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val mcInstallationScanner = koinApplication.koin.get<McInstallationScanner>()
    applicationScope.launch {
        mcInstallationScanner.scanOnStartup()
    }

    logger.info { "Starting craftrdi" }

    application {
        val windowIcon = remember {
            BitmapPainter(loadImageBitmap("assets/images/icon.png"))
        }
        val screen = Toolkit.getDefaultToolkit().screenSize
        val windowState = rememberWindowState(
            width = (screen.width * 2 / 3).dp,
            height = (screen.height * 2 / 3).dp,
            position = WindowPosition(Alignment.Center)
        )
        val minimumSize = remember(screen) {
            Dimension(screen.width / 3, screen.height / 3)
        }
        val closeApplicationNow = {
            logger.info { "Stopping craftrdi" }
            applicationScope.cancel()
            playCoordinator.close()
            gameBridgeHost.close()
            singleInstanceManager.close()
            koinApplication.koin.get<McInstallationStore>().close()
            koinApplication.koin.get<ModpackStore>().close()
            koinApplication.koin.get<PlayRecordStore>().close()
            authCoordinator.close()
            koinApplication.koin.get<SavedAccountStore>().close()
            koinApplication.koin.get<UnifiedModCatalog>().close()
            httpClient.close()
            koinApplication.close()
            exitApplication()
        }
        val taskEntries by ClientTaskManager.entries.collectAsState()
        val activeTasks = remember(taskEntries) { taskEntries.filter { it.status.isActive } }
        val playSessions by playCoordinator.sessions.collectAsState()
        val playSessionStatuses = buildMap {
            playSessions.forEach { session ->
                val status by session.status.collectAsState()
                put(session.id, status)
            }
        }
        val activePlaySessions = playSessions.filter { playSessionStatuses[it.id]?.isActive == true }
        val uiScope = rememberCoroutineScope()
        var showExitConfirm by remember { mutableStateOf(false) }
        var exiting by remember { mutableStateOf(false) }
        var settingsDirty by remember { mutableStateOf(false) }
        var pendingNavigation by remember { mutableStateOf<(() -> Unit)?>(null) }
        var pendingAuthenticatedNavigation by remember { mutableStateOf<(() -> Unit)?>(null) }
        val requestNavigation: ((() -> Unit) -> Unit) = { action ->
            if (settingsDirty) {
                pendingNavigation = action
            } else {
                action()
            }
        }
        val closeApplication = {
            if (!exiting) {
                exiting = true
                uiScope.launch {
                    playCoordinator.shutdownAndJoin()
                    ClientTaskManager.shutdownAndJoin()
                    closeApplicationNow()
                }
            }
        }
        val requestClose = {
            if (activeTasks.isEmpty() && activePlaySessions.isEmpty()) {
                requestNavigation(closeApplication)
            } else {
                showExitConfirm = true
            }
        }

        Window(
            onCloseRequest = requestClose,
            title = "craftrdi",
            state = windowState,
            icon = windowIcon,
            transparent = true,
            decoration = WindowDecoration.Undecorated(resizerThickness = 0.dp)
        ) {
            AppTheme {
                AppBackgroundProvider {
                    val navController = rememberNavController()
                    val currentBackStackEntry by navController.currentBackStackEntryAsState()
                    val settingsOpen = currentBackStackEntry?.destination?.hasRoute<SettingsRoute>() == true
                    val currentPlaySessionId = currentBackStackEntry
                        ?.takeIf { it.destination.hasRoute<PlayRoute>() }
                        ?.let { entry ->
                            runCatching { UUID.fromString(entry.toRoute<PlayRoute>().sessionId) }.getOrNull()
                        }
                    val accountSession by accountSessionStore.session.collectAsState()
                    val snackbarHostState = remember { SnackbarHostState() }
                    val navigateHome = {
                        navController.navigate(HomeRoute()) {
                            popUpTo<HomeRoute> { inclusive = false }
                            launchSingleTop = true
                        }
                    }
                    val showMessage: (String?) -> Unit = { message ->
                        if (message != null) {
                            uiScope.launch { snackbarHostState.showSnackbar(message) }
                        }
                    }
                    val openLogin = {
                        requestNavigation {
                            navController.navigate(LoginRoute) { launchSingleTop = true }
                        }
                    }
                    val requestAuthenticatedNavigation: ((() -> Unit) -> Unit) = { action ->
                        if (accountSession != null) {
                            requestNavigation(action)
                        } else {
                            pendingAuthenticatedNavigation = action
                            openLogin()
                        }
                    }

                    LaunchedEffect(authCoordinator) {
                        authCoordinator.startAutoLogin()
                    }
                    LaunchedEffect(gameBridgeHost) {
                        windowController.registerCurrentWindow()
                        singleInstanceManager.writeRuntime(gameBridgeHost.port)
                    }
                    LaunchedEffect(playSessionStatuses, currentPlaySessionId) {
                        playSessions.forEach { session ->
                            val status = playSessionStatuses[session.id] ?: return@forEach
                            if (!status.isActive && session.id != currentPlaySessionId) {
                                playCoordinator.remove(session.id)
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { size ->
                                gameWindowSize.set(GameWindowSize(size.width, size.height))
                            }
                    ) {
                        WindowChrome(
                            windowState = windowState,
                            minimumSize = minimumSize,
                            onCloseRequest = requestClose,
                            onOpenHome = { requestNavigation(navigateHome) },
                            onOpenSettings = {
                                requestNavigation {
                                    if (settingsOpen) {
                                        navController.popBackStack()
                                    } else {
                                        navController.navigate(SettingsRoute) {
                                            launchSingleTop = true
                                        }
                                    }
                                }
                            },
                            playSessions = activePlaySessions,
                            onOpenPlay = { sessionId ->
                                requestNavigation {
                                    val playOpen = currentBackStackEntry
                                        ?.destination
                                        ?.hasRoute<PlayRoute>() == true
                                    navController.navigate(PlayRoute(sessionId.toString())) {
                                        if (playOpen) {
                                            popUpTo<PlayRoute> { inclusive = true }
                                        }
                                        launchSingleTop = true
                                    }
                                }
                            },
                            onLogin = openLogin,
                            onLogout = {
                                requestNavigation {
                                    uiScope.launch {
                                        val warning = authCoordinator.logout()
                                        navigateHome()
                                        showMessage(warning)
                                    }
                                }
                            },
                            onOpenPersonalInfo = {
                                requestAuthenticatedNavigation {
                                    navController.navigate(PersonalInfoRoute) {
                                        launchSingleTop = true
                                    }
                                }
                            },
                        ) {
                            App(
                                navController = navController,
                                onSettingsDirtyChanged = { settingsDirty = it },
                                requestNavigation = requestNavigation,
                                onAuthenticationSuccess = { warning ->
                                    val target = pendingAuthenticatedNavigation
                                    pendingAuthenticatedNavigation = null
                                    navigateHome()
                                    target?.invoke()
                                    showMessage(warning)
                                },
                                onLoginCancelled = {
                                    pendingAuthenticatedNavigation = null
                                    navController.popBackStack()
                                },
                                onAccountDeleted = { warning ->
                                    pendingAuthenticatedNavigation = null
                                    navigateHome()
                                    showMessage(warning)
                                },
                            )
                        }
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 24.dp),
                        )
                    }
                    if (pendingNavigation != null) {
                        AlertDialog(
                            onDismissRequest = { pendingNavigation = null },
                            title = { Text("放弃未保存的修改？") },
                            text = { Text("设置尚未保存，离开后修改会丢失。") },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        val action = pendingNavigation
                                        pendingNavigation = null
                                        settingsDirty = false
                                        action?.invoke()
                                    }
                                ) { Text("放弃修改") }
                            },
                            dismissButton = {
                                TextButton(onClick = { pendingNavigation = null }) {
                                    Text("继续编辑")
                                }
                            }
                        )
                    }
                    if (showExitConfirm) {
                        AlertDialog(
                            onDismissRequest = { showExitConfirm = false },
                            title = { Text("仍有MC或任务正在执行") },
                            text = { Text(buildExitConfirmMessage(activeTasks, activePlaySessions)) },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        showExitConfirm = false
                                        requestNavigation(closeApplication)
                                    }
                                ) { Text("结束任务并退出") }
                            },
                            dismissButton = {
                                TextButton(onClick = { showExitConfirm = false }) { Text("继续等待") }
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun buildExitConfirmMessage(
    activeTasks: List<TaskEntry>,
    activePlaySessions: List<PlaySession>
): String {
    val titles = activeTasks.take(3).joinToString("\n") { "• ${it.task.title}" }
    val more = if (activeTasks.size > 3) "\n等 ${activeTasks.size} 个任务" else ""
    val games = activePlaySessions.joinToString("\n") { "• ${it.modpack.value.name}" }
    return buildString {
        if (activePlaySessions.isNotEmpty()) {
            append("${activePlaySessions.size} 个MC会话仍在运行：\n$games\n")
        }
        if (activeTasks.isNotEmpty()) {
            append("${activeTasks.size} 个任务仍在运行：\n$titles$more\n")
        }
        append("\n退出会结束这些MC和任务。")
    }
}
