package calebxzau.craftrdi.client

import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowDecoration
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.navigation.compose.rememberNavController
import calebxzau.craftrdi.client.app.App
import calebxzau.craftrdi.client.app.AppBackgroundProvider
import calebxzau.craftrdi.client.app.AppTheme
import calebxzau.craftrdi.client.app.appModule
import calebxzau.craftrdi.client.config.AppConfigStore
import calebxzau.craftrdi.client.database.SavedAccountStore
import calebxzau.craftrdi.client.filesystem.AppDirectories
import calebxzau.craftrdi.client.screen.login.LoginRoute
import calebxzau.craftrdi.client.screen.personal.PersonalInfoRoute
import calebxzau.craftrdi.client.util.loadImageBitmap
import calebxzau.craftrdi.client.window.WindowChrome
import io.ktor.client.HttpClient
import io.github.oshai.kotlinlogging.KotlinLogging
import org.koin.core.context.startKoin
import java.awt.Dimension
import java.awt.Toolkit

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    AppDirectories.createRequiredDirectories()
    System.setProperty("craftrdi.logDir", AppDirectories.logDir.toString())

    val logger = KotlinLogging.logger {}
    val config = AppConfigStore.loadOrCreate()
    val koinApplication = startKoin {
        modules(appModule(config))
    }
    val httpClient = koinApplication.koin.get<HttpClient>()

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
        val closeApplication = {
            logger.info { "Stopping craftrdi" }
            koinApplication.koin.get<SavedAccountStore>().close()
            httpClient.close()
            koinApplication.close()
            exitApplication()
        }

        Window(
            onCloseRequest = closeApplication,
            title = "craftrdi",
            state = windowState,
            icon = windowIcon,
            transparent = true,
            decoration = WindowDecoration.Undecorated(resizerThickness = 0.dp)
        ) {
            AppTheme {
                AppBackgroundProvider {
                    val navController = rememberNavController()
                    WindowChrome(
                        windowState = windowState,
                        minimumSize = minimumSize,
                        onCloseRequest = closeApplication,
                        onOpenPersonalInfo = {
                            navController.navigate(PersonalInfoRoute) {
                                launchSingleTop = true
                            }
                        },
                        onSwitchAccount = {
                            navController.navigate(LoginRoute(autoLogin = false)) {
                                popUpTo<LoginRoute> { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    ) {
                        App(navController)
                    }
                }
            }
        }
    }
}
