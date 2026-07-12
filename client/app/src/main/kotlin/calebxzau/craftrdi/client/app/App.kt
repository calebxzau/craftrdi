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
import calebxzau.craftrdi.client.screen.login.LoginRoute
import calebxzau.craftrdi.client.screen.login.LoginScreen
import calebxzau.craftrdi.client.screen.personal.PersonalInfoRoute
import calebxzau.craftrdi.client.screen.personal.PersonalInfoScreen
import calebxzau.craftrdi.client.screen.register.RegisterMethod
import calebxzau.craftrdi.client.screen.register.RegisterRoute
import calebxzau.craftrdi.client.screen.register.RegisterScreen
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
fun App(navController: NavHostController) {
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
            startDestination = LoginRoute(autoLogin = true),
            modifier = Modifier.fillMaxSize()
        ) {
            composable<LoginRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<LoginRoute>()
                LoginScreen(
                    autoLogin = route.autoLogin,
                    onOpenRegister = { method ->
                        navController.navigate(RegisterRoute(method))
                    },
                    onLogin = { warning ->
                        navController.navigate(homeRoute(warning)) {
                            popUpTo<LoginRoute> { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                )
            }
            composable<RegisterRoute>(typeMap = registerRouteTypeMap) { backStackEntry ->
                val route = backStackEntry.toRoute<RegisterRoute>()
                RegisterScreen(
                    method = route.method,
                    onBack = { navController.popBackStack() },
                    onRegisterSuccess = { warning ->
                        navController.navigate(homeRoute(warning)) {
                            popUpTo<LoginRoute> { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                )
            }
            composable<HomeRoute> { backStackEntry ->
                val route = backStackEntry.toRoute<HomeRoute>()
                HomeScreen(route.warning, route.warningId)
            }
            composable<PersonalInfoRoute> {
                PersonalInfoScreen(
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}

private fun homeRoute(warning: String?): HomeRoute = HomeRoute(
    warning = warning,
    warningId = if (warning == null) 0 else System.nanoTime()
)
