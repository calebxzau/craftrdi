package calebxzau.craftrdi.client.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import androidx.savedstate.SavedState
import androidx.savedstate.read
import androidx.savedstate.write
import calebxzau.craftrdi.client.screen.home.HomeRoute
import calebxzau.craftrdi.client.screen.home.HomeScreen
import calebxzau.craftrdi.client.screen.content.ModpackContentScreen
import calebxzau.craftrdi.client.screen.content.ResourcePackRoute
import calebxzau.craftrdi.client.screen.content.ShaderPackRoute
import calebxzau.craftrdi.client.screen.login.LoginRoute
import calebxzau.craftrdi.client.screen.login.LoginScreen
import calebxzau.craftrdi.client.screen.modpackinstall.ModpackInstallRoute
import calebxzau.craftrdi.client.screen.modpackinstall.ModpackInstallScreen
import calebxzau.craftrdi.client.screen.modpackinfo.ModpackInfoRoute
import calebxzau.craftrdi.client.screen.modpackinfo.ModpackInfoScreen
import calebxzau.craftrdi.client.screen.mods.ModpackModRoute
import calebxzau.craftrdi.client.screen.mods.ModpackModScreen
import calebxzau.craftrdi.client.screen.personal.PersonalInfoRoute
import calebxzau.craftrdi.client.screen.personal.PersonalInfoScreen
import calebxzau.craftrdi.client.screen.play.PlayRoute
import calebxzau.craftrdi.client.screen.play.PlayScreen
import calebxzau.craftrdi.client.screen.register.RegisterMethod
import calebxzau.craftrdi.client.screen.register.RegisterRoute
import calebxzau.craftrdi.client.screen.register.RegisterScreen
import calebxzau.craftrdi.client.screen.settings.SettingsRoute
import calebxzau.craftrdi.client.screen.settings.SettingsScreen
import calebxzau.craftrdi.client.modpack.ModpackContentType
import kotlin.reflect.typeOf

private val registerMethodNavType = object : NavType<RegisterMethod>(isNullableAllowed = false) {
    override fun put(bundle: SavedState, key: String, value: RegisterMethod) {
        bundle.write { putString(key, value.name) }
    }

    override fun get(bundle: SavedState, key: String): RegisterMethod =
        RegisterMethod.valueOf(bundle.read { getString(key) })

    override fun parseValue(value: String): RegisterMethod = RegisterMethod.valueOf(value)

    override fun serializeAsValue(value: RegisterMethod): String = value.name
}

private val registerRouteTypeMap = mapOf(
    typeOf<RegisterMethod>() to registerMethodNavType
)

@Composable
fun App(
    navController: NavHostController,
    onSettingsDirtyChanged: (Boolean) -> Unit,
    requestNavigation: (() -> Unit) -> Unit,
    onAuthenticationSuccess: (String?) -> Unit,
    onLoginCancelled: () -> Unit,
    onAccountDeleted: (String?) -> Unit,
) {
    val background = LocalAppBackgroundPainter.current

    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = background,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        NavHost(
            navController = navController,
            startDestination = HomeRoute(),
            modifier = Modifier.fillMaxSize()
        ) {
            composable<LoginRoute> {
                LoginScreen(
                    onBack = onLoginCancelled,
                    onOpenRegister = { method ->
                        navController.navigate(RegisterRoute(method))
                    },
                    onLogin = onAuthenticationSuccess,
                )
            }
            composable<RegisterRoute>(typeMap = registerRouteTypeMap) { backStackEntry ->
                val route = backStackEntry.toRoute<RegisterRoute>()
                RegisterScreen(
                    method = route.method,
                    onBack = { navController.popBackStack() },
                    onRegisterSuccess = onAuthenticationSuccess,
                )
            }
            composable<HomeRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<HomeRoute>()
                HomeScreen(
                    warning = route.warning,
                    warningId = route.warningId,
                    onInstallModpack = { navController.navigate(ModpackInstallRoute) },
                    onOpenPlay = { sessionId -> navController.navigate(PlayRoute(sessionId)) },
                    onOpenInfo = { modpackId -> navController.navigate(ModpackInfoRoute(modpackId)) },
                    onOpenResourcePacks = { modpackId -> navController.navigate(ResourcePackRoute(modpackId)) },
                    onOpenShaderPacks = { modpackId -> navController.navigate(ShaderPackRoute(modpackId)) },
                    onOpenMods = { modpackId -> navController.navigate(ModpackModRoute(modpackId)) }
                )
            }
            composable<ModpackInfoRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<ModpackInfoRoute>()
                ModpackInfoScreen(
                    modpackId = route.modpackId,
                    onBack = { navController.popBackStack() },
                )
            }
            composable<ModpackModRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<ModpackModRoute>()
                ModpackModScreen(
                    modpackId = route.modpackId,
                    onBack = { navController.popBackStack() }
                )
            }
            composable<ResourcePackRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<ResourcePackRoute>()
                ModpackContentScreen(
                    modpackId = route.modpackId,
                    contentType = ModpackContentType.RESOURCE_PACK,
                    onBack = { navController.popBackStack() }
                )
            }
            composable<ShaderPackRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<ShaderPackRoute>()
                ModpackContentScreen(
                    modpackId = route.modpackId,
                    contentType = ModpackContentType.SHADER_PACK,
                    onBack = { navController.popBackStack() }
                )
            }
            composable<PlayRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<PlayRoute>()
                PlayScreen(
                    sessionId = route.sessionId,
                    onBack = { navController.popBackStack() }
                )
            }
            composable<ModpackInstallRoute> {
                ModpackInstallScreen(onBack = { navController.popBackStack() })
            }
            composable<PersonalInfoRoute> {
                PersonalInfoScreen(
                    onBack = { navController.popBackStack() },
                    onAccountDeleted = onAccountDeleted,
                )
            }
            composable<SettingsRoute> {
                SettingsScreen(
                    onBack = {
                        requestNavigation { navController.popBackStack() }
                    },
                    onDirtyChanged = onSettingsDirtyChanged,
                )
            }
        }
    }
}
