package calebxzau.craftrdi.client.app

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import calebxzau.craftrdi.client.screen.home.HomeRoute
import calebxzau.craftrdi.client.screen.home.HomeScreen
import calebxzau.craftrdi.client.screen.login.LoginRoute
import calebxzau.craftrdi.client.screen.login.LoginScreen

@Composable
fun App(navController: NavHostController) {
    NavHost(
        navController = navController,
        startDestination = LoginRoute
    ) {
        composable<LoginRoute> {
            LoginScreen(
                onLogin = {
                    navController.navigate(HomeRoute) {
                        popUpTo<LoginRoute> { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }
        composable<HomeRoute> {
            HomeScreen()
        }
    }
}
